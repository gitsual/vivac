// The five calls behind WhisperJni. No decisions here beyond how to decode: the Kotlin side owns threads, lifetime
// and what the text means. This file is built for baseline armv8-a, so supported() runs on any arm64 phone.

#include <jni.h>
#include <sys/auxv.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>

#include "whisper.h"

namespace {

struct Session {
    whisper_context *ctx = nullptr;
    std::atomic<bool> abort{false};
};

Session *session(jlong handle) { return reinterpret_cast<Session *>(handle); }

bool aborted(void *flag) { return static_cast<std::atomic<bool> *>(flag)->load(); }

void fail(JNIEnv *env, const char *why) {
    env->ThrowNew(env->FindClass("java/lang/RuntimeException"), why);
}

std::string utf8(JNIEnv *env, jstring s) {
    const char *chars = env->GetStringUTFChars(s, nullptr);
    std::string out = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(s, chars);
    return out;
}

// 16-bit little-endian PCM, as the recorder writes it, to the floats the engine takes.
std::vector<float> samples(JNIEnv *env, jbyteArray pcm) {
    const jsize count = env->GetArrayLength(pcm) / 2;
    std::vector<int16_t> raw(count);
    env->GetByteArrayRegion(pcm, 0, count * 2, reinterpret_cast<jbyte *>(raw.data()));
    std::vector<float> out(count);
    std::transform(raw.begin(), raw.end(), out.begin(), [](int16_t v) { return v / 32768.0f; });
    return out;
}

}  // namespace

extern "C" {

// The engine is compiled for dotprod, fp16 and i8mm; without them it would die on an illegal instruction.
JNIEXPORT jboolean JNICALL Java_dev_vivac_launcher_pc_WhisperJni_supported(JNIEnv *, jobject) {
    const unsigned long one = getauxval(AT_HWCAP);
    const unsigned long two = getauxval(AT_HWCAP2);
    const unsigned long needed = HWCAP_ASIMDDP | HWCAP_FPHP | HWCAP_ASIMDHP;
    return (one & needed) == needed && (two & HWCAP2_I8MM) != 0;
}

JNIEXPORT jlong JNICALL Java_dev_vivac_launcher_pc_WhisperJni_load(JNIEnv *env, jobject, jstring path) {
    try {
        whisper_context_params params = whisper_context_default_params();
        params.use_gpu = false;
        params.flash_attn = true;
        auto *s = new Session;
        s->ctx = whisper_init_from_file_with_params(utf8(env, path).c_str(), params);
        if (!s->ctx) {
            delete s;
            return 0;
        }
        return reinterpret_cast<jlong>(s);
    } catch (...) {
        return 0;
    }
}

JNIEXPORT jbyteArray JNICALL Java_dev_vivac_launcher_pc_WhisperJni_run(
        JNIEnv *env, jobject, jlong handle, jbyteArray pcm, jstring language, jboolean translate,
        jboolean no_timestamps, jint threads) {
    Session *s = session(handle);
    // A cancel aimed at an earlier run must not stop this one.
    s->abort.store(false);
    try {
        const std::vector<float> audio = samples(env, pcm);
        const std::string lang = utf8(env, language);

        // whisper-cli's defaults, which are what was measured: beam 5, best of 5, temperature fallback 0.2.
        whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_BEAM_SEARCH);
        params.beam_search.beam_size = 5;
        params.greedy.best_of = 5;
        params.temperature_inc = 0.2f;
        params.language = lang.c_str();
        params.translate = translate;
        params.no_timestamps = no_timestamps;
        params.n_threads = threads;
        params.print_progress = false;
        params.print_realtime = false;
        params.print_timestamps = false;
        params.print_special = false;
        params.abort_callback = aborted;
        params.abort_callback_user_data = &s->abort;

        const int rc = whisper_full(s->ctx, params, audio.data(), static_cast<int>(audio.size()));
        if (rc != 0) {
            fail(env, ("whisper_full " + std::to_string(rc)).c_str());
            return nullptr;
        }

        // Bytes, not a jstring: a segment can end inside a character, and NewStringUTF wants modified UTF-8.
        std::string text;
        for (int i = 0; i < whisper_full_n_segments(s->ctx); ++i) {
            text += whisper_full_get_segment_text(s->ctx, i);
        }
        jbyteArray out = env->NewByteArray(static_cast<jsize>(text.size()));
        if (out) {
            env->SetByteArrayRegion(out, 0, static_cast<jsize>(text.size()),
                                    reinterpret_cast<const jbyte *>(text.data()));
        }
        return out;
    } catch (const std::exception &e) {
        fail(env, e.what());
        return nullptr;
    }
}

JNIEXPORT void JNICALL Java_dev_vivac_launcher_pc_WhisperJni_cancel(JNIEnv *, jobject, jlong handle) {
    session(handle)->abort.store(true);
}

JNIEXPORT void JNICALL Java_dev_vivac_launcher_pc_WhisperJni_free(JNIEnv *, jobject, jlong handle) {
    Session *s = session(handle);
    whisper_free(s->ctx);
    delete s;
}

}  // extern "C"

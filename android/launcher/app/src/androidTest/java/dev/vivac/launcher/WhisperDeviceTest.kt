package dev.vivac.launcher

import android.os.Bundle
import android.os.Debug
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vivac.launcher.pc.Transcript
import dev.vivac.launcher.pc.WhisperJni
import dev.vivac.launcher.pc.WhisperTranscriber
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The real engine inside the app's process. It needs the phone, the two model files and two clips; none of them is in
 * git. Never run it with `connectedAndroidTest`, which uninstalls the app afterwards and wipes its data.
 *
 * Files, all 16 kHz mono PCM16 for the clips (`ffmpeg -i in.ogg -ar 16000 -ac 1 -c:a pcm_s16le -t 20 clip20.wav`, and
 * `-t 60` for `clip60.wav`):
 * `ggml-small-q5_1.bin`, `ggml-base-q5_1.bin`, `clip20.wav`, `clip60.wav`.
 *
 * Build and install over the daily app, from `android/launcher`. The version is the release's minute counter, so the
 * next release build still installs on top:
 * ```
 * ./gradlew assembleDebug assembleDebugAndroidTest -PvivacDebugVersionCode=$(( $(date +%s) / 60 - 29453760 ))
 * adb install -r app/build/outputs/apk/debug/app-debug.apk
 * adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
 * ```
 * Copy each file into the app's private folder (repeat per file):
 * ```
 * adb push clip20.wav /data/local/tmp/
 * adb shell "run-as dev.vivac.launcher mkdir -p files/whisper"
 * adb shell "cat /data/local/tmp/clip20.wav | run-as dev.vivac.launcher sh -c 'cat > files/whisper/clip20.wav'"
 * adb shell rm /data/local/tmp/clip20.wav
 * ```
 * Run (times, memory and transcripts are printed, and logged under `WhisperCheck`):
 * ```
 * adb shell am instrument -w -e class dev.vivac.launcher.WhisperDeviceTest \
 *     dev.vivac.launcher.test/androidx.test.runner.AndroidJUnitRunner
 * ```
 * Afterwards: `adb shell run-as dev.vivac.launcher rm -r files/whisper` and uninstall `dev.vivac.launcher.test`.
 */
@RunWith(AndroidJUnit4::class)
class WhisperDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val folder = File(instrumentation.targetContext.filesDir, "whisper")
    private val transcriber = WhisperTranscriber(WhisperJni(), idleMs = 600_000)

    @After
    fun release() = transcriber.release()

    @Test
    fun thisPhoneCanRunTheEngine() {
        assertTrue(WhisperJni().supported())
    }

    @Test
    fun bothModelsTranscribeBothClips() = runBlocking {
        for (name in MODELS) {
            for (clip in listOf("clip20.wav", "clip60.wav")) {
                val pcm = samples(clip)
                val started = SystemClock.elapsedRealtime()
                val result = transcriber.transcribe(pcm, file(name))
                val took = SystemClock.elapsedRealtime() - started
                say("$name $clip: $took ms for ${pcm.size / BYTES_PER_SECOND} s, thermal ${thermal()}")
                say("$name $clip: $result")
                // Read the printed text for the opening words and for loops: only a person can judge that.
                assertTrue("$name $clip gave $result", result is Transcript.Text)
            }
        }
    }

    @Test
    fun aCancelledRunLetsTheNextOneThrough() = runBlocking {
        val model = file(MODELS.first())
        val long = async(Dispatchers.Default) { transcriber.transcribe(samples("clip60.wav"), model) }
        delay(3_000)
        var started = SystemClock.elapsedRealtime()
        long.cancelAndJoin()
        say("cancel returned in ${SystemClock.elapsedRealtime() - started} ms")

        started = SystemClock.elapsedRealtime()
        val next = transcriber.transcribe(samples("clip20.wav"), model)
        // The difference with a plain 20 s run is how long the engine took to notice the cancel.
        say("next run after a cancel: ${SystemClock.elapsedRealtime() - started} ms")
        assertTrue("$next", next is Transcript.Text)
    }

    @Test
    fun releaseGivesTheModelMemoryBack() = runBlocking {
        for (name in MODELS) {
            val model = file(name)
            val pcm = samples("clip20.wav")
            val before = Debug.getPss()
            assertTrue(transcriber.transcribe(pcm, model) is Transcript.Text)
            val loaded = Debug.getPss()

            transcriber.release()
            delay(2_000)
            val after = Debug.getPss()

            say("$name PSS kB: before $before, loaded $loaded, released $after")
            assertEquals("$name kept its memory", true, loaded - after > model.length() / 1024 / 2)
        }
    }

    private fun file(name: String): File = File(folder, name).also {
        assertTrue("missing ${it.path}; see the class comment", it.isFile)
    }

    /** The data chunk of a WAV file, skipping whatever other chunks come before it. */
    private fun samples(name: String): ByteArray {
        val wav = ByteBuffer.wrap(file(name).readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        var at = 12
        while (at + 8 <= wav.capacity()) {
            val size = wav.getInt(at + 4)
            if (String(wav.array(), at, 4) == "data") {
                return wav.array().copyOfRange(at + 8, minOf(at + 8 + size, wav.capacity()))
            }
            at += 8 + size + (size and 1)
        }
        error("$name has no data chunk")
    }

    private fun thermal(): Int =
        instrumentation.targetContext.getSystemService(PowerManager::class.java).currentThermalStatus

    private fun say(line: String) {
        Log.i("WhisperCheck", line)
        instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\n$line") })
    }

    private companion object {
        val MODELS = listOf("ggml-small-q5_1.bin", "ggml-base-q5_1.bin")
        const val BYTES_PER_SECOND = 32_000
    }
}

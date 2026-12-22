package dev.vivac.launcher.pc

import java.io.File

/** Speech to text on the phone: [pcm] is 16 kHz mono PCM16, [model] a verified model file. */
interface Transcriber {
    suspend fun transcribe(pcm: ByteArray, model: File): Transcript

    /** Frees the model's memory, now or as soon as the running transcription ends. */
    fun release()
}

/** What a transcription gave back. */
sealed interface Transcript {
    data class Text(val text: String) : Transcript
    data object NoSpeech : Transcript
    data class Failed(val why: String) : Transcript
}

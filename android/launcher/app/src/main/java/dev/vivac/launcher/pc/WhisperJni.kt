package dev.vivac.launcher.pc

/**
 * whisper.cpp through `libvivac_whisper.so`. Only declarations, because no JVM test can load the library; creating
 * one loads it. Checked on the phone by WhisperDeviceTest.
 */
internal class WhisperJni : WhisperApi {
    init {
        System.loadLibrary("vivac_whisper")
    }

    external override fun supported(): Boolean

    external override fun load(path: String): Long

    external override fun run(handle: Long, pcm: ByteArray, language: String, translate: Boolean, noTimestamps: Boolean, threads: Int): ByteArray

    external override fun cancel(handle: Long)

    external override fun free(handle: Long)
}

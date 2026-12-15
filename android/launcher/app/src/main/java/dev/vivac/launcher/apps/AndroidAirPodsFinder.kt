package dev.vivac.launcher.apps

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.vivac.launcher.airpods.Chirp
import android.content.pm.PackageManager
import android.net.Uri
import dev.vivac.launcher.airpods.AirPodsFinder
import dev.vivac.launcher.airpods.Beacon
import dev.vivac.launcher.airpods.Part
import dev.vivac.launcher.airpods.Place
import dev.vivac.launcher.airpods.Pose
import java.io.File

private const val REQ_FIND = 7021
private const val REQ_EYES = 7022

/** What follows the phone's position in the room. */
interface Eyes {
    /** Starts following; each pose arrives on the main thread. Returns why it cannot, or null. */
    fun open(on: (Pose) -> Unit): String?
    fun close()
}
private const val APPLE = 0x004C
private const val RATE = 44_100
private const val CLIMB_STEP_MS = 250L

/**
 * The real air: a Bluetooth LE scan for what AirPods broadcast, running only between [listen] and [hush], and
 * the phone's map. Android hands scan results only to apps allowed the location, so it asks for that too.
 */
class AndroidAirPodsFinder(
    private val activity: Activity,
    private val scanner: () -> BluetoothLeScanner? = { activity.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner },
    /** Whether a sound output is the AirPods: by the name the phone knows them by. */
    private val isAirPods: (AudioDeviceInfo) -> Boolean = { it.productName?.contains("AirPods") == true },
    private val eyes: Eyes = ArCoreEyes(activity),
    /** Where each search is written down for the computer to read over adb (what was heard, and the walk). */
    private val journal: File? = activity.getExternalFilesDir(null)?.let { File(it, "airpods-search.csv") },
) : AirPodsFinder {
    private var notes: java.io.Writer? = null

    private fun note(line: String) {
        runCatching { notes?.apply { write("${SystemClock.elapsedRealtime()},$line\n"); flush() } }
    }

    private var scan: ScanCallback? = null
    private var call: AudioTrack? = null
    private var volumeBefore = 0
    private val climb = Handler(Looper.getMainLooper())

    @android.annotation.SuppressLint("MissingPermission")
    override fun listen(on: (part: Part, rssi: Int) -> Unit): String? {
        val needed = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION)
        if (needed.any { activity.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            activity.requestPermissions(needed, REQ_FIND)
            return "Permite a vivac «Dispositivos cercanos» y la ubicación, y vuelve a pulsar Buscar."
        }
        val air = scanner() ?: return "El Bluetooth no está listo para buscar."
        notes = runCatching { journal?.writer() }.getOrNull()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val data = result.scanRecord?.getManufacturerSpecificData(APPLE) ?: return
                note("A,${result.device.address.takeLast(5)},${result.rssi}," + data.joinToString(" ") { "%02X".format(it) })
                val sighted = Beacon.read(data) ?: return
                on(sighted.part, result.rssi)
            }
        }
        // Only Apple's "near" broadcasts, as fast as the radio gives them: this runs while you are looking.
        val nearby = ScanFilter.Builder().setManufacturerData(APPLE, byteArrayOf(0x07), byteArrayOf(0xFF.toByte())).build()
        air.startScan(listOf(nearby), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        scan = callback
        return null
    }

    @android.annotation.SuppressLint("MissingPermission")
    override fun hush() {
        scan?.let { scanner()?.stopScan(it) }
        scan = null
        runCatching { notes?.close() }
        notes = null
    }

    override fun watch(on: (Pose) -> Unit): String? {
        if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_EYES)
            return "Permite a vivac la cámara y vuelve a pulsar Situar: con ella el móvil sabe dónde está."
        }
        return eyes.open { pose ->
            note("P,%.3f,%.3f,%.3f,%.3f,%.3f".format(java.util.Locale.ROOT, pose.at.x, pose.at.y, pose.at.z, pose.fx, pose.fz))
            on(pose)
        }
    }

    override fun rest() = eyes.close()

    override fun show(place: Place) {
        val pin = Uri.parse("geo:${place.coordinates}?q=${place.coordinates}(AirPods)")
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, pin)) }
    }

    /**
     * The call goes out as plain sound to the AirPods alone, with the phone's media volume turned full for as
     * long as it lasts (and put back after) and the call's own loudness climbing from quiet.
     */
    override fun ring(): String? {
        val audio = activity.getSystemService(AudioManager::class.java)
        val out = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && isAirPods(it) }
            ?: return "Los AirPods no están conectados al teléfono: solo pueden sonar fuera del estuche."
        val samples = Chirp.samples(RATE)
        val bytes = ByteArray(samples.size * 2) { i -> (samples[i / 2].toInt() shr (8 * (i % 2))).toByte() }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(bytes.size)
            .build()
        track.write(bytes, 0, bytes.size)
        track.setLoopPoints(0, samples.size, -1)
        track.preferredDevice = out
        track.setVolume(Chirp.gain(0))
        volumeBefore = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0)
        track.play()
        call = track
        val started = SystemClock.uptimeMillis()
        fun louder() {
            val gain = Chirp.gain(SystemClock.uptimeMillis() - started)
            track.setVolume(gain)
            if (gain < 1f) climb.postDelayed(::louder, CLIMB_STEP_MS)
        }
        climb.postDelayed(::louder, CLIMB_STEP_MS)
        return null
    }

    override fun quiet() {
        val track = call ?: return
        climb.removeCallbacksAndMessages(null)
        runCatching { track.stop() }
        track.release()
        call = null
        activity.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_MUSIC, volumeBefore, 0)
    }
}

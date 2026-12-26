package local.wetypemiuix

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Base64
import io.github.libxposed.service.XposedService
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject

internal class InvalidModuleFile : IOException()

internal object ModuleFiles {
    private const val FORMAT = "wetype-miuix-settings"
    private const val VERSION = 1
    private const val MAX_WAV_BYTES = 200_000
    private const val MAX_BACKUP_BYTES = 1_500_000

    fun readWav(resolver: ContentResolver, uri: Uri): ByteArray =
        openInput(resolver, uri).use { readAtMost(it, MAX_WAV_BYTES) }.also(::validateWav)

    fun stageSound(service: XposedService, current: KeyboardSettings, bytes: ByteArray): Int {
        validateWav(bytes)
        val generation = current.int(Settings.KEY_SOUND_GENERATION)
        val next = if (generation == Int.MAX_VALUE) 2 else generation + 1
        writeRemote(service, Settings.customSoundName(next), bytes)
        return next
    }

    private fun writeRemote(service: XposedService, name: String, bytes: ByteArray) {
        val descriptor = service.openRemoteFile(name)
        ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { output ->
            output.channel.truncate(0)
            output.write(bytes)
            output.fd.sync()
        }
    }

    fun exportBackup(resolver: ContentResolver, uri: Uri, service: XposedService, settings: KeyboardSettings) {
        val document = JSONObject().put("format", FORMAT).put("version", VERSION).put("settings", settings.toJson())
        val revision = settings.int(Settings.KEY_SOUND_REVISION)
        if (revision > 0) {
            val descriptor = service.openRemoteFile(Settings.customSoundName(revision))
            val bytes = ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { readAtMost(it, MAX_WAV_BYTES) }
            validateWav(bytes)
            document.put("sound", Base64.encodeToString(bytes, Base64.NO_WRAP))
        }
        val output = resolver.openOutputStream(uri, "wt") ?: throw IOException("Could not open backup destination")
        output.use { it.write(document.toString(2).toByteArray(Charsets.UTF_8)) }
    }

    fun restoreBackup(resolver: ContentResolver, uri: Uri, service: XposedService, current: KeyboardSettings): KeyboardSettings {
        val text = openInput(resolver, uri).use { readAtMost(it, MAX_BACKUP_BYTES) }.toString(Charsets.UTF_8)
        val document = JSONObject(text)
        if (document.optString("format") != FORMAT || document.optInt("version") != VERSION) throw InvalidModuleFile()

        val settings = KeyboardSettings.fromJson(document.getJSONObject("settings"))
        if (!settings.validWaveform) throw InvalidModuleFile()
        val sound = document.optString("sound")
        val revision = if (sound.isEmpty()) 0 else stageSound(service, current, Base64.decode(sound, Base64.NO_WRAP))
        if (revision == 0 && settings.int(Settings.KEY_SOUND_STYLE) == Settings.SOUND_IMPORTED) throw InvalidModuleFile()
        return settings.withInt(Settings.KEY_SOUND_REVISION, revision)
            .withInt(Settings.KEY_SOUND_GENERATION, if (revision == 0) current.int(Settings.KEY_SOUND_GENERATION) else revision)
    }

    private fun openInput(resolver: ContentResolver, uri: Uri): InputStream =
        resolver.openInputStream(uri) ?: throw IOException("Could not open selected file")

    private fun readAtMost(input: InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val read = input.read(buffer)
            if (read == -1) return output.toByteArray()
            if (output.size() + read > maxBytes) throw InvalidModuleFile()
            output.write(buffer, 0, read)
        }
    }

    private fun validateWav(bytes: ByteArray) {
        if (bytes.size !in 44..MAX_WAV_BYTES) throw InvalidModuleFile()
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (data.int != RIFF || data.int != bytes.size - 8 || data.int != WAVE) throw InvalidModuleFile()

        var framesPerSecond = 0
        var frameBytes = 0
        var audioBytes = 0
        while (data.remaining() >= 8) {
            val id = data.int
            val size = data.int
            if (size < 0 || size > data.remaining()) throw InvalidModuleFile()
            val end = data.position() + size + (size and 1)
            if (end > data.limit()) throw InvalidModuleFile()

            if (id == FMT) {
                if (size < 16 || framesPerSecond != 0 || data.short.toInt() != 1) throw InvalidModuleFile()
                val channels = data.short.toInt()
                framesPerSecond = data.int
                val byteRate = data.int
                frameBytes = data.short.toInt()
                val bits = data.short.toInt()
                if (channels !in 1..2 || framesPerSecond !in 8000..48000 || bits != 16 ||
                    frameBytes != channels * 2 || byteRate != framesPerSecond * frameBytes
                ) throw InvalidModuleFile()
            }
            if (id == DATA) {
                if (framesPerSecond == 0 || size == 0 || audioBytes != 0) throw InvalidModuleFile()
                audioBytes = size
            }
            data.position(end)
        }
        if (data.hasRemaining() || audioBytes == 0 || audioBytes > framesPerSecond * frameBytes || audioBytes % frameBytes != 0) {
            throw InvalidModuleFile()
        }
    }

    private const val RIFF = 0x46464952
    private const val WAVE = 0x45564157
    private const val FMT = 0x20746D66
    private const val DATA = 0x61746164
}

package local.wetypemiuix.hook

import android.content.Context
import android.content.SharedPreferences
import android.media.SoundPool
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.MotionEvent
import android.view.View
import io.github.libxposed.api.XposedInterface
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import local.wetypemiuix.HapticWaveform
import local.wetypemiuix.Settings
import local.wetypemiuix.keyboardFeedbackAudioAttributes
import local.wetypemiuix.playKeyboardHaptic

internal fun installFeedbackHooks(
    api: XposedInterface,
    loader: ClassLoader,
    version: WeTypeVersion,
    preferences: SharedPreferences,
    context: Context,
) {
    val feedback = Class.forName(version.settingsClass, false, loader)
    val playSound = feedback.getDeclaredMethod(
        version.select("p3", "q3"), Context::class.java, Int::class.java, Int::class.java, Float::class.java,
    )
    val playVibration = feedback.getDeclaredMethod(version.select("n3", "o3"), View::class.java)
    val soundAction = version.select(2131821162, 2131821191)
    val soundClick = version.select(2131821163, 2131821192)
    val soundClickAndroid14 = version.select(2131821164, 2131821193)
    val soundClickNeo9 = version.select(2131821165, 2131821194)
    val soundDelete = version.select(2131821166, 2131821195)
    val samples = KeySoundSamples(api, preferences, context)

    api.hook(playSound).intercept { chain ->
        val percent = preferences.getInt(Settings.KEY_SOUND, Settings.DEFAULT_PERCENT)
            .coerceIn(Settings.MIN_SOUND, Settings.DEFAULT_PERCENT)
        if (percent == 0) return@intercept null

        val style = preferences.getInt(Settings.KEY_SOUND_STYLE, 0)
        if (style == 0 && percent == Settings.DEFAULT_PERCENT) return@intercept chain.proceed()

        val path = chain.args[1] as Int
        val stockVolume = chain.args[3] as Float
        val volume = (stockVolume * percent / Settings.DEFAULT_PERCENT).coerceIn(0f, 1f)
        val sample = when (style) {
            4 -> when (path) {
                soundAction -> Sample.MahjongAction
                soundDelete -> Sample.MahjongDelete
                in soundClick..soundClickNeo9 -> Sample.MahjongClick
                else -> null
            }
            Settings.SOUND_IMPORTED -> Sample.Imported
            else -> null
        }
        if (sample != null) {
            val revision = preferences.getInt(Settings.KEY_SOUND_REVISION, 0)
            if (samples.play(sample, style, revision, volume)) return@intercept null
        }

        val replacement = if (path in soundClick..soundClickNeo9) {
            when (style) {
                1 -> soundClick
                2 -> soundClickAndroid14
                3 -> soundClickNeo9
                else -> path
            }
        } else {
            path
        }
        if (replacement == path && percent == Settings.DEFAULT_PERCENT) return@intercept chain.proceed()

        val arguments = chain.args.toTypedArray()
        arguments[1] = replacement
        arguments[3] = volume
        chain.proceed(arguments)
    }

    api.hook(playVibration).intercept { chain ->
        if (preferences.getBoolean(Settings.KEY_MUTE_VIBRATION, false)) return@intercept null
        val mode = preferences.getInt(Settings.KEY_VIBRATION_MODE, 0)
        val view = chain.args[0] as? View
        if (mode == 0 || view == null || !playCustomVibration(view, mode, preferences)) {
            chain.proceed()
        } else {
            null
        }
    }

    installReleaseVibration(api, loader, version, feedback, preferences)
}

private class ReleaseVibration(val keyboard: View, val mode: Int, var played: Boolean = false)

private fun installReleaseVibration(
    api: XposedInterface,
    loader: ClassLoader,
    version: WeTypeVersion,
    feedback: Class<*>,
    preferences: SharedPreferences,
) {
    val keyboard = Class.forName("com.tencent.wetype.plugin.hld.keyboard.selfdraw.o", false, loader)
    val key = Class.forName("com.tencent.wetype.plugin.hld.keyboard.selfdraw.j", false, loader)
    val onTouch = keyboard.getDeclaredMethod("onTouch", View::class.java, MotionEvent::class.java)
    val releaseKey = key.getDeclaredMethod("e")
    val parentView = key.getDeclaredMethod("W")
    val clickable = key.getDeclaredMethod("p")
    val stockVibrationEnabled = feedback.getDeclaredMethod(version.select("U2", "V2"))
    val feedbackInstance by lazy { feedback.getDeclaredField("a").get(null) }
    val release = ThreadLocal<ReleaseVibration>()

    api.hook(onTouch).intercept { chain ->
        val mode = preferences.getInt(Settings.KEY_VIBRATION_RELEASE_MODE, 0)
        if (mode == 0 || preferences.getBoolean(Settings.KEY_MUTE_VIBRATION, false)) {
            return@intercept chain.proceed()
        }
        val action = (chain.args[1] as? MotionEvent)?.actionMasked
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_POINTER_UP) {
            return@intercept chain.proceed()
        }
        if (stockVibrationEnabled.invoke(feedbackInstance) != true) return@intercept chain.proceed()

        val previous = release.get()
        release.set(ReleaseVibration(chain.thisObject as View, mode))
        try {
            chain.proceed()
        } finally {
            if (previous == null) release.remove() else release.set(previous)
        }
    }

    api.hook(releaseKey).intercept { chain ->
        val current = release.get()
        val result = chain.proceed()
        if (current != null && !current.played && parentView.invoke(chain.thisObject) === current.keyboard &&
            clickable.invoke(chain.thisObject) == true
        ) {
            current.played = true
            playCustomVibration(current.keyboard, current.mode, preferences, release = true)
        }
        result
    }
}

private fun playCustomVibration(
    view: View,
    mode: Int,
    preferences: SharedPreferences,
    release: Boolean = false,
): Boolean {
    val duration = preferences.getInt(Settings.KEY_VIBRATION_DURATION, Settings.DEFAULT_VIBRATION_DURATION)
    val amplitude = preferences.getInt(Settings.KEY_VIBRATION_AMPLITUDE, Settings.DEFAULT_VIBRATION_AMPLITUDE)
    val waveform = preferences.getString(Settings.KEY_VIBRATION_WAVEFORM, HapticWaveform.DEFAULT) ?: HapticWaveform.DEFAULT
    return playKeyboardHaptic(view, mode, duration, amplitude, release, waveform)
}

private enum class Sample(val frequencyHz: Int, val decayMs: Int) {
    MahjongClick(960, 24),
    MahjongDelete(610, 34),
    MahjongAction(780, 39),
    Imported(0, 0),
}

internal fun soundBankId(style: Int, revision: Int): Int = when (style) {
    4 -> -1
    Settings.SOUND_IMPORTED -> revision.coerceAtLeast(0)
    else -> 0
}

private class KeySoundSamples(
    private val api: XposedInterface,
    private val preferences: SharedPreferences,
    private val context: Context,
) : SharedPreferences.OnSharedPreferenceChangeListener {
    private val worker by lazy {
        Handler(HandlerThread("WeTypeKeySound").apply { start() }.looper)
    }
    private class Bank(val id: Int) {
        val ready = ConcurrentHashMap<Sample, Int>()
        lateinit var pool: SoundPool
    }
    @Volatile private var selected: Bank? = null

    init {
        preferences.registerOnSharedPreferenceChangeListener(this)
        onSharedPreferenceChanged(preferences, null)
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        if (key == null || key == Settings.KEY_SOUND_STYLE || key == Settings.KEY_SOUND_REVISION) {
            select(soundBankId(prefs.getInt(Settings.KEY_SOUND_STYLE, 0), prefs.getInt(Settings.KEY_SOUND_REVISION, 0)))
        }
    }

    @Synchronized
    private fun select(id: Int) {
        val old = selected
        if ((old?.id ?: 0) == id) return
        val bank = if (id == 0) null else Bank(id)
        selected = bank
        worker.post {
            old?.pool?.release()
            if (bank == null) return@post
            bank.pool = SoundPool.Builder().setMaxStreams(5).setAudioAttributes(keyboardFeedbackAudioAttributes).build()
            if (selected !== bank) return@post
            val pending = mutableMapOf<Int, Sample>()
            bank.pool.setOnLoadCompleteListener { _, sound, status ->
                val sample = pending.remove(sound) ?: return@setOnLoadCompleteListener
                if (selected !== bank) return@setOnLoadCompleteListener
                if (status == 0) bank.ready[sample] = sound
                else api.moduleLog(preferences, Log.WARN, "Could not decode key sound $sample (status $status)")
            }
            for (sample in Sample.entries) {
                if (selected !== bank) break
                if ((sample == Sample.Imported) != (id > 0)) continue
                val sound = bank.load(sample)
                if (sound != 0) pending[sound] = sample
            }
        }
    }

    @Synchronized
    fun play(sample: Sample, style: Int, revision: Int, volume: Float): Boolean {
        val id = soundBankId(style, revision)
        if (selected?.id != id) select(id)
        val bank = selected ?: return false
        val sound = bank.ready[sample] ?: return false
        return bank.pool.play(sound, volume, volume, 0, 0, 1f) != 0
    }

    private fun Bank.load(sample: Sample): Int = try {
        if (sample == Sample.Imported) {
            api.openRemoteFile(Settings.customSoundName(id)).use { loadDescriptor(it) }
        } else {
            val cache = context.createDeviceProtectedStorageContext().cacheDir
            val file = File.createTempFile("wetype-key-", ".wav", cache)
            try {
                file.writeBytes(synthesizeTileClick(sample))
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { loadDescriptor(it) }
            } finally {
                file.delete()
            }
        }
    } catch (error: IOException) {
        api.moduleLog(preferences, Log.WARN, "Could not read key sound $sample", error)
        0
    } catch (error: IllegalArgumentException) {
        api.moduleLog(preferences, Log.WARN, "Could not load key sound $sample", error)
        0
    }

    private fun Bank.loadDescriptor(descriptor: ParcelFileDescriptor): Int {
        val length = descriptor.statSize
        return if (length in 45..MAX_SAMPLE_BYTES) {
            pool.load(descriptor.fileDescriptor, 0L, length, 1)
        } else {
            0
        }
    }
}

private fun synthesizeTileClick(sample: Sample): ByteArray {
    val sampleRate = 22_050
    val sampleCount = sampleRate * sample.decayMs * 2 / 1000
    val dataBytes = sampleCount * 2
    val wave = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
    wave.put("RIFF".encodeToByteArray()).putInt(36 + dataBytes).put("WAVEfmt ".encodeToByteArray())
    wave.putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
    wave.put("data".encodeToByteArray()).putInt(dataBytes)
    for (i in 0 until sampleCount) {
        val seconds = i.toDouble() / sampleRate
        val phase = 2 * PI * sample.frequencyHz * seconds
        val decay = exp(-seconds * 6500 / sample.decayMs)
        val impact = sin(phase) * 0.63 + sin(phase * 2.37) * 0.25 + sin(phase * 5.11) * 0.12
        wave.putShort((impact * decay * 24_000).roundToInt().toShort())
    }
    return wave.array()
}

private const val MAX_SAMPLE_BYTES = 1_048_576L

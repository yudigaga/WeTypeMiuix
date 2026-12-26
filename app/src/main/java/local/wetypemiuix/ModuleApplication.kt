package local.wetypemiuix

import android.app.Application
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import androidx.annotation.MainThread
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import org.json.JSONException

internal enum class FrameworkStatus {
    CheckingSystem, UnsupportedSystem, Waiting, Connecting, Connected, UnsupportedApi, PreferencesUnavailable,
}

internal enum class SettingsNotice {
    Failed, InvalidSound, InvalidBackup, SoundImported, BackupExported, BackupRestored,
}

internal data class SettingsState(
    val status: FrameworkStatus = FrameworkStatus.CheckingSystem,
    val apiVersion: Int? = null,
    val settings: KeyboardSettings = KeyboardSettings(),
    val saving: Boolean = false,
    val notice: SettingsNotice? = null,
    val applyHint: String? = null,
)

class ModuleApplication : Application(), XposedServiceHelper.OnServiceListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(SettingsState())
    private var boundService: XposedService? = null
    private var remotePreferences: SharedPreferences? = null
    internal val state = mutableState.asStateFlow()
    internal fun statusService(): XposedService? = boundService

    @MainThread
    internal fun clearApplyHint() {
        mutableState.value = mutableState.value.copy(applyHint = null)
    }

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            if (withContext(Dispatchers.IO) { HyperOs.isSupported }) {
                mutableState.value = SettingsState(status = FrameworkStatus.Waiting)
                XposedServiceHelper.registerListener(this@ModuleApplication)
            } else {
                mutableState.value = SettingsState(status = FrameworkStatus.UnsupportedSystem)
            }
        }
    }

    override fun onServiceBind(service: XposedService) {
        scope.launch { connect(service) }
    }

    override fun onServiceDied(service: XposedService) {
        scope.launch {
            if (boundService === service) {
                boundService = null
                remotePreferences = null
                mutableState.value = SettingsState(status = FrameworkStatus.Waiting)
            }
        }
    }

    @MainThread
    internal fun reconnect() {
        val service = boundService ?: return
        if (mutableState.value.status == FrameworkStatus.PreferencesUnavailable) {
            scope.launch { connect(service) }
        }
    }

    private suspend fun connect(service: XposedService) {
        boundService = service
        remotePreferences = null
        mutableState.value = SettingsState(status = FrameworkStatus.Connecting)
        val result = withContext(Dispatchers.IO) {
            try {
                val api = service.apiVersion
                if (api != XposedService.API_102) {
                    Connection(SettingsState(status = FrameworkStatus.UnsupportedApi, apiVersion = api))
                } else if (service.frameworkProperties and XposedService.PROP_CAP_REMOTE == 0L) {
                    Connection(SettingsState(status = FrameworkStatus.PreferencesUnavailable))
                } else {
                    val preferences = service.getRemotePreferences(Settings.GROUP)
                    Connection(
                        SettingsState(
                            status = FrameworkStatus.Connected,
                            apiVersion = api,
                            settings = KeyboardSettings.readFrom(preferences),
                        ),
                        preferences,
                    )
                }
            } catch (failure: RuntimeException) {
                Log.w(TAG, "Could not read LSPosed remote preferences", failure)
                Connection(SettingsState(status = FrameworkStatus.PreferencesUnavailable))
            }
        }
        if (boundService === service) {
            remotePreferences = result.preferences
            mutableState.value = result.state
        }
    }

    @MainThread
    internal fun save(settings: KeyboardSettings) {
        operate { _, preferences, _ -> savePreferences(settings, preferences) }
    }

    @MainThread
    internal fun importSound(uri: Uri, draft: KeyboardSettings) {
        operate(SettingsNotice.SoundImported, SettingsNotice.InvalidSound) { service, preferences, current ->
            val wav = ModuleFiles.readWav(contentResolver, uri)
            val revision = ModuleFiles.stageSound(service, current, wav)
            val settings = draft.withInt(Settings.KEY_SOUND_STYLE, Settings.SOUND_IMPORTED)
                .withInt(Settings.KEY_SOUND_REVISION, revision)
                .withInt(Settings.KEY_SOUND_GENERATION, revision)
            savePreferences(settings, preferences)
        }
    }

    @MainThread
    internal fun exportBackup(uri: Uri) {
        operate(SettingsNotice.BackupExported) { service, _, current ->
            ModuleFiles.exportBackup(contentResolver, uri, service, current)
            current
        }
    }

    @MainThread
    internal fun restoreBackup(uri: Uri) {
        operate(SettingsNotice.BackupRestored, SettingsNotice.InvalidBackup) { service, preferences, current ->
            savePreferences(ModuleFiles.restoreBackup(contentResolver, uri, service, current), preferences)
        }
    }

    private fun operate(
        success: SettingsNotice? = null,
        invalid: SettingsNotice = SettingsNotice.Failed,
        action: (XposedService, SharedPreferences, KeyboardSettings) -> KeyboardSettings,
    ) {
        val service = boundService ?: return
        val preferences = remotePreferences ?: return
        val current = mutableState.value
        if (current.saving) return
        mutableState.value = current.copy(saving = true, notice = null)

        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val saved = action(service, preferences, current.settings)
                    current.copy(settings = saved, notice = success, applyHint = applyHint(current.settings, saved))
                } catch (_: InvalidModuleFile) {
                    current.copy(notice = invalid)
                } catch (_: JSONException) {
                    current.copy(notice = invalid)
                } catch (_: IllegalArgumentException) {
                    current.copy(notice = invalid)
                } catch (failure: IOException) {
                    Log.w(TAG, "Could not complete settings or file operation", failure)
                    current.copy(notice = SettingsNotice.Failed)
                } catch (failure: RuntimeException) {
                    Log.w(TAG, "Could not complete settings or file operation", failure)
                    current.copy(notice = SettingsNotice.Failed)
                }
            }
            if (remotePreferences === preferences) {
                mutableState.value = result
            }
        }
    }

    private fun savePreferences(settings: KeyboardSettings, preferences: SharedPreferences): KeyboardSettings {
        require(settings.validWaveform)
        if (!settings.saveTo(preferences)) throw IOException("LSPosed did not commit remote preferences")
        return settings
    }

    private data class Connection(val state: SettingsState, val preferences: SharedPreferences? = null)

    private companion object {
        const val TAG = "WeTypeMiuix"
    }
}

package local.wetypemiuix

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val module = application as ModuleApplication
        setContent {
            val state by module.state.collectAsStateWithLifecycle()
            SettingsScreen(state, module)
        }
    }
}

private val draftSaver = Saver<KeyboardSettings, String>(
    save = { it.toJson().toString() },
    restore = { KeyboardSettings.fromJson(JSONObject(it)) },
)

private enum class FeatureSection(
    val title: Int,
    val summary: Int,
    val destination: SettingsDestination = SettingsDestination.Features,
) {
    Gestures(R.string.gestures, R.string.gesture_section_hint),
    Feedback(R.string.feedback, R.string.feedback_section_hint),
    BottomBar(R.string.bottom_bar, R.string.bottom_bar_section_hint),
    ClipboardFilters(R.string.system_clipboard_settings, R.string.system_clipboard_settings_hint),
    WeTypeClipboard(R.string.wetype_clipboard_settings, R.string.wetype_clipboard_settings_hint),
    Backup(R.string.backup_section, R.string.backup_section_hint, SettingsDestination.About),
}

@Composable
private fun SettingsScreen(state: SettingsState, module: ModuleApplication) {
    val theme = remember { ThemeController(ColorSchemeMode.MonetSystem) }
    val settings = state.settings
    var draft by rememberSaveable(stateSaver = draftSaver) { mutableStateOf(settings) }
    var draftBase by rememberSaveable(stateSaver = draftSaver) { mutableStateOf(settings) }
    var selectedDestination by rememberSaveable { mutableStateOf(SettingsDestination.Home) }
    var feature by rememberSaveable { mutableStateOf<FeatureSection?>(null) }
    val destination = feature?.destination ?: selectedDestination
    val pageState = rememberSaveableStateHolder()
    val maintenanceScope = rememberCoroutineScope()
    var restarting by remember { mutableStateOf<RestartTarget?>(null) }
    var launcherHidden by remember { mutableStateOf(ModuleMaintenance.isLauncherHidden(module)) }
    var updatingLauncher by remember { mutableStateOf(false) }
    val connected = state.status == FrameworkStatus.Connected
    val editable = connected && !state.saving
    val hasChanges = draft != settings

    fun restart(target: RestartTarget) {
        if (restarting != null) return
        restarting = target
        maintenanceScope.launch {
            try {
                val result = ModuleMaintenance.restart(module, target)
                Toast.makeText(module, restartMessage(target, result), Toast.LENGTH_LONG).show()
            } finally {
                restarting = null
            }
        }
    }

    fun setLauncherHidden(hidden: Boolean) {
        if (updatingLauncher) return
        updatingLauncher = true
        maintenanceScope.launch {
            try {
                if (!ModuleMaintenance.setLauncherHidden(module, hidden)) {
                    Toast.makeText(module, R.string.launcher_visibility_failed, Toast.LENGTH_LONG).show()
                }
                launcherHidden = ModuleMaintenance.isLauncherHidden(module)
            } finally {
                updatingLauncher = false
            }
        }
    }

    LaunchedEffect(connected, settings) {
        if (connected && draftBase != settings) {
            draftBase = settings
            draft = settings
        }
    }

    LaunchedEffect(state.applyHint) {
        state.applyHint?.let {
            Toast.makeText(module, it, Toast.LENGTH_LONG).show()
            module.clearApplyHint()
        }
    }

    fun navigate(to: SettingsDestination) {
        selectedDestination = to
        feature = null
    }

    fun back() {
        navigate(feature?.destination ?: SettingsDestination.Home)
    }

    BackHandler(destination != SettingsDestination.Home) { back() }

    val importSound = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) module.importSound(uri, draft)
    }
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) module.exportBackup(uri)
    }
    val restoreBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) module.restoreBackup(uri)
    }
    MiuixTheme(controller = theme) {
        val background = MiuixTheme.colorScheme.background
        val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val topTitle = feature?.title ?: if (destination == SettingsDestination.Home) R.string.app_name else destination.label
        Scaffold(
            modifier = Modifier.fillMaxSize().background(background)
                .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime)),
            containerColor = background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                SmallTopAppBar(
                    title = stringResource(topTitle), color = background,
                    navigationIcon = {
                        if (feature != null) {
                            IconButton(onClick = { back() }) {
                                Icon(
                                    imageVector = MiuixIcons.Basic.ArrowRight,
                                    contentDescription = stringResource(R.string.settings_back),
                                    modifier = Modifier.scale(scaleX = -1f, scaleY = 1f),
                                )
                            }
                        }
                    },
                )
            },
            bottomBar = {
                SettingsFooter(
                    destination = destination,
                    showNavigation = !imeVisible,
                    showActions = connected && (hasChanges || state.saving),
                    saving = state.saving,
                    canDiscard = editable && hasChanges,
                    canSave = editable && hasChanges && draft.validWaveform,
                    onNavigate = { navigate(it) },
                    onDiscard = { draft = settings },
                    onSave = { module.save(draft) },
                )
            },
        ) { insets ->
            Box(
                modifier = Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets),
                contentAlignment = Alignment.TopCenter,
            ) {
                pageState.SaveableStateProvider(feature?.name ?: destination.name) {
                    Column(
                        modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth()
                            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SettingsNoticeText(state.notice)
                        if (!connected && (feature != null || destination == SettingsDestination.Theme || destination == SettingsDestination.Features)) {
                            Text(
                                text = stringResource(R.string.settings_read_only),
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                style = MiuixTheme.textStyles.body2,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                        when (feature) {
                            null -> when (destination) {
                                SettingsDestination.Home -> {
                                    FrameworkCard(state, module::reconnect)
                                    RuntimeStatusCard(module, connected)
                                    MaintenanceCard(
                                        restarting = restarting,
                                        launcherHidden = launcherHidden,
                                        updatingLauncher = updatingLauncher,
                                        onRestart = ::restart,
                                        onLauncherHiddenChange = ::setLauncherHidden,
                                    )
                                }
                                SettingsDestination.Theme -> {
                                    AppearancePanel(draft, { draft = it }, editable)
                                }
                                SettingsDestination.Features -> FeatureList { feature = it }
                                SettingsDestination.About -> AboutPage(module) { feature = FeatureSection.Backup }
                            }
                            FeatureSection.Gestures -> SwipePanel(draft, { draft = it }, editable)
                            FeatureSection.Feedback -> FeedbackPanel(draft, { draft = it }, editable) {
                                importSound.launch(arrayOf("audio/*", "application/octet-stream"))
                            }
                            FeatureSection.BottomBar -> BottomBarPanel(draft, { draft = it }, editable)
                            FeatureSection.ClipboardFilters -> ClipboardSettingsPanel(draft, { draft = it }, editable, system = true)
                            FeatureSection.WeTypeClipboard -> ClipboardSettingsPanel(draft, { draft = it }, editable, system = false)
                            FeatureSection.Backup -> {
                                BackupPanel(draft, { draft = it }, editable, {
                                    exportBackup.launch("WeTypeMiuix-settings.json")
                                }, {
                                    restoreBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                                })
                                if (editable && draft != draft.reset() && !hasChanges) {
                                    TextButton(text = stringResource(R.string.reset), onClick = { draft = draft.reset() })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsFooter(
    destination: SettingsDestination,
    showNavigation: Boolean,
    showActions: Boolean,
    saving: Boolean,
    canDiscard: Boolean,
    canSave: Boolean,
    onNavigate: (SettingsDestination) -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
) {
    if (!showNavigation && !showActions) return
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (showActions) {
            Row(
                modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(text = stringResource(R.string.discard), enabled = canDiscard, onClick = onDiscard)
                TextButton(
                    text = stringResource(if (saving) R.string.saving else R.string.save),
                    enabled = canSave, colors = ButtonDefaults.textButtonColorsPrimary(), onClick = onSave,
                )
            }
        }
        if (showNavigation) {
            SettingsNavigation(destination, onNavigate, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp))
        }
    }
}

@Composable
private fun MaintenanceCard(
    restarting: RestartTarget?,
    launcherHidden: Boolean,
    updatingLauncher: Boolean,
    onRestart: (RestartTarget) -> Unit,
    onLauncherHiddenChange: (Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        ArrowPreference(
            title = stringResource(R.string.restart_wetype),
            summary = stringResource(if (restarting == RestartTarget.WeType) R.string.restart_in_progress else R.string.restart_requires_root),
            enabled = restarting == null,
            onClick = { onRestart(RestartTarget.WeType) },
        )
        ShortcutDivider()
        ArrowPreference(
            title = stringResource(R.string.restart_clipboard_phrases),
            summary = stringResource(if (restarting == RestartTarget.ClipboardAndPhrases) R.string.restart_in_progress else R.string.restart_requires_root),
            enabled = restarting == null,
            onClick = { onRestart(RestartTarget.ClipboardAndPhrases) },
        )
        ShortcutDivider()
        SwitchPreference(
            title = stringResource(R.string.hide_launcher_entry),
            summary = stringResource(R.string.hide_launcher_entry_hint),
            checked = launcherHidden,
            enabled = !updatingLauncher,
            onCheckedChange = onLauncherHiddenChange,
        )
    }
}

private fun restartMessage(target: RestartTarget, outcome: RestartOutcome): Int = when (outcome) {
    RestartOutcome.Stopped -> when (target) {
        RestartTarget.WeType -> R.string.restart_wetype_done
        RestartTarget.ClipboardAndPhrases -> R.string.restart_clipboard_phrases_done
    }
    RestartOutcome.RootUnavailable -> R.string.restart_root_unavailable
    RestartOutcome.TargetMissing -> R.string.restart_app_missing
    RestartOutcome.NotRunning -> R.string.restart_not_running
    RestartOutcome.TimedOut -> R.string.restart_timed_out
    RestartOutcome.Failed -> R.string.restart_failed
}

@Composable
private fun AboutPage(module: ModuleApplication, onOpenBackup: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val version = remember(module) { module.packageManager.getPackageInfo(module.packageName, 0).versionName.orEmpty() }
    val repository = stringResource(R.string.module_repository_slug)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = stringResource(R.string.app_name), style = MiuixTheme.textStyles.title3)
            Text(
                text = stringResource(R.string.module_version, version),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.body2,
            )
        }
        ShortcutDivider()
        ArrowPreference(title = stringResource(R.string.module_repository), summary = repository, onClick = {
            try {
                uriHandler.openUri("https://github.com/$repository")
            } catch (_: IllegalArgumentException) {
                Toast.makeText(module, R.string.module_repository_open_failed, Toast.LENGTH_LONG).show()
            }
        })
        ShortcutDivider()
        FeatureEntry(FeatureSection.Backup) { onOpenBackup() }
    }
}

@Composable
private fun FeatureList(openFeature: (FeatureSection) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        val sections = FeatureSection.entries.filter { it.destination == SettingsDestination.Features }
        for ((index, section) in sections.withIndex()) {
            if (index != 0) ShortcutDivider()
            FeatureEntry(section, openFeature)
        }
    }
}

@Composable
private fun FeatureEntry(section: FeatureSection, openFeature: (FeatureSection) -> Unit) {
    ArrowPreference(title = stringResource(section.title), summary = stringResource(section.summary), onClick = { openFeature(section) })
}

@Composable
private fun ShortcutDivider() {
    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun SettingsNoticeText(notice: SettingsNotice?) {
    val message = when (notice) {
        SettingsNotice.Failed -> R.string.save_failed
        SettingsNotice.InvalidSound -> R.string.invalid_sound
        SettingsNotice.InvalidBackup -> R.string.invalid_backup
        SettingsNotice.SoundImported -> R.string.sound_imported
        SettingsNotice.BackupExported -> R.string.backup_exported
        SettingsNotice.BackupRestored -> R.string.backup_restored
        null -> return
    }
    val failed = notice == SettingsNotice.Failed || notice == SettingsNotice.InvalidSound ||
        notice == SettingsNotice.InvalidBackup
    Text(
        text = stringResource(message),
        color = if (failed) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
        style = MiuixTheme.textStyles.body2,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun FrameworkCard(state: SettingsState, onReconnect: () -> Unit, modifier: Modifier = Modifier) {
    val title = when (state.status) {
        FrameworkStatus.CheckingSystem -> stringResource(R.string.system_checking)
        FrameworkStatus.UnsupportedSystem -> stringResource(R.string.system_unsupported)
        FrameworkStatus.Waiting -> stringResource(R.string.framework_waiting)
        FrameworkStatus.Connecting -> stringResource(R.string.framework_connecting)
        FrameworkStatus.Connected -> stringResource(R.string.framework_connected)
        FrameworkStatus.UnsupportedApi -> stringResource(R.string.framework_unsupported, state.apiVersion ?: 0)
        FrameworkStatus.PreferencesUnavailable -> stringResource(R.string.preferences_unavailable)
    }
    val detail = when (state.status) {
        FrameworkStatus.Waiting -> stringResource(R.string.framework_enable_hint)
        FrameworkStatus.Connected -> stringResource(R.string.target_version)
        FrameworkStatus.UnsupportedApi -> stringResource(R.string.framework_api_requirement)
        FrameworkStatus.PreferencesUnavailable -> stringResource(R.string.preferences_retry_hint)
        else -> null
    }
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MiuixTheme.textStyles.title4)
            if (detail != null) {
                Text(detail, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
            }
            if (state.status == FrameworkStatus.PreferencesUnavailable) {
                TextButton(text = stringResource(R.string.retry), onClick = onReconnect)
            }
        }
    }
}

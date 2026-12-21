package local.wetypemiuix

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

internal enum class RestartTarget(val packageName: String) {
    WeType("com.tencent.wetype"),
    ClipboardAndPhrases("com.miui.phrase"),
}

internal enum class RestartOutcome {
    Stopped, RootUnavailable, TargetMissing, NotRunning, TimedOut, Failed,
}

internal object ModuleMaintenance {
    suspend fun restart(context: Context, target: RestartTarget): RestartOutcome = runInterruptible(Dispatchers.IO) {
        val targetUid = try {
            context.packageManager.getApplicationInfo(target.packageName, 0).uid
        } catch (_: PackageManager.NameNotFoundException) {
            return@runInterruptible RestartOutcome.TargetMissing
        } catch (_: SecurityException) {
            return@runInterruptible RestartOutcome.Failed
        }

        // Force-stopping the selected IME can make Android select a different default keyboard.
        val command = $$"""
            [ "$(/system/bin/id -u)" = 0 ] || exit 40
            processes="$(/system/bin/toybox ps -A -w -o UID,PID,NAME 2>/dev/null)" || exit 42
            stopped=0
            failed=0
            {
                # Toybox prints a header even when its column titles are empty.
                read -r uid_column pid_column name_column || exit 42
                [ "$uid_column $pid_column $name_column" = "UID PID NAME" ] || exit 42
                while read -r uid pid name; do
                    [ "$uid" = "$${targetUid}" ] || continue
                    case "$name" in
                        '$${target.packageName}'|'$${target.packageName}':?*) ;;
                        *) continue ;;
                    esac
                    case "$pid" in
                        ''|*[!0-9]*|0|1) continue ;;
                    esac
                    if ! current="$(/system/bin/toybox ps -w -p "$pid" -o UID,PID,NAME 2>/dev/null)"; then
                        [ ! -d "/proc/$pid" ] || failed=1
                        continue
                    fi
                    if ! {
                        read -r uid_column pid_column name_column &&
                        [ "$uid_column $pid_column $name_column" = "UID PID NAME" ] &&
                        read -r current_uid current_pid current_name
                    } <<CURRENT
            $current
            CURRENT
                    then
                        [ ! -d "/proc/$pid" ] || failed=1
                        continue
                    fi
                    [ "$current_uid" = "$uid" ] && [ "$current_pid" = "$pid" ] && [ "$current_name" = "$name" ] || continue
                    if /system/bin/kill -KILL "$pid" 2>/dev/null; then
                        stopped=1
                    else
                        [ ! -d "/proc/$pid" ] || failed=1
                    fi
                done
            } <<PROCESSES
            $processes
            PROCESSES
            [ "$failed" = 0 ] || exit 42
            [ "$stopped" = 1 ] || exit 41
        """.trimIndent()
        val process = try {
            ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        } catch (_: IOException) {
            return@runInterruptible RestartOutcome.RootUnavailable
        } catch (_: SecurityException) {
            return@runInterruptible RestartOutcome.RootUnavailable
        }

        try {
            if (!process.waitFor(20, TimeUnit.SECONDS)) return@runInterruptible RestartOutcome.TimedOut
            when (process.exitValue()) {
                0 -> RestartOutcome.Stopped
                41 -> RestartOutcome.NotRunning
                42 -> RestartOutcome.Failed
                else -> RestartOutcome.RootUnavailable
            }
        } finally {
            if (process.isAlive) process.destroyForcibly() else process.destroy()
        }
    }

    fun isLauncherHidden(context: Context): Boolean = when (
        context.packageManager.getComponentEnabledSetting(launcherAlias(context))
    ) {
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> true
        else -> false
    }

    suspend fun setLauncherHidden(context: Context, hidden: Boolean): Boolean = withContext(Dispatchers.IO) {
        val state = if (hidden) PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        try {
            context.packageManager.setComponentEnabledSetting(
                launcherAlias(context),
                state,
                PackageManager.DONT_KILL_APP,
            )
            isLauncherHidden(context) == hidden
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun launcherAlias(context: Context) = ComponentName(context.packageName, "local.wetypemiuix.LauncherAlias")
}

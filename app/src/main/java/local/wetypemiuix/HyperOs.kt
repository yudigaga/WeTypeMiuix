package local.wetypemiuix

import android.os.Build
import java.io.IOException

internal object HyperOs {
    val isSupported: Boolean by lazy {
        isMiuiOrHyperOsBuild(Build.MANUFACTURER, Build.BRAND, Build.VERSION.INCREMENTAL) ||
            listOf("ro.mi.os.version.code", "ro.miui.ui.version.code").any {
                readSystemProperty(it)?.toIntOrNull()?.let { code -> code > 0 } == true
            }
    }

    private val vendors = setOf("xiaomi", "redmi", "poco")
    private val osBuild = Regex("^OS[1-9]\\d*\\..+$", RegexOption.IGNORE_CASE)
    private val miuiBuild = Regex("^V[1-9]\\d*\\..+$", RegexOption.IGNORE_CASE)

    internal fun isMiuiOrHyperOsBuild(manufacturer: String, brand: String, incremental: String): Boolean =
        (manufacturer.lowercase() in vendors || brand.lowercase() in vendors) &&
            (osBuild.matches(incremental) || miuiBuild.matches(incremental))

    private fun readSystemProperty(name: String): String? = try {
        val process = ProcessBuilder("/system/bin/getprop", name).start()
        try {
            process.inputStream.bufferedReader().use { it.readLine() }?.trim()
        } finally {
            process.destroy()
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

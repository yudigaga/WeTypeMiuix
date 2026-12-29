package local.wetypemiuix.hook

internal enum class WeTypeVersion(val versionName: String) {
    V402("4.0.2"),
    V405("4.0.5");

    val settingsClass get() = select("com.tencent.wetype.plugin.hld.utils.h1", "com.tencent.wetype.plugin.hld.utils.n1")
    val metricsClass get() = select("com.tencent.wetype.plugin.hld.utils.l1", "com.tencent.wetype.plugin.hld.utils.r1")

    fun <T> select(v402: T, v405: T): T = when (this) {
        V402 -> v402
        V405 -> v405
    }

    companion object {
        // Both APKs report 60201, but even identical method signatures can have different meanings.
        fun resolve(versionName: String?, versionCode: Long): WeTypeVersion? =
            if (versionCode == 60201L) entries.find { it.versionName == versionName } else null
    }
}

package local.wetypemiuix.hook

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import java.io.IOException
import local.wetypemiuix.R
import local.wetypemiuix.monetToneColor
import org.xmlpull.v1.XmlPullParserException

internal class HostMonetAssets(context: Context, moduleInfo: ApplicationInfo) {
    private val app = context.applicationContext
    val night: Boolean get() = app.isNightUi()

    private val moduleResources by lazy {
        try {
            app.packageManager.getResourcesForApplication(moduleInfo)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    @Volatile private var palette: Palette? = null
    private val drawableColors = ThreadLocal<Map<Int, Int>>()
    private class IconCache(val colors: Map<Int, Int>) {
        val drawables = LruCache<Int, Drawable.ConstantState>(60)
    }
    @Volatile private var icons: IconCache? = null

    @Suppress("DEPRECATION")
    private class Palette(val resources: Resources) {
        val table = MonetColorTable({ monetToneColor(resources, it) }, { resources.getColor(it) })
    }

    @Synchronized
    fun refreshPalette() {
        // A fresh PackageManager lookup uses the current user's framework overlay paths.
        val fresh = try {
            app.packageManager.getResourcesForApplication("android")
        } catch (_: PackageManager.NameNotFoundException) {
            palette?.resources ?: app.resources
        }
        palette = Palette(fresh)
    }

    private fun current(): Palette = palette ?: synchronized(this) {
        if (palette == null) refreshPalette()
        checkNotNull(palette)
    }

    fun paletteResources(): Resources = current().resources
    fun color(role: MonetToneRole): Int = current().table.color(role)

    fun inflationColor(id: Int): Int? = drawableColors.get()?.get(id)

    fun drawable(replacementId: Int): Drawable? {
        if (Build.VERSION.SDK_INT < 34 || replacementId == 0) return null
        val resources = moduleResources ?: return null
        val colors = current().table.platformColors ?: return null
        val cache = icons?.takeIf { it.colors == colors } ?: IconCache(colors).also { icons = it }
        cache.drawables.get(replacementId)?.let { return it.newDrawable(resources).mutate() }
        val previous = drawableColors.get()
        drawableColors.set(colors)
        return try {
            // Inflate from the XML so an old framework drawable cache cannot keep a startup color.
            resources.getXml(replacementId).use { Drawable.createFromXml(resources, it, null) }.also { drawable ->
                drawable.constantState?.let { cache.drawables.put(replacementId, it) }
            }.mutate()
        } catch (_: Resources.NotFoundException) {
            null
        } catch (_: XmlPullParserException) {
            null
        } catch (_: IOException) {
            null
        } finally {
            if (previous == null) drawableColors.remove() else drawableColors.set(previous)
        }
    }
}

internal class MonetColorTable(private val tone: (MonetToneRole) -> Int, platform: (Int) -> Int) {
    private val tones = java.util.EnumMap<MonetToneRole, Int>(MonetToneRole::class.java)
    @Synchronized
    fun color(role: MonetToneRole): Int = tones.getOrPut(role) { tone(role) }

    val platformColors: Map<Int, Int>? by lazy {
        try {
            drawablePlatformColors.associateWith(platform)
        } catch (_: Resources.NotFoundException) {
            null
        }
    }
}

private val drawablePlatformColors = intArrayOf(
    android.R.color.system_on_surface_light,
    android.R.color.system_on_surface_dark,
    android.R.color.system_primary_fixed_dim,
    android.R.color.system_surface_container_lowest_light,
    android.R.color.system_surface_container_highest_dark,
)

// The overlay uses the 4.0.2 drawable table. Each range has a constant shift in 4.0.5's R.drawable.
internal fun WeTypeVersion.monetDrawableKey(id: Int): Int = when (this) {
    WeTypeVersion.V402 -> id
    WeTypeVersion.V405 -> when (id) {
        in 0x7f0800a7..0x7f08012f -> id - 2
        in 0x7f080161..0x7f08031c -> id - 3
        in 0x7f08038b..0x7f08039a -> id - 9
        else -> 0
    }
}

internal fun weTypeMonetDrawable(resourceId: Int): Int = when (resourceId) {
    0x7f0800a5 -> R.drawable.wetype_monet_cs
    0x7f08012c -> R.drawable.wetype_monet_icon_app_plus_setup_sticker
    0x7f08012d -> R.drawable.wetype_monet_icon_app_plus_setup_sticker_dark
    0x7f08015e -> R.drawable.wetype_monet_icon_candidate_tip_toast_show
    0x7f080187 -> R.drawable.wetype_monet_icon_custom_toolbar_sticker
    0x7f080197 -> R.drawable.wetype_monet_icon_emojibar_sticker
    0x7f0801ad -> R.drawable.wetype_monet_icon_illustration_gif
    0x7f0801c0 -> R.drawable.wetype_monet_icon_keys_back
    0x7f0801c1 -> R.drawable.wetype_monet_icon_keys_back_pressed
    0x7f0801c2 -> R.drawable.wetype_monet_icon_keys_capslock
    0x7f0801c3 -> R.drawable.wetype_monet_icon_keys_capslock_dark
    0x7f0801c4 -> R.drawable.wetype_monet_icon_keys_capslocked
    0x7f0801c5 -> R.drawable.wetype_monet_icon_keys_capslocked_dark
    0x7f0801c7 -> R.drawable.wetype_monet_icon_keys_delete
    0x7f0801c8 -> R.drawable.wetype_monet_icon_keys_delete_dark
    0x7f0801c9 -> R.drawable.wetype_monet_icon_keys_delete_pressed
    0x7f0801cb -> R.drawable.wetype_monet_icon_keys_emoji
    0x7f0801cc -> R.drawable.wetype_monet_icon_keys_emoji_dark
    0x7f0801d2 -> R.drawable.wetype_monet_icon_keys_outlinedcapslock
    0x7f0801d3 -> R.drawable.wetype_monet_icon_keys_outlinedcapslock_dark
    0x7f0801e3 -> R.drawable.wetype_monet_icon_keys_voice
    0x7f0801e4 -> R.drawable.wetype_monet_icon_keys_voice_dark
    0x7f08020f -> R.drawable.wetype_monet_icon_remarks_translate
    0x7f080210 -> R.drawable.wetype_monet_icon_remarks_translate_dark
    0x7f0802bc -> R.drawable.wetype_monet_icon_toolbar_sticker
    0x7f0802d1 -> R.drawable.wetype_monet_icon_translate_arrow
    0x7f0802d2 -> R.drawable.wetype_monet_icon_translate_arrow_dark
    0x7f0802e0 -> R.drawable.wetype_monet_icon_voice_sound
    0x7f080390 -> R.drawable.wetype_monet_j8
    0x7f080391 -> R.drawable.wetype_monet_j9
    else -> 0
}

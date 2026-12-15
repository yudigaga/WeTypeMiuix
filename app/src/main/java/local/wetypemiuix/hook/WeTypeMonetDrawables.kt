package local.wetypemiuix.hook

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.util.LruCache
import java.io.IOException
import local.wetypemiuix.R
import local.wetypemiuix.monetToneColor
import org.xmlpull.v1.XmlPullParserException

internal class HostMonetAssets(private val ime: InputMethodService, moduleInfo: ApplicationInfo) {
    private val moduleResources by lazy {
        try {
            ime.packageManager.getResourcesForApplication(moduleInfo)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    @Volatile private var systemPalette: Resources? = null
    @Volatile private var initialLookupAttempted = false
    private val drawableColors = ThreadLocal<Map<Int, Int>>()
    private val drawables = LruCache<Pair<Int, Map<Int, Int>>, Drawable.ConstantState>(60)

    fun refreshPalette() {
        // A fresh PackageManager lookup uses the current user's framework overlay paths.
        val fresh = try {
            ime.packageManager.getResourcesForApplication("android")
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        if (fresh != null) systemPalette = fresh
        initialLookupAttempted = true
    }

    fun paletteResources(host: Resources): Resources {
        if (!initialLookupAttempted) refreshPalette()
        return systemPalette ?: ime.baseContext?.resources ?: host
    }

    fun color(host: Resources, role: MonetToneRole): Int = monetToneColor(paletteResources(host), role)

    fun inflationColor(id: Int): Int? = drawableColors.get()?.get(id)

    @Suppress("DEPRECATION")
    fun drawable(host: Resources, replacementId: Int): Drawable? {
        if (Build.VERSION.SDK_INT < 34 || replacementId == 0) return null
        val resources = moduleResources ?: return null
        val palette = paletteResources(host)
        val colors = try {
            drawablePlatformColors.associateWith { palette.getColor(it) }
        } catch (_: Resources.NotFoundException) {
            return null
        }
        val key = replacementId to colors
        drawables.get(key)?.let { return it.newDrawable(resources).mutate() }
        val previous = drawableColors.get()
        drawableColors.set(colors)
        return try {
            // Inflate from the XML so an old framework drawable cache cannot keep a startup color.
            resources.getXml(replacementId).use { Drawable.createFromXml(resources, it, null) }.also { drawable ->
                drawable.constantState?.let { drawables.put(key, it) }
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

private val drawablePlatformColors = intArrayOf(
    android.R.color.system_on_surface_light,
    android.R.color.system_on_surface_dark,
    android.R.color.system_primary_fixed_dim,
    android.R.color.system_surface_container_lowest_light,
    android.R.color.system_surface_container_highest_dark,
)

// Original resource IDs from the WeType 60201 target table and the supplied v27 overlay.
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

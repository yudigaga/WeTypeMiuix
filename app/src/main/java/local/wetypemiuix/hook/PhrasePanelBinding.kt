package local.wetypemiuix.hook

import android.content.Context
import android.content.res.Resources
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.reflect.ParameterizedType
import local.wetypemiuix.MiuiClipboardCategory
import local.wetypemiuix.MiuiClipboardSearchQuery
import local.wetypemiuix.MiuiClipboardSource

internal class PhrasePanelBinding(popup: Class<*>) {
    val adapter = popup.phraseField("mInputMethodPhraseAdapter")
    private val adapterClass = adapter.type
    private val holder = Class.forName("${adapterClass.name}\$ViewHolder", false, adapterClass.classLoader)
    private val list = adapterClass.phraseField("mPhraseList")
    private val model = (list.genericType as? ParameterizedType)?.actualTypeArguments?.singleOrNull() as? Class<*>
        ?: Class.forName("A0.f", false, popup.classLoader)
    private val words = model.getMethod("getWords").apply { isAccessible = true }
    private val linkUrl = Class.forName("com.miui.inputmethod.MiuiClipboardManager", false, popup.classLoader)
        .phraseMethod("getClipLinkUrl", String::class.java)
    private val itemLayout = holder.phraseField("itemLayout")
    private val textItem = holder.phraseField("textItem")
    private val actions = listOf(itemLayout, holder.phraseField("editView"), holder.phraseField("deleteView"))
    private val icons = ClipboardSourceIcons()

    val itemCount = adapterClass.phraseMethod("getItemCount")
    val bindRow = adapterClass.phraseMethod("onBindViewHolder", holder, Int::class.javaPrimitiveType!!)
    val setList = adapterClass.phraseMethod("setPhraseList", ArrayList::class.java)
    val closeRows = adapterClass.phraseMethod("closeAll")

    fun source(adapter: Any) = list.get(adapter) as List<*>

    fun words(item: Any) = words.invoke(item) as? String ?: ""

    fun isLink(text: String) = !(linkUrl.invoke(null, text) as? String).isNullOrEmpty()

    fun recordBinding(boundItems: MutableMap<View, Any>, holder: Any, item: Any?) {
        for (field in actions) {
            val action = field.get(holder) as View
            if (item == null) boundItems.remove(action) else boundItems[action] = item
        }
    }

    fun bindSource(holder: Any, context: Context, source: MiuiClipboardSource?, show: Boolean, palette: MiuiClipboardMonetPalette?) {
        val row = itemLayout.get(holder) as LinearLayout
        val text = textItem.get(holder) as TextView
        palette?.let {
            row.backgroundTintList = it.cardTint
            text.setTextColor(it.text)
        }
        val existing = row.getChildAt(row.childCount - 1)?.tag as? PhraseSourceLine
        if (!show) {
            existing?.hide()
            return
        }
        val footer = existing ?: PhraseSourceLine(row, text, icons)
        footer.bind(context, source, palette?.secondaryText ?: text.currentTextColor)
    }
}

internal fun projectPhraseRows(
    source: List<*>,
    category: MiuiClipboardCategory?,
    query: MiuiClipboardSearchQuery?,
    words: (Any) -> String,
    isLink: (String) -> Boolean,
    origin: (Any) -> MiuiClipboardSource?,
): List<Any> {
    val rows = source.toTypedArray().filterNotNull()
    return when {
        query != null -> rows.filter { query.matches(words(it)) || query.matchesSource(origin(it)) }
        category == MiuiClipboardCategory.Text -> rows.filterNot { isLink(words(it)) }
        category == MiuiClipboardCategory.Link -> rows.filter { isLink(words(it)) }
        else -> rows
    }
}

internal fun View.isPhraseRowAction(): Boolean = try {
    when (resources.getResourceEntryName(id)) {
        "phrase_item_layout", "phrase_edit_button", "phrase_delete_button" -> true
        else -> false
    }
} catch (_: Resources.NotFoundException) {
    false
}

private class PhraseSourceLine(row: LinearLayout, phraseText: TextView, private val icons: ClipboardSourceIcons) {
    private val caption = LinearLayout(row.context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val icon = ImageView(row.context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val label = TextView(row.context).apply {
        textSize = 11f
        alpha = 0.75f
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }
    private var generation = 0

    init {
        val textParams = phraseText.layoutParams as LinearLayout.LayoutParams
        phraseText.layoutParams = textParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
        caption.addView(icon, LinearLayout.LayoutParams(row.dp(14), row.dp(14)).apply { marginEnd = row.dp(2) })
        caption.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        caption.tag = this
        row.addView(caption, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = textParams.marginStart
            marginEnd = textParams.marginEnd
            bottomMargin = textParams.bottomMargin
        })
    }

    fun hide() {
        generation++
        caption.visibility = View.GONE
        icon.setImageDrawable(null)
    }

    fun bind(context: Context, source: MiuiClipboardSource?, color: Int) {
        val version = ++generation
        caption.visibility = View.VISIBLE
        label.text = source?.label ?: MiuiClipboardSource.UNKNOWN_LABEL
        label.setTextColor(color)
        icon.setImageDrawable(null)
        icon.visibility = View.GONE
        if (source != null) icons.get(context, source.packageName) { bitmap ->
            if (generation == version && bitmap != null) {
                icon.setImageBitmap(bitmap)
                icon.visibility = View.VISIBLE
            }
        }
    }

    private fun View.dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}

private fun Class<*>.phraseField(name: String) = getDeclaredField(name).apply { isAccessible = true }

private fun Class<*>.phraseMethod(name: String, vararg types: Class<*>) =
    getDeclaredMethod(name, *types).apply { isAccessible = true }

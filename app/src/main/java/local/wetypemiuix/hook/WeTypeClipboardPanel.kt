package local.wetypemiuix.hook

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupWindow
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.error.HookFailedError
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.Executors
import local.wetypemiuix.MiuiClipboardCategory
import local.wetypemiuix.MiuiClipboardSearchQuery
import local.wetypemiuix.MiuiClipboardSource
import local.wetypemiuix.Settings

private const val HLD = "com.tencent.wetype.plugin.hld"
private val link = Regex("(?:https?://|www\\.)\\S+", RegexOption.IGNORE_CASE)

internal fun XposedInterface.installWeTypeClipboardPanel(
    loader: ClassLoader,
    ime: InputMethodService,
    preferences: SharedPreferences,
    panels: NativePanels,
    search: MiuiClipboardInlineSearch,
    origins: WeTypeClipboardSource,
    files: () -> WeTypeClipboardFiles?,
) {
    val hooks = mutableListOf<XposedInterface.HookHandle>()
    try {
        val binding = WeTypeHistoryBinding(loader)
        val byPage = WeakHashMap<Any, WeakReference<WeTypeHistoryPanel>>()
        val byScroll = WeakHashMap<View, WeakReference<WeTypeHistoryPanel>>()
        val synthetic = java.util.Collections.synchronizedMap(WeakHashMap<Any, WeTypeClipboardAttachment>())
        val footerByHolder = WeakHashMap<Any, WeTypeSourceLine>()
        val icons = ClipboardSourceIcons()
        val worker = Executors.newSingleThreadExecutor()
        val main = Handler(Looper.getMainLooper())
        fun intercept(method: java.lang.reflect.Method, callback: XposedInterface.Hooker) {
            hooks += hook(method).intercept(callback)
        }

        intercept(binding.create) { chain ->
            val result = chain.proceed()
            val page = chain.thisObject!!
            if (byPage[page]?.get() != null) return@intercept result
            val scroll = binding.scroll.invoke(page) as? View ?: return@intercept result
            val parent = scroll.parent as? ViewGroup ?: return@intercept result
            val params = scroll.layoutParams
            val index = parent.indexOfChild(scroll)
            val panel = WeTypeHistoryPanel(scroll, ime, preferences, binding, panels, search, origins, files, worker, main, icons, synthetic)
            panel.container.id = scroll.id
            parent.removeView(scroll)
            scroll.id = View.NO_ID
            panel.container.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            parent.addView(panel.container, index, params)
            byPage[page] = WeakReference(panel)
            byScroll[scroll] = WeakReference(panel)
            result
        }
        intercept(binding.selectTab) { chain ->
            val panel = byPage[chain.thisObject]?.get()
            val clipboardTab = chain.getArg(0) == 0
            panel?.select(clipboardTab && binding.isClipboardEnabled())
            chain.proceed()
        }
        intercept(binding.exit) { chain ->
            byPage[chain.thisObject]?.get()?.select(false)
            chain.proceed()
        }
        intercept(binding.setList) { chain ->
            val panel = byScroll[chain.thisObject]?.get() ?: return@intercept chain.proceed()
            val original = chain.getArg(0) as? List<*> ?: return@intercept chain.proceed()
            panel.setOriginal(original.filterNotNull())
            val visible = panel.projected()
            panel.showEmpty(visible.isEmpty())
            chain.proceed(arrayOf(visible.map(WeTypeHistoryRow::record)))
        }
        intercept(binding.fold) { chain ->
            val adapter = chain.thisObject!!
            val scroll = binding.adapterListener.get(adapter)
            if (byScroll[scroll]?.get() == null) return@intercept chain.proceed()
            binding.splitPosition.setInt(adapter, -1)
            binding.foldedRecords.set(adapter, binding.adapterRecords.get(adapter))
            null
        }
        intercept(binding.delete) { chain ->
            val record = chain.getArg(1) ?: return@intercept chain.proceed()
            if (synthetic.containsKey(record)) return@intercept false
            val result = chain.proceed()
            if (result == true) byScroll[chain.thisObject]?.get()?.removeOriginal(record)
            result
        }
        intercept(binding.copy) { chain ->
            val record = chain.getArg(0) ?: return@intercept chain.proceed()
            val attachment = synthetic[record] ?: return@intercept chain.proceed()
            byScroll[chain.thisObject]?.get()?.pasteAttachment(attachment)
            null
        }
        intercept(binding.bindRow) { chain ->
            val result = chain.proceed()
            val holder = chain.thisObject!!
            val record = chain.getArg(0) ?: return@intercept result
            val attachment = synthetic[record]
            val showSource = !preferences.getBoolean(Settings.KEY_WETYPE_CLIPBOARD_HIDE_SOURCE, false)
            (binding.moreButton.get(holder) as View).visibility = if (attachment == null) View.VISIBLE else View.INVISIBLE
            if (!showSource && attachment?.thumbnail == null && footerByHolder[holder] == null) return@intercept result
            val footer = footerByHolder[holder] ?: run {
                val card = binding.card.get(holder) as? RelativeLayout ?: return@intercept result
                val keys = binding.keys.get(holder) as View
                if (keys.parent !== card) return@intercept result
                val row = WeTypeSourceLine(card, icons)
                card.addView(row.view, RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    addRule(RelativeLayout.BELOW, keys.id)
                    marginStart = card.dp(10)
                    marginEnd = card.dp(10)
                    bottomMargin = card.dp(3)
                })
                footerByHolder[holder] = row
                row
            }
            footer.bind(if (showSource) attachment?.source ?: origins.get(record) else null,
                (binding.contentText.get(holder) as TextView).currentTextColor, attachment?.thumbnail, showSource)
            result
        }
        intercept(binding.longClick) { chain ->
            val record = binding.holderRecord.get(chain.thisObject)
            if (record != null && synthetic.containsKey(record)) true else chain.proceed()
        }
        deoptimize(binding.loadRows)
        deoptimize(binding.rebuildAdapter)
        moduleLog(preferences, Log.INFO, "Installed WeType clipboard panel filters, sources and search")
    } catch (error: ReflectiveOperationException) {
        hooks.asReversed().forEach { it.unhook() }
        moduleLog(preferences, Log.WARN, "WeType clipboard panel interfaces were not found", error)
    } catch (error: HookFailedError) {
        hooks.asReversed().forEach { it.unhook() }
        moduleLog(preferences, Log.WARN, "WeType clipboard panel hooks could not be installed", error)
    }
}

private class WeTypeHistoryBinding(loader: ClassLoader) {
    private val page = loader.loadClass("$HLD.keyboard.S15CustomPhraseAndClipboardKeyboard")
    private val list = loader.loadClass("$HLD.clipboard.ImeClipboardScrollView")
    private val model = loader.loadClass("$HLD.clipboard.C")
    private val adapter = loader.loadClass("$HLD.clipboard.v")
    private val holder = loader.loadClass("$HLD.clipboard.z")
    private val enabledType = loader.loadClass("$HLD.candidate.a0")
    private val enabledManager = enabledType.getField("a")
    private val enabled = enabledType.method("O")
    private val int = Int::class.javaPrimitiveType!!
    private val bool = Boolean::class.javaPrimitiveType!!
    private val time = Long::class.javaPrimitiveType!!
    val create = page.method("c0")
    val selectTab = page.method("e1", int, bool, bool)
    val exit = page.method("f0")
    val scroll = page.method("getClipboardListContainerRv")
    val setList = list.method("setList", List::class.java)
    val refresh = list.method("t")
    val rebuildAdapter = adapter.method("y")
    val loadRows = loader.loadClass("$HLD.keyboard.S15CustomPhraseAndClipboardKeyboard\$i\$a").method("invokeSuspend", Any::class.java)
    val delete = list.method("j", int, model)
    val copy = list.method("m", model, int)
    val fold = adapter.method("q")
    val adapterRecords = adapter.field("b")
    val adapterListener = adapter.field("c")
    val foldedRecords = adapter.field("k")
    val splitPosition = adapter.field("l")
    val bindRow = holder.method("i", model, int, int, Float::class.javaPrimitiveType!!, int, bool, bool, loader.loadClass("$HLD.clipboard.s\$a"))
    val longClick = holder.method("onLongClick", View::class.java)
    val holderRecord = holder.field("r")
    val contentText = holder.field("i")
    val moreButton = holder.field("j")
    val card = holder.field("e")
    val keys = holder.field("g")
    private val getContent = model.method("a")
    private val getTime = model.method("c")
    private val constructor = model.getConstructor()
    private val setContent = model.method("s", String::class.java)
    private val setTime = model.method("u", time)

    fun isClipboardEnabled() = enabled.invoke(enabledManager.get(null)) == true
    fun content(record: Any) = getContent.invoke(record) as String
    fun timestamp(record: Any) = getTime.invoke(record) as Long
    fun newAttachment(attachment: WeTypeClipboardAttachment): Any = constructor.newInstance().also {
        setContent.invoke(it, attachment.title)
        setTime.invoke(it, attachment.timestamp)
    }
}

private data class WeTypeHistoryRow(
    val record: Any,
    val category: MiuiClipboardCategory,
    val title: String,
    val timestamp: Long,
    val source: MiuiClipboardSource?,
    val attachment: WeTypeClipboardAttachment? = null,
) {
    fun matches(query: MiuiClipboardSearchQuery): Boolean = query.matchesSource(source) ||
        query.matches(title) || attachment?.names?.any(query::matches) == true
}

private class WeTypeHistoryPanel(
    private val scroll: View,
    private val ime: InputMethodService,
    private val preferences: SharedPreferences,
    private val binding: WeTypeHistoryBinding,
    private val panels: NativePanels,
    private val controller: MiuiClipboardInlineSearch,
    private val origins: WeTypeClipboardSource,
    private val files: () -> WeTypeClipboardFiles?,
    private val worker: java.util.concurrent.Executor,
    private val main: Handler,
    private val icons: ClipboardSourceIcons,
    private val synthetic: MutableMap<Any, WeTypeClipboardAttachment>,
) {
    val container = LinearLayout(scroll.context).apply { orientation = LinearLayout.VERTICAL }
    private val toolbar = LinearLayout(scroll.context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val empty = textView(container, "剪贴板暂无内容").apply {
        gravity = Gravity.CENTER
        visibility = View.GONE
    }
    private var category: MiuiClipboardCategory? = null
    private var original: List<Any> = emptyList()
    private var attachments: List<WeTypeHistoryRow> = emptyList()
    private var active = false
    private var generation = 0
    private var displayedMask = -1
    private var searchVisible = false

    init {
        container.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, toolbar.dp(32)))
        container.addView(empty, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, toolbar.dp(44)))
        container.visibility = View.GONE
        updateToolbar()
    }

    private fun updateToolbar() {
        val mask = preferences.getInt(Settings.KEY_WETYPE_CLIPBOARD_FILTERS,
            preferences.getInt(Settings.KEY_MIUI_CLIPBOARD_FILTERS, MiuiClipboardCategory.ALL))
        val showSearch = !preferences.getBoolean(Settings.KEY_WETYPE_CLIPBOARD_HIDE_SEARCH, false)
        if (mask == displayedMask && searchVisible == showSearch) return
        displayedMask = mask
        searchVisible = showSearch
        val choices = MiuiClipboardCategory.tabs(mask)
        if (category !in choices) category = null
        toolbar.removeAllViews()
        val tabs = choices.map { value -> textView(toolbar, value?.label ?: "全部").apply { gravity = Gravity.CENTER } }
        fun updateTabs() = tabs.forEachIndexed { index, tab ->
            tab.isSelected = choices[index] == category
            tab.alpha = if (tab.isSelected) 1f else 0.66f
        }
        tabs.forEachIndexed { index, tab ->
            toolbar.addView(tab, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            tab.setOnClickListener {
                category = choices[index]
                updateTabs()
                refresh()
            }
        }
        if (showSearch) {
            val searchButton = ClipboardSearchButton(toolbar.context, tabs.first().currentTextColor)
            searchButton.setOnClickListener { openSearch() }
            toolbar.addView(searchButton, LinearLayout.LayoutParams(toolbar.dp(38), ViewGroup.LayoutParams.MATCH_PARENT))
        }
        updateTabs()
    }

    fun setOriginal(value: List<Any>) { original = value }
    fun removeOriginal(record: Any) { original = original.filterNot { it === record } }
    fun showEmpty(isEmpty: Boolean) {
        empty.text = category?.let { "暂无${it.label}" } ?: "剪贴板暂无内容"
        empty.visibility = if (isEmpty) View.VISIBLE else View.GONE
    }

    fun select(show: Boolean) {
        active = show
        container.visibility = if (show) View.VISIBLE else View.GONE
        val revision = ++generation
        if (!show) return
        original = emptyList()
        attachments = emptyList()
        scroll.visibility = View.GONE
        updateToolbar()
        showEmpty(true)
        if (preferences.getBoolean(Settings.KEY_WETYPE_CLIPBOARD_HIDE_SYSTEM_ATTACHMENTS, false)) return
        val bridge = files() ?: return
        worker.execute {
            val entries = bridge.load(ime)
            main.post {
                if (!active || generation != revision) return@post
                attachments = entries.map { entry ->
                    val record = binding.newAttachment(entry)
                    synthetic[record] = entry
                    WeTypeHistoryRow(record, entry.category, entry.title, entry.timestamp, entry.source, entry)
                }
                if (attachments.isNotEmpty()) refresh()
            }
        }
    }

    private fun all(): List<WeTypeHistoryRow> = (original.map { record ->
        val content = binding.content(record)
        WeTypeHistoryRow(record, if (link.containsMatchIn(content)) MiuiClipboardCategory.Link else MiuiClipboardCategory.Text,
            content, binding.timestamp(record), origins.get(record))
    } + attachments).sortedByDescending(WeTypeHistoryRow::timestamp)

    fun projected() = all().filter { category == null || category == it.category }

    private fun refresh() {
        binding.setList.invoke(scroll, original)
        if (projected().isNotEmpty() || original.isNotEmpty() || attachments.isNotEmpty()) scroll.visibility = View.VISIBLE
        binding.refresh.invoke(scroll)
    }

    fun pasteAttachment(entry: WeTypeClipboardAttachment) {
        val target = ime.currentInputConnection ?: return
        val bridge = files() ?: return
        worker.execute {
            if (!bridge.paste(ime, entry, target)) main.post {
                Toast.makeText(ime, "当前输入框未接收此附件", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openSearch() {
        val showSource = !preferences.getBoolean(Settings.KEY_WETYPE_CLIPBOARD_HIDE_SOURCE, false)
        val anchor = ime.window?.window?.decorView ?: return
        val content = LinearLayout(ime).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                setColor(android.util.TypedValue().let {
                    if (ime.theme.resolveAttribute(android.R.attr.colorBackground, it, true)) it.data else android.graphics.Color.WHITE
                })
            }
        }
        val typing = LinearLayout(ime).apply { gravity = Gravity.CENTER_VERTICAL }
        val input = controller.createEditor(ime).apply {
            id = View.generateViewId()
            hint = "搜索剪贴板"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            showSoftInputOnFocus = false
            filters = arrayOf(InputFilter.LengthFilter(200))
        }
        val list = ListView(ime)
        val popup = PopupWindow(content, ViewGroup.LayoutParams.MATCH_PARENT, content.dp(200), false)
        val rows = all()
        var visible = rows
        val adapter = object : BaseAdapter() {
            override fun getCount() = visible.size
            override fun getItem(position: Int) = visible[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val item = getItem(position)
                val line = LinearLayout(parent.context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(8), dp(5), dp(8), dp(5))
                }
                val title = textView(line, item.title).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
                line.addView(title)
                val source = WeTypeSourceLine(line, icons)
                line.addView(source.view)
                source.bind(item.source, title.currentTextColor, item.attachment?.thumbnail, showSource)
                return line
            }
        }
        list.adapter = adapter
        val results = FrameLayout(ime)
        results.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val noResults = textView(results, "没有匹配的条目").apply { gravity = Gravity.CENTER }
        results.addView(noResults, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        list.emptyView = noResults
        input.doAfterTextChanged { value ->
            val query = MiuiClipboardSearchQuery(value?.toString().orEmpty())
            visible = if (query.isEmpty) rows else rows.filter { it.matches(query) }
            adapter.notifyDataSetChanged()
        }
        typing.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        val closeButton = ClipboardSearchButton(typing.context, input.currentTextColor, close = true)
        closeButton.setOnClickListener {
            popup.dismiss()
            if (ime.isInputViewShown) panels.openClipboard(ime)
        }
        typing.addView(closeButton, LinearLayout.LayoutParams(content.dp(38), ViewGroup.LayoutParams.MATCH_PARENT))
        content.addView(typing, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, content.dp(40)))
        content.addView(results, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        list.setOnItemClickListener { _, _, position, _ ->
            val selected = visible.getOrNull(position) ?: return@setOnItemClickListener
            popup.dismiss()
            if (selected.attachment != null) pasteAttachment(selected.attachment)
            else binding.copy.invoke(scroll, selected.record, position)
        }
        popup.setOnDismissListener { controller.finish(popup, dismissing = true) }
        if (!panels.openTypingKeyboard(ime)) return
        anchor.post {
            if (!anchor.isAttachedToWindow || !ime.isInputViewShown) return@post
            popup.showAtLocation(anchor, Gravity.BOTTOM, 0, 0)
            content.post {
                if (!controller.start(popup, ime, input) {} && popup.isShowing) {
                    popup.dismiss()
                    panels.openClipboard(ime)
                }
            }
        }
    }
}

private class WeTypeSourceLine(parent: ViewGroup, private val icons: ClipboardSourceIcons) {
    val view = LinearLayout(parent.context).apply { orientation = LinearLayout.VERTICAL }
    private val thumbnail = ImageView(parent.context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val image = ImageView(parent.context)
    private val text = textView(view, "").apply { textSize = 11f; alpha = 0.75f; ellipsize = TextUtils.TruncateAt.END }
    private val caption = LinearLayout(parent.context).apply { gravity = Gravity.CENTER_VERTICAL }
    private var binding = 0

    init {
        view.addView(thumbnail, LinearLayout.LayoutParams(view.dp(86), view.dp(58)))
        caption.addView(image, LinearLayout.LayoutParams(view.dp(14), view.dp(14)).apply { marginEnd = view.dp(2) })
        caption.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        view.addView(caption, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    fun bind(source: MiuiClipboardSource?, color: Int, preview: Bitmap?, showSource: Boolean) {
        val current = ++binding
        text.text = source?.label ?: MiuiClipboardSource.UNKNOWN_LABEL
        text.setTextColor(color)
        thumbnail.setImageBitmap(preview)
        thumbnail.visibility = if (preview != null) View.VISIBLE else View.GONE
        caption.visibility = if (showSource) View.VISIBLE else View.GONE
        view.visibility = if (showSource || preview != null) View.VISIBLE else View.GONE
        image.setImageDrawable(null)
        image.visibility = View.GONE
        if (showSource && source != null) icons.get(image.context, source.packageName) { bitmap ->
            if (current == binding && bitmap != null) {
                image.setImageBitmap(bitmap)
                image.visibility = View.VISIBLE
            }
        }
    }
}

private fun textView(parent: ViewGroup, label: String) = TextView(parent.context).apply {
    text = label
    textSize = 13f
    maxLines = 1
}

private fun Class<*>.method(name: String, vararg parameters: Class<*>) = getDeclaredMethod(name, *parameters).apply { isAccessible = true }
private fun Class<*>.field(name: String) = getDeclaredField(name).apply { isAccessible = true }
private fun View.dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

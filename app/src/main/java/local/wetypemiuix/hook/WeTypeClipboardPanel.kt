package local.wetypemiuix.hook

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.format.Formatter
import android.util.Log
import android.util.LruCache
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
import local.wetypemiuix.MiuiClipboardSource
import local.wetypemiuix.Settings

private const val HLD = "com.tencent.wetype.plugin.hld"
private val link = Regex("(?:https?://|www\\.)\\S+", RegexOption.IGNORE_CASE)

internal fun XposedInterface.installWeTypeClipboardPanel(
    loader: ClassLoader,
    version: WeTypeVersion,
    currentService: () -> InputMethodService?,
    preferences: SharedPreferences,
    panels: NativePanels,
    search: MiuiClipboardInlineSearch,
    origins: WeTypeClipboardSource,
    files: () -> WeTypeClipboardFiles?,
): Boolean {
    val hooks = mutableListOf<XposedInterface.HookHandle>()
    try {
        val binding = WeTypeHistoryBinding(loader, version)
        val byPage = WeakHashMap<Any, WeakReference<WeTypeHistoryPanel>>()
        val byScroll = WeakHashMap<View, WeakReference<WeTypeHistoryPanel>>()
        val synthetic = java.util.Collections.synchronizedMap(WeakHashMap<Any, WeTypeClipboardAttachment>())
        val footerByHolder = WeakHashMap<Any, WeTypeSourceLine>()
        val icons = ClipboardSourceIcons()
        val worker = Executors.newSingleThreadExecutor()
        val main = Handler(Looper.getMainLooper())
        val previews = WeTypeAttachmentThumbnails(main)
        fun intercept(method: java.lang.reflect.Method, callback: XposedInterface.Hooker) {
            hooks += hook(method).intercept(callback)
        }

        intercept(binding.create) { chain ->
            val result = chain.proceed()
            val ime = currentService() ?: return@intercept result
            val page = chain.thisObject!!
            if (byPage[page]?.get() != null) return@intercept result
            val scroll = binding.scroll.invoke(page) as? View ?: return@intercept result
            val parent = scroll.parent as? ViewGroup ?: return@intercept result
            val params = scroll.layoutParams
            val index = parent.indexOfChild(scroll)
            val panel = WeTypeHistoryPanel(page, scroll, ime, preferences, binding, panels, search, origins, files, worker, main, icons, previews, synthetic)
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
        intercept(binding.updateActions) { chain ->
            val result = chain.proceed()
            byPage[binding.actionsPage.get(chain.thisObject)]?.get()?.hideOriginalClear()
            result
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
            chain.proceed(arrayOf(visible.map(ClipboardEntry::record)))
        }
        intercept(binding.loadRows) { chain ->
            val result = chain.proceed()
            byPage[binding.loadedPage.get(chain.thisObject)]?.get()?.showAttachmentRows()
            result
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
            val panel = byScroll[chain.thisObject]?.get() ?: return@intercept chain.proceed()
            if (panel.nativeRows().getOrNull(chain.getArg(0) as Int) !== record) return@intercept false
            val result = chain.proceed()
            // The host also returns true after a failed removal.
            val removed = result == true && clipboardIdentityIndex(panel.nativeRows(), record) < 0
            if (removed) panel.removeOriginal(record)
            removed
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
            if (!showSource && attachment == null && footerByHolder[holder] == null) return@intercept result
            val footer = footerByHolder[holder] ?: run {
                val card = binding.card.get(holder) as? RelativeLayout ?: return@intercept result
                val title = binding.titleRow.get(holder) as View
                if (title.parent !== card) return@intercept result
                val row = WeTypeSourceLine(card, icons, previews)
                card.addView(row.view, RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    addRule(RelativeLayout.BELOW, title.id)
                    marginStart = card.dp(10)
                    marginEnd = card.dp(10)
                    bottomMargin = card.dp(3)
                })
                footerByHolder[holder] = row
                row
            }
            val keys = binding.keys.get(holder) as View
            val title = binding.titleRow.get(holder) as View
            val params = footer.view.layoutParams as RelativeLayout.LayoutParams
            val anchor = if (keys.visibility == View.VISIBLE) keys.id else title.id
            if (params.getRule(RelativeLayout.BELOW) != anchor) {
                params.addRule(RelativeLayout.BELOW, anchor)
                footer.view.layoutParams = params
            }
            footer.bind(if (showSource) attachment?.source ?: origins.get(record) else null,
                (binding.contentText.get(holder) as TextView).currentTextColor, attachment, showSource)
            result
        }
        intercept(binding.longClick) { chain ->
            val record = binding.holderRecord.get(chain.thisObject)
            if (record != null && synthetic.containsKey(record)) true else chain.proceed()
        }
        deoptimize(binding.loadRows)
        deoptimize(binding.rebuildAdapter)
        moduleLog(preferences, Log.INFO, "Installed WeType clipboard panel filters, sources and search")
        return true
    } catch (error: ReflectiveOperationException) {
        hooks.asReversed().forEach { it.unhook() }
        moduleLog(preferences, Log.WARN, "WeType clipboard panel interfaces were not found", error)
    } catch (error: HookFailedError) {
        hooks.asReversed().forEach { it.unhook() }
        moduleLog(preferences, Log.WARN, "WeType clipboard panel hooks could not be installed", error)
    }
    return false
}

private class WeTypeHistoryBinding(loader: ClassLoader, version: WeTypeVersion) {
    private val page = loader.loadClass("$HLD.keyboard.S15CustomPhraseAndClipboardKeyboard")
    private val list = loader.loadClass("$HLD.clipboard.ImeClipboardScrollView")
    private val model = loader.loadClass("$HLD.clipboard.C")
    private val adapter = loader.loadClass("$HLD.clipboard.v")
    private val holder = loader.loadClass("$HLD.clipboard.z")
    private val enabledType = loader.loadClass("$HLD.candidate.a0")
    private val enabledManager = enabledType.getField("a")
    private val enabled = enabledType.method(version.select("O", "Q"))
    private val int = Int::class.javaPrimitiveType!!
    private val bool = Boolean::class.javaPrimitiveType!!
    private val time = Long::class.javaPrimitiveType!!
    val create = page.method("c0")
    val selectTab = page.method("e1", int, bool, bool)
    val exit = page.method("f0")
    val showNativeEmpty = page.method("c1", bool)
    val scroll = page.method("getClipboardListContainerRv")
    val clearButton = page.method("getCustom2BtnContainerFl")
    private val actions = loader.loadClass("$HLD.keyboard.S15CustomPhraseAndClipboardKeyboard\$C")
    val updateActions = actions.method("invokeSuspend", Any::class.java)
    val actionsPage = actions.field("this\$0")
    val setList = list.method("setList", List::class.java)
    val nativeRows = list.field("n")
    val refresh = list.method("t")
    val rebuildAdapter = adapter.method("y")
    private val loadRowsClass = loader.loadClass("$HLD.keyboard.S15CustomPhraseAndClipboardKeyboard\$i\$a")
    val loadRows = loadRowsClass.method("invokeSuspend", Any::class.java)
    val loadedPage = loadRowsClass.field("this\$0")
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
    val titleRow = holder.field("f")
    val keys = holder.field("g")
    private val getContent = model.method("a")
    private val getTime = model.method("c")
    private val getId = model.method("f")
    private val constructor = model.getConstructor()
    private val setContent = model.method("s", String::class.java)
    private val setTime = model.method("u", time)

    fun isClipboardEnabled() = enabled.invoke(enabledManager.get(null)) == true
    fun content(record: Any) = getContent.invoke(record) as String
    fun timestamp(record: Any) = getTime.invoke(record) as Long
    fun identity(record: Any) = (getId.invoke(record) as Long).toString()
    fun newAttachment(attachment: WeTypeClipboardAttachment): Any = constructor.newInstance().also {
        setContent.invoke(it, attachment.title)
        setTime.invoke(it, attachment.timestamp)
    }
}

private class WeTypeHistoryPanel(
    page: Any,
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
    private val previews: WeTypeAttachmentThumbnails,
    private val synthetic: MutableMap<Any, WeTypeClipboardAttachment>,
) {
    private val nativeClear = binding.clearButton.invoke(page) as View
    private val page = WeakReference(page)
    val container = LinearLayout(scroll.context).apply { orientation = LinearLayout.VERTICAL }
    private val toolbar = LinearLayout(scroll.context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(dp(6), 0, dp(6), 0)
    }
    private val empty = textView(container, "剪贴板暂无内容").apply {
        gravity = Gravity.CENTER
        visibility = View.GONE
    }
    private val clear = ClipboardActionButton(toolbar.context, empty.currentTextColor, ClipboardGlyph.Clear, "清空微信剪贴板")
    private var category: MiuiClipboardCategory? = null
    private var original: List<Any> = emptyList()
    private var texts: List<ClipboardEntry> = emptyList()
    private var attachments: List<ClipboardEntry> = emptyList()
    private val marks = ClipboardMarks(ime.getSharedPreferences("wetypemiuix_wetype_marks", Context.MODE_PRIVATE))
    private var updateSearch: (() -> Unit)? = null
    private var loading = false
    private var active = false
    private var generation = 0
    private var displayedMask = -1
    private var searchVisible = false

    init {
        container.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, toolbar.dp(36)))
        container.addView(empty, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, toolbar.dp(44)))
        container.visibility = View.GONE
        clear.setOnClickListener {
            if (active && canClear() && texts.isNotEmpty()) nativeClear.performClick()
        }
        updateToolbar()
    }

    // WeType reveals this same action when the user expands its settings button.
    fun hideOriginalClear() {
        if (active) nativeClear.visibility = View.GONE
    }

    private fun canClear() = category == null && !marks.filtered

    private fun updateClear() {
        val visibility = if (canClear()) View.VISIBLE else View.GONE
        if (clear.visibility != visibility) toolbar.animateClipboardChange()
        clear.visibility = visibility
        clear.isEnabled = texts.isNotEmpty()
        clear.alpha = if (clear.isEnabled) 1f else 0.38f
    }

    private fun updateToolbar() {
        val mask = preferences.getInt(Settings.KEY_WETYPE_CLIPBOARD_FILTERS,
            preferences.getInt(Settings.KEY_MIUI_CLIPBOARD_FILTERS, MiuiClipboardCategory.ALL))
        val showSearch = !preferences.getBoolean(Settings.KEY_WETYPE_CLIPBOARD_HIDE_SEARCH, false)
        if (mask == displayedMask && searchVisible == showSearch) {
            updateClear()
            return
        }
        displayedMask = mask
        searchVisible = showSearch
        val choices = MiuiClipboardCategory.tabs(mask)
        if (category !in choices) category = null
        toolbar.removeAllViews()
        val color = empty.currentTextColor
        val tabs = ClipboardCategoryTabs(toolbar.context, choices, category, color, null) { filter ->
            category = filter
            refresh()
        }
        toolbar.addView(tabs, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        val actions = ClipboardActionRow(toolbar.context, color)
        if (showSearch) {
            val searchButton = ClipboardSearchButton(toolbar.context, color)
            searchButton.setOnClickListener { openSearch() }
            actions.addAction(searchButton)
        }
        actions.addAction(clipboardManageButton(ime, color, false, marks, ::all, ::projected, ::delete, ::refresh))
        (clear.parent as? ViewGroup)?.removeView(clear)
        actions.addAction(clear)
        toolbar.addView(actions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            marginStart = toolbar.dp(6)
        })
        updateClear()
    }

    fun setOriginal(value: List<Any>) {
        original = value
        texts = value.map { record ->
            val content = binding.content(record)
            ClipboardEntry(record, if (link.containsMatchIn(content)) MiuiClipboardCategory.Link else MiuiClipboardCategory.Text,
                content, binding.timestamp(record), origins.get(record), binding.identity(record))
        }
        updateClear()
        updateSearch?.invoke()
    }

    fun nativeRows() = binding.nativeRows.get(scroll) as List<*>

    fun removeOriginal(record: Any) {
        texts.firstOrNull { it.record === record }?.let { marks.deleted(listOf(it)) }
        original = original.filterNot { it === record }
        texts = texts.filterNot { it.record === record }
        updateClear()
        updateSearch?.invoke()
    }

    private fun delete(row: ClipboardEntry): Boolean {
        if (!active || row.attachment != null || texts.none { it.record === row.record && it.key == row.key }) return false
        return removeClipboardEntry(row, ::nativeRows) { index -> binding.delete.invoke(scroll, index, row.record) == true }
    }

    fun showEmpty(isEmpty: Boolean) {
        empty.text = when {
            loading -> "正在读取剪贴板"
            marks.filtered -> "没有匹配的条目"
            else -> category?.let { "暂无${it.label}" } ?: "剪贴板暂无内容"
        }
        empty.visibility = if (isEmpty) View.VISIBLE else View.GONE
    }

    fun select(show: Boolean) {
        active = show
        container.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        hideOriginalClear()
        val revision = ++generation
        original = emptyList()
        texts = emptyList()
        attachments = emptyList()
        loading = false
        scroll.visibility = View.GONE
        updateToolbar()
        showEmpty(true)
        if (preferences.getBoolean(Settings.KEY_WETYPE_CLIPBOARD_HIDE_SYSTEM_ATTACHMENTS, false)) return
        val bridge = files() ?: return
        loading = true
        showEmpty(true)
        worker.execute {
            val entries = bridge.load(ime)
            main.post {
                // Switching to the typing keyboard hides this page while its search popup remains active.
                if ((!active && updateSearch == null) || generation != revision) return@post
                loading = false
                attachments = entries.map { entry ->
                    val record = binding.newAttachment(entry)
                    synthetic[record] = entry
                    ClipboardEntry(record, entry.category, entry.title, entry.timestamp, entry.source,
                        "miui:" + entry.names.joinToString("\u0000") + entry.preview.uri, attachment = entry)
                }
                if (active && attachments.isNotEmpty()) refresh()
                else {
                    updateSearch?.invoke()
                    if (active) showEmpty(projected().isEmpty())
                }
            }
        }
    }

    private fun all() = (texts + attachments).sortedByDescending(ClipboardEntry::timestamp)

    fun projected() = marks.project(all().filter { category == null || category == it.category })

    private fun refresh() {
        binding.setList.invoke(scroll, original)
        binding.refresh.invoke(scroll)
        showAttachmentRows()
        if (attachments.isEmpty() && original.isNotEmpty()) scroll.visibility = View.VISIBLE
    }

    fun showAttachmentRows() {
        if (!active || attachments.isEmpty()) return
        page.get()?.let { binding.showNativeEmpty.invoke(it, false) }
        val hasRows = projected().isNotEmpty()
        scroll.visibility = if (hasRows) View.VISIBLE else View.GONE
        showEmpty(!hasRows)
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
        val target = ime.currentInputConnection ?: return
        val revision = generation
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
        val popup = PopupWindow(content, ViewGroup.LayoutParams.MATCH_PARENT, content.dp(200), false).apply {
            animateClipboardPopup()
        }
        val rows = ClipboardResults().apply { replace(marks.project(all())) }
        val adapter = object : BaseAdapter() {
            override fun getCount() = rows.visible.size
            override fun getItem(position: Int) = rows.visible[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val item = getItem(position)
                val line = LinearLayout(parent.context).apply {
                    tag = item
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(8), dp(5), dp(8), dp(5))
                }
                val title = textView(line, item.title).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
                line.addView(title)
                val source = WeTypeSourceLine(line, icons, previews)
                line.addView(source.view)
                source.bind(item.source, title.currentTextColor, item.attachment, showSource)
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
            rows.search(value?.toString().orEmpty())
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
        list.setOnItemClickListener { _, view, position, _ ->
            val selected = rows.visible.getOrNull(position) ?: return@setOnItemClickListener
            if (view.tag !== selected || revision != generation || ime.currentInputConnection !== target) return@setOnItemClickListener
            popup.dismiss()
            if (ime.currentInputConnection !== target) return@setOnItemClickListener
            if (selected.attachment != null) pasteAttachment(selected.attachment)
            else binding.copy.invoke(scroll, selected.record, position)
        }
        fun update() {
            if (generation != revision) return
            rows.replace(marks.project(all()))
            noResults.text = if (loading) "正在读取剪贴板" else "没有匹配的条目"
            adapter.notifyDataSetChanged()
        }
        val listener = ::update
        updateSearch = listener
        update()
        fun stopUpdating() {
            if (updateSearch === listener) updateSearch = null
        }
        popup.setOnDismissListener {
            stopUpdating()
            controller.finish(popup, dismissing = true)
        }
        if (!panels.openTypingKeyboard(ime)) return stopUpdating()
        anchor.post {
            if (!anchor.isAttachedToWindow || !ime.isInputViewShown || ime.currentInputConnection !== target ||
                generation != revision || updateSearch !== listener
            ) return@post stopUpdating()
            popup.showAtLocation(anchor, Gravity.BOTTOM, 0, 0)
            content.post {
                if ((ime.currentInputConnection !== target || !controller.start(popup, ime, input) {}) && popup.isShowing) {
                    popup.dismiss()
                    if (ime.currentInputConnection === target) panels.openClipboard(ime)
                }
            }
        }
    }
}

private class WeTypeSourceLine(
    parent: ViewGroup,
    private val icons: ClipboardSourceIcons,
    private val previews: WeTypeAttachmentThumbnails,
) {
    val view = LinearLayout(parent.context).apply { orientation = LinearLayout.VERTICAL }
    private val thumbnail = ImageView(parent.context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val details = textView(view, "").apply { textSize = 12f; ellipsize = TextUtils.TruncateAt.END }
    private val image = ImageView(parent.context)
    private val text = textView(view, "").apply { textSize = 11f; alpha = 0.75f; ellipsize = TextUtils.TruncateAt.END }
    private val caption = LinearLayout(parent.context).apply { gravity = Gravity.CENTER_VERTICAL }
    private var binding = 0

    init {
        view.addView(thumbnail, LinearLayout.LayoutParams(view.dp(116), view.dp(68)))
        view.addView(details, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        caption.addView(image, LinearLayout.LayoutParams(view.dp(14), view.dp(14)).apply { marginEnd = view.dp(2) })
        caption.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        view.addView(caption, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    fun bind(source: MiuiClipboardSource?, color: Int, attachment: WeTypeClipboardAttachment?, showSource: Boolean) {
        val current = ++binding
        text.setTextColor(color)
        thumbnail.setImageDrawable(null)
        thumbnail.visibility = View.GONE
        details.visibility = if (attachment != null) View.VISIBLE else View.GONE
        details.setTextColor(color)
        val sourceLabel = attachment?.deviceName ?: source?.label
        text.text = sourceLabel ?: MiuiClipboardSource.UNKNOWN_LABEL
        if (attachment != null) {
            details.text = attachment.details(view.context)
            val preview = attachment.preview
            if (preview.canLoadThumbnail) previews.get(view.context, preview) { bitmap ->
                if (current == binding && bitmap != null) {
                    thumbnail.setImageBitmap(bitmap)
                    thumbnail.visibility = View.VISIBLE
                }
            }
        }
        caption.visibility = if (showSource) View.VISIBLE else View.GONE
        view.visibility = if (showSource || attachment != null) View.VISIBLE else View.GONE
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

private fun WeTypeClipboardAttachment.details(context: Context): String {
    if (names.size > 1) return "${names.size} 个附件"
    val type = when {
        category == MiuiClipboardCategory.Image -> "图片"
        preview.mime.startsWith("video/") -> "视频"
        preview.mime.startsWith("audio/") -> "音频"
        else -> names.first().substringAfterLast('.', "").takeIf { it.length in 1..8 && it.all(Char::isLetterOrDigit) }
            ?.uppercase() ?: "文件"
    }
    return if (preview.size > 0) "$type · ${Formatter.formatShortFileSize(context, preview.size)}" else type
}

private class WeTypeAttachmentThumbnails(private val main: Handler) {
    private val worker = Executors.newSingleThreadExecutor()
    private val cache = object : LruCache<WeTypeAttachmentPreview, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: WeTypeAttachmentPreview, value: Bitmap) = value.allocationByteCount
    }
    private val loading = mutableMapOf<WeTypeAttachmentPreview, MutableList<(Bitmap?) -> Unit>>()

    fun get(context: Context, preview: WeTypeAttachmentPreview, apply: (Bitmap?) -> Unit) {
        cache.get(preview)?.let {
            apply(it)
            return
        }
        loading[preview]?.let {
            it.add(apply)
            return
        }
        loading[preview] = mutableListOf(apply)
        val app = context.applicationContext
        worker.execute {
            val bitmap = loadAttachmentThumbnail(app, preview)
            main.post {
                if (bitmap != null) cache.put(preview, bitmap)
                loading.remove(preview)?.forEach { it(bitmap) }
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

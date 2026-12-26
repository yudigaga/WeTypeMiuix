package local.wetypemiuix.hook

import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Resources
import android.inputmethodservice.InputMethodService
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.PopupWindow
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.error.HookFailedError
import java.lang.ref.WeakReference
import java.lang.reflect.Executable
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import local.wetypemiuix.MiuiClipboardCategory
import local.wetypemiuix.MiuiClipboardSearchQuery
import local.wetypemiuix.MiuiClipboardSource
import local.wetypemiuix.Settings
import local.wetypemiuix.miuiClipboardFiles

private const val CLIPBOARD_PACKAGE = "com.miui.inputmethod"
private val installedPopupClasses = ConcurrentHashMap.newKeySet<Class<*>>()

internal fun XposedInterface.installMiuiClipboardFilters(
    loader: ClassLoader,
    preferences: SharedPreferences,
    search: MiuiClipboardInlineSearch,
    monetAssets: HostMonetAssets,
) {
    val popupClass = try {
        Class.forName("$CLIPBOARD_PACKAGE.InputMethodClipboardPhrasePopupView", false, loader)
    } catch (_: ClassNotFoundException) {
        return
    }
    if (!installedPopupClasses.add(popupClass)) return

    val hooks = mutableListOf<XposedInterface.HookHandle>()
    try {
        val binding = ClipboardPanelBinding(popupClass)
        val phraseSources = MiuiPhraseSources.install(loader)
        val popups = Collections.synchronizedMap(WeakHashMap<Any, WeakReference<FilteredClipboardPanel>>())
        val adapters = Collections.synchronizedMap(WeakHashMap<Any, WeakReference<FilteredClipboardPanel>>())
        val phraseAdapters = Collections.synchronizedMap(WeakHashMap<Any, WeakReference<FilteredClipboardPanel>>())

        fun intercept(method: Executable, callback: XposedInterface.Hooker) {
            hooks += hook(method).intercept(callback)
        }

        intercept(binding.init) { chain ->
            val result = chain.proceed()
            val popup = chain.thisObject as PopupWindow
            val tabs = MiuiClipboardCategory.tabs(preferences.getInt(Settings.KEY_MIUI_CLIPBOARD_FILTERS, MiuiClipboardCategory.ALL))
            if (popup.isShowing) {
                val clipboard = binding.clipboardTitle.get(popup) as TextView
                val phrase = binding.phraseTitle.get(popup) as TextView
                val bar = clipboard.parent as? LinearLayout
                val adapter = binding.adapter.get(popup)
                if (bar != null && bar.orientation == LinearLayout.HORIZONTAL && phrase.parent === bar && adapter != null) {
                    val ime = binding.service.get(popup) as InputMethodService
                    val palette = if (preferences.usesKeyboardMonet(monetAssets) && !preferences.getBoolean(Settings.KEY_MIUI_CLIPBOARD_STOCK_COLORS, false)) {
                        monetAssets.refreshPalette()
                        miuiClipboardMonetPalette(bar.context.isNightUi()) { role -> monetAssets.color(role) }
                    } else null
                    val panel = FilteredClipboardPanel(
                        popup, adapter, ime.applicationContext, binding, tabs, palette, phraseSources,
                        showSource = !preferences.getBoolean(Settings.KEY_MIUI_CLIPBOARD_HIDE_SOURCE, false),
                        showSearch = !preferences.getBoolean(Settings.KEY_MIUI_CLIPBOARD_HIDE_SEARCH, false),
                    )
                    popups[popup] = WeakReference(panel)
                    adapters[adapter] = WeakReference(panel)
                    binding.phrase.adapter.get(popup)?.let { phraseAdapters[it] = WeakReference(panel) }
                    panel.installHeader(bar, clipboard, phrase, ime, search)
                }
            }
            result
        }
        intercept(binding.dismiss) { chain ->
            search.finish(chain.thisObject as PopupWindow, dismissing = true)
            chain.proceed()
        }

        intercept(binding.itemCount) { chain ->
            val panel = adapters[chain.thisObject]?.get()
            if (panel?.isProjected == true) panel.rows.size else chain.proceed()
        }
        intercept(binding.itemViewType) { chain ->
            val panel = adapters[chain.thisObject]?.get() ?: return@intercept chain.proceed()
            if (!panel.isProjected) return@intercept chain.proceed()
            val position = chain.getArg(0) as Int
            (panel.clickedItem ?: panel.rows.getOrNull(position))?.let(binding::viewType) ?: 0
        }
        intercept(binding.bindRow) { chain ->
            val panel = adapters[chain.thisObject]?.get() ?: return@intercept chain.proceed()
            val position = chain.getArg(1) as Int
            val adapter = chain.thisObject!!
            val item = if (panel.isProjected) panel.rows.getOrNull(position) else binding.source(adapter).getOrNull(position)
            val holder = chain.getArg(0)!!
            val index = if (panel.isProjected) clipboardIdentityIndex(binding.source(adapter), item) else position
            panel.recordBinding(holder, null)
            if (item == null || index < 0) return@intercept null
            val result = if (index == position) chain.proceed() else chain.proceed(arrayOf(holder, index))
            panel.recordBinding(holder, item)
            if (panel.showSource) binding.placeSourceBelowContent(holder, item, panel.sourceContext) else binding.hideSource(holder)
            panel.palette?.let { binding.applyRowPalette(holder, it) }
            if (phraseSources != null) {
                binding.bindSavePhraseAction(holder, item) { text ->
                    phraseSources.openFromClipboard(panel.sourceContext, text, binding.origin(item), panel::replacePhrases)
                }
            }
            result
        }

        intercept(binding.phrase.itemCount) { chain ->
            val panel = phraseAdapters[chain.thisObject]?.get()
            if (panel?.isPhraseProjected == true) panel.phraseRows.size else chain.proceed()
        }
        intercept(binding.phrase.bindRow) { chain ->
            val adapter = chain.thisObject ?: return@intercept chain.proceed()
            val panel = phraseAdapters[adapter]?.get() ?: return@intercept chain.proceed()
            val position = chain.getArg(1) as Int
            val holder = chain.getArg(0)!!
            val fullList = binding.phrase.source(adapter)
            val item = if (panel.isPhraseProjected) panel.phraseRows.getOrNull(position) else fullList.getOrNull(position)
            val index = if (panel.isPhraseProjected) clipboardIdentityIndex(fullList, item) else position
            binding.phrase.recordBinding(panel.phraseBoundItems, holder, null)
            if (item == null || index < 0) return@intercept null
            val result = if (index == position) chain.proceed() else chain.proceed(arrayOf(holder, index))
            binding.phrase.recordBinding(panel.phraseBoundItems, holder, item)
            val origin = if (panel.showSource) panel.phraseOrigin(item) else null
            binding.phrase.bindSource(holder, panel.sourceContext, origin, panel.showSource, panel.palette)
            result
        }

        intercept(binding.onItemClick) { chain ->
            val popup = chain.thisObject ?: return@intercept chain.proceed()
            val panel = popups[popup]?.get() ?: return@intercept chain.proceed()
            val view = chain.getArg(0) as View
            if (panel.showingPhrases) {
                if (!panel.isPhraseProjected || !view.isPhraseRowAction()) return@intercept chain.proceed()
                val position = chain.getArg(1) as Int
                val item = panel.phraseBoundItems[view] ?: return@intercept null
                if (panel.phraseRows.getOrNull(position) !== item) return@intercept null
                val index = clipboardIdentityIndex(binding.phrases.get(popup) as? List<*>, item)
                val adapter = binding.phrase.adapter.get(popup) ?: return@intercept null
                if (index < 0 || clipboardIdentityIndex(binding.phrase.source(adapter), item) < 0) return@intercept null
                return@intercept chain.proceed(arrayOf(view, index))
            }
            if (!panel.isProjected && !panel.isBatchDelete(view)) return@intercept chain.proceed()
            if (!view.isClipboardRowAction()) return@intercept chain.proceed()
            val visiblePosition = chain.getArg(1) as Int
            val item = panel.boundItems[view] ?: return@intercept null
            // Ignore stale holders when an incoming clip or a tab change has moved the row.
            if (!panel.isBatchDelete(view) && panel.rows.getOrNull(visiblePosition) !== item) return@intercept null
            val sourceIndex = clipboardIdentityIndex(binding.currentList.get(popup) as? List<*>, item)
            val adapter = binding.adapter.get(popup) ?: return@intercept null
            if (sourceIndex < 0 || clipboardIdentityIndex(binding.source(adapter), item) < 0) return@intercept null
            panel.clickedItem = item
            try {
                chain.proceed(arrayOf(view, sourceIndex))
            } finally {
                panel.clickedItem = null
            }
        }
        intercept(binding.removeItem) { chain ->
            val adapter = chain.thisObject ?: return@intercept chain.proceed()
            val panel = adapters[adapter]?.get() ?: return@intercept chain.proceed()
            val item = panel.clickedItem ?: binding.source(adapter).toTypedArray().getOrNull(chain.getArg(0) as Int)
                ?: return@intercept chain.proceed()
            val position = clipboardIdentityIndex(binding.source(adapter), item)
            if (position < 0) return@intercept null
            val result = chain.proceed(arrayOf(position))
            if (clipboardIdentityIndex(binding.source(adapter), item) < 0) panel.forget(item)
            result
        }

        // Xiaomi writes the adapter's full list back on deletion and mutates it on incoming clips.
        // Only positions and RecyclerView notifications are projected.
        intercept(binding.notifyChanged) { chain ->
            adapters[chain.thisObject]?.get()?.refresh()
            phraseAdapters[chain.thisObject]?.get()?.refreshPhrases()
            chain.proceed()
        }
        for (method in binding.incrementalNotifications) {
            intercept(method) { chain ->
                val adapter = chain.thisObject
                if (adapters[adapter]?.get()?.isProjected != true && phraseAdapters[adapter]?.get()?.isPhraseProjected != true) {
                    return@intercept chain.proceed()
                }
                binding.notifyChanged.invoke(adapter)
                null
            }
        }
        intercept(binding.updateEmptyView) { chain ->
            val popup = chain.thisObject ?: return@intercept chain.proceed()
            val panel = popups[popup]?.get() ?: return@intercept chain.proceed()
            val phrases = binding.phrases.get(popup)
            if (chain.getArg(0) === phrases) {
                val result = chain.proceed()
                if (panel.showingPhrases) panel.refreshPhrases()
                return@intercept result
            }
            // A clipboard data update can arrive while the RecyclerView is showing the phrase adapter.
            val result = if (phrases != null && panel.showingPhrases) {
                chain.proceed(arrayOf(phrases))
            } else {
                chain.proceed()
            }
            panel.ready = true
            if (panel.showingPhrases) panel.refreshPhrases() else panel.refresh()
            result
        }
        intercept(binding.titleClick) { chain ->
            val popup = chain.thisObject ?: return@intercept chain.proceed()
            val panel = popups[popup]?.get() ?: return@intercept chain.proceed()
            // Xiaomi updates the empty view before it marks the clipboard title selected.
            panel.switchingToClipboard = chain.getArg(0) === binding.clipboardTitle.get(popup)
            val result = try {
                chain.proceed()
            } finally {
                panel.switchingToClipboard = false
            }
            panel.updateHeader()
            result
        }
        moduleLog(preferences, Log.INFO, "Installed MIUI clipboard and phrase categories, sources and search")
    } catch (error: ReflectiveOperationException) {
        hooks.asReversed().forEach { it.unhook() }
        installedPopupClasses.remove(popupClass)
        moduleLog(preferences, Log.WARN, "MIUI clipboard filter interfaces were not found", error)
    } catch (error: HookFailedError) {
        hooks.asReversed().forEach { it.unhook() }
        installedPopupClasses.remove(popupClass)
        moduleLog(preferences, Log.WARN, "MIUI clipboard filter hooks could not be installed", error)
    } catch (error: LinkageError) {
        hooks.asReversed().forEach { it.unhook() }
        installedPopupClasses.remove(popupClass)
        moduleLog(preferences, Log.WARN, "MIUI clipboard filter interfaces could not be linked", error)
    }
}

private class ClipboardPanelBinding(popup: Class<*>) {
    val clipboardTitle = popup.field("mClipboardText")
    val phraseTitle = popup.field("mPhraseText")
    val phrases = popup.field("mPhraseList")
    val phrase = PhrasePanelBinding(popup)
    val service = popup.field("mInputMethodService")
    val clear = popup.field("clearAndAddButton")
    val currentList = popup.field("mCurrentImeClipboardList")
    val adapter = popup.field("mInputMethodClipboardAdapter")
    val recycler = popup.field("mRecyclerView")
    val emptyView = popup.field("mNoItemsView")
    val init = popup.method("initPopupWindow", *Array(5) { Int::class.javaPrimitiveType!! })
    val dismiss = popup.method("dismiss")
    val onItemClick = popup.method("onItemClick", View::class.java, Int::class.javaPrimitiveType!!)
    val titleClick = popup.method("onClick", View::class.java)
    val updateEmptyView = popup.method("maybeChangeEmptyViewAndClearButtonState", List::class.java)

    private val adapterClass = adapter.type
    private val holder = Class.forName("${adapterClass.name}\$ViewHolder", false, adapterClass.classLoader)
    private val typeLayout = holder.field("typeLayout")
    private val itemLayout = holder.field("itemLayout")
    val deleteButton = holder.field("deleteButton")
    val rowActions = listOf(itemLayout, typeLayout, deleteButton)
    private val topText = holder.field("textItemTop")
    private val bottomText = holder.field("textItemBottom")
    private val sourceStrip = holder.field("acrossDevicesTipLayout")
    private val sourceText = holder.field("acrossDevicesTipText")
    private val sourceIcon = holder.field("acrossDevicesIconType")
    private val sourceIcons = ClipboardSourceIcons()
    val itemCount = adapterClass.method("getItemCount")
    val itemViewType = adapterClass.method("getItemViewType", Int::class.javaPrimitiveType!!)
    val bindRow = adapterClass.method("onBindViewHolder", holder, Int::class.javaPrimitiveType!!)
    val removeItem = adapterClass.method("removeClipboardListItem", Int::class.javaPrimitiveType!!)
    val closeRows = adapterClass.method("closeAll")
    val notifyChanged = adapterClass.getMethod("notifyDataSetChanged")
    val incrementalNotifications = listOf(
        adapterClass.getMethod("notifyItemRemoved", Int::class.javaPrimitiveType!!),
        adapterClass.getMethod("notifyItemRangeRemoved", Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
        adapterClass.getMethod("notifyItemRangeInserted", Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!),
    )
    private val getList = adapterClass.method("getAdapterList")
    private val model = Class.forName("$CLIPBOARD_PACKAGE.ClipboardContentModel", false, popup.classLoader)
    private val getType = model.method("getType")
    private val getContent = model.method("getContent")
    private val time = model.method("getTime")
    private val device = model.method("getDeviceId")
    private val isAcrossDevices = model.method("isAcrossDevices")
    private val firstText = Class.forName("$CLIPBOARD_PACKAGE.MiuiClipboardManager", false, popup.classLoader)
        .method("getFirstTextInClipData", model)

    fun source(instance: Any): List<*> = getList.invoke(instance) as List<*>
    fun viewType(item: Any): Int = getType.invoke(item) as Int
    fun content(item: Any): String? = getContent.invoke(item) as? String

    fun origin(item: Any): MiuiClipboardSource? = if (isAcrossDevices.invoke(item) == true) null else clipboardAppSource(item)

    fun timestamp(item: Any) = time.invoke(item) as Long

    fun entry(item: Any, content: String?): ClipboardEntry {
        val category = MiuiClipboardCategory.fromViewType(viewType(item))
        val textual = category == MiuiClipboardCategory.Text || category == MiuiClipboardCategory.Link
        val files = if (textual) emptyList() else miuiClipboardFiles(content)
        val title = when {
            textual -> (firstText.invoke(null, item) as? String).orEmpty()
            files.size > 1 -> "${files.first().name} 等 ${files.size} 项"
            else -> files.firstOrNull()?.name ?: category.label
        }
        return ClipboardEntry(item, category, title, timestamp(item), origin(item),
            (device.invoke(item) as? String).orEmpty(), files, synced = isAcrossDevices.invoke(item) == true)
    }

    fun bindSavePhraseAction(holder: Any, item: Any, onSave: (String) -> Unit) {
        val row = itemLayout.get(holder) as View
        val category = MiuiClipboardCategory.fromViewType(viewType(item))
        if (category != MiuiClipboardCategory.Text && category != MiuiClipboardCategory.Link) {
            row.setOnLongClickListener(null)
            row.isLongClickable = false
            return
        }
        row.setOnLongClickListener {
            val text = (firstText.invoke(null, item) as? String)?.takeIf(String::isNotBlank)
                ?: return@setOnLongClickListener false
            PopupMenu(row.context, row).apply {
                menu.add("另存为常用语")
                setOnMenuItemClickListener {
                    onSave(text)
                    true
                }
                show()
            }
            true
        }
    }

    fun hideSource(holder: Any) {
        (sourceIcon.get(holder) as ImageView).apply {
            tag = null
            setImageDrawable(null)
        }
        (sourceStrip.get(holder) as View).visibility = View.GONE
    }

    fun applyRowPalette(holder: Any, palette: MiuiClipboardMonetPalette) {
        // MIUI replaces the background while a row is swiped. Tint the View so the color follows both drawables.
        (itemLayout.get(holder) as View).backgroundTintList = palette.cardTint
        (topText.get(holder) as TextView).setTextColor(palette.text)
        (bottomText.get(holder) as TextView).setTextColor(palette.text)
        (sourceText.get(holder) as TextView).setTextColor(palette.secondaryText)
    }

    fun placeSourceBelowContent(holder: Any, item: Any, sourceContext: Context) {
        val top = topText.get(holder) as View
        val bottom = bottomText.get(holder) as View
        val strip = sourceStrip.get(holder) as View
        val body = strip.parent as? RelativeLayout ?: return
        if (top.parent !== body || bottom.parent !== body) return
        val topParams = top.layoutParams as? RelativeLayout.LayoutParams ?: return
        val sourceParams = strip.layoutParams as? RelativeLayout.LayoutParams ?: return
        if (topParams.getRule(RelativeLayout.BELOW) == strip.id) {
            topParams.removeRule(RelativeLayout.BELOW)
            topParams.addRule(RelativeLayout.ALIGN_PARENT_TOP)
            top.layoutParams = topParams
        }
        if (sourceParams.getRule(RelativeLayout.BELOW) != bottom.id) {
            sourceParams.removeRule(RelativeLayout.ALIGN_PARENT_TOP)
            sourceParams.addRule(RelativeLayout.BELOW, bottom.id)
            sourceParams.topMargin = body.dp(2)
            strip.layoutParams = sourceParams
            body.layoutParams = body.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
        }
        val source = origin(item)
        val icon = sourceIcon.get(holder) as ImageView
        icon.tag = if (source == null) null else item
        icon.setImageDrawable(null)
        icon.imageTintList = null
        icon.clearColorFilter()
        icon.visibility = View.GONE
        val iconSize = body.dp(14)
        if (icon.layoutParams.width != iconSize || icon.layoutParams.height != iconSize) {
            icon.layoutParams = icon.layoutParams.apply {
                width = iconSize
                height = iconSize
            }
        }
        icon.scaleType = ImageView.ScaleType.FIT_CENTER
        val typeAction = typeLayout.get(holder) as View
        val label = sourceText.get(holder) as TextView
        label.apply {
            text = source?.label ?: MiuiClipboardSource.UNKNOWN_LABEL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        fun setLabelInset(start: Int) = with(label) {
            val actionWidth = if (typeAction.visibility == View.VISIBLE) typeAction.layoutParams.width else 0
            val params = layoutParams as ViewGroup.MarginLayoutParams
            if (params.width != ViewGroup.LayoutParams.MATCH_PARENT ||
                params.marginStart != start || params.marginEnd != actionWidth
            ) {
                params.width = ViewGroup.LayoutParams.MATCH_PARENT
                params.marginStart = start
                params.marginEnd = actionWidth
                layoutParams = params
            }
        }
        setLabelInset(0)
        if (source != null) {
            sourceIcons.get(sourceContext, source.packageName) { bitmap ->
                if (bitmap != null && icon.tag === item) {
                    icon.setImageBitmap(bitmap)
                    icon.visibility = View.VISIBLE
                    setLabelInset(iconSize + body.dp(2))
                }
            }
        }
        strip.visibility = View.VISIBLE
    }
}

private class FilteredClipboardPanel(
    popup: PopupWindow,
    adapter: Any,
    val sourceContext: Context,
    private val binding: ClipboardPanelBinding,
    private val categories: List<MiuiClipboardCategory?>,
    val palette: MiuiClipboardMonetPalette?,
    private val phraseSources: MiuiPhraseSources?,
    val showSource: Boolean,
    private val showSearch: Boolean,
) {
    private val popupRef = WeakReference(popup)
    private val adapterRef = WeakReference(adapter)
    val boundItems = WeakHashMap<View, Any>()
    val phraseBoundItems = WeakHashMap<View, Any>()
    var rows: List<Any> = emptyList()
        private set
    var phraseRows: List<Any> = emptyList()
        private set
    var clickedItem: Any? = null
    var ready = false
    var switchingToClipboard = false
    val showingPhrases: Boolean
        get() = headerPage != null && !switchingToClipboard &&
            popupRef.get()?.let { !(binding.clipboardTitle.get(it) as TextView).isSelected } == true
    private var category: MiuiClipboardCategory? = null
    private var phraseCategory: MiuiClipboardCategory? = null
    private var query: MiuiClipboardSearchQuery? = null
    private var searching = false
    private val entries = IdentityHashMap<Any, Pair<String?, ClipboardEntry>>()
    private val marks = ClipboardMarks(sourceContext.getSharedPreferences("wetypemiuix_system_marks", Context.MODE_PRIVATE))
    private var deleteAction: View? = null
    private var overrideEmpty = false
    private var phraseOverrideEmpty = false
    private var headerPage: (() -> Unit)? = null
    val isProjected: Boolean get() = marks.projects || if (searching && !showingPhrases) query != null else category != null
    val isPhraseProjected: Boolean get() = if (searching && showingPhrases) query != null else phraseCategory != null

    private fun phraseAdapter() = popupRef.get()?.let { binding.phrase.adapter.get(it) }

    fun phraseOrigin(item: Any) = phraseSources?.origin(sourceContext, item)

    fun replacePhrases(list: ArrayList<*>) {
        val popup = popupRef.get()?.takeIf { it.isShowing } ?: return
        val adapter = binding.phrase.adapter.get(popup) ?: return
        binding.phrases.set(popup, list)
        binding.phrase.setList.invoke(adapter, list)
    }

    fun applyQuery(value: String) {
        query = value.takeIf(String::isNotBlank)?.let(::MiuiClipboardSearchQuery)?.takeUnless { it.isEmpty }
        val adapter = if (showingPhrases) phraseAdapter() else adapterRef.get()
        adapter?.let(binding.notifyChanged::invoke)
    }

    fun recordBinding(holder: Any, item: Any?) {
        for (field in binding.rowActions) {
            val action = field.get(holder) as? View ?: continue
            if (item == null) boundItems.remove(action) else boundItems[action] = item
            if (item != null && field == binding.deleteButton && deleteAction == null) {
                deleteAction = View(action.context).apply { id = action.id }
            }
        }
    }

    private fun entry(item: Any): ClipboardEntry {
        val content = binding.content(item)
        return entries[item]?.takeIf { (stored, row) ->
            stored === content && row.timestamp == binding.timestamp(item) && row.source == binding.origin(item)
        }?.second
            ?: binding.entry(item, content).also { entries[item] = content to it }
    }

    fun forget(item: Any) {
        entries.remove(item)?.second?.let { marks.deleted(listOf(it)) }
    }

    fun isBatchDelete(view: View): Boolean = view === deleteAction

    private fun delete(row: ClipboardEntry): Boolean {
        val popup = popupRef.get()?.takeIf { it.isShowing && !showingPhrases } ?: return false
        val adapter = adapterRef.get() ?: return false
        val button = deleteAction?.takeIf { it.clipboardRowAction() == "delete_button" } ?: return false
        val item = row.record
        if (clipboardIdentityIndex(binding.source(adapter), item) < 0 || entry(item).key != row.key) return false
        // The ROM click path resolves the action by its view ID and writes the full native list.
        return removeClipboardEntry(row, { (binding.currentList.get(popup) as? List<*>).orEmpty() }) { sourceIndex ->
            boundItems[button] = item
            try {
                binding.onItemClick.invoke(popup, button, sourceIndex)
            } finally {
                boundItems.remove(button)
            }
            clipboardIdentityIndex(binding.source(adapter), item) < 0
        }
    }

    fun refresh() {
        val adapter = adapterRef.get() ?: return
        val source = binding.source(adapter)
        val clipboardSearch = searching && !showingPhrases
        val search = query.takeIf { clipboardSearch }
        val base = projectClipboardRows(source, if (clipboardSearch) null else category, binding::viewType)
        rows = if (search == null && !marks.projects) base else {
            marks.project(base.map(::entry)).filter { search == null || it.matches(search) }.map { it.record }
        }
        val popup = popupRef.get() ?: return
        val clipboard = binding.clipboardTitle.get(popup) as TextView
        if (!clipboard.isSelected || !ready || (!isProjected && !overrideEmpty)) return
        overrideEmpty = isProjected
        showRows(popup, rows, search, category.takeUnless { clipboardSearch }, "剪贴板为空")
    }

    fun refreshPhrases() {
        val adapter = phraseAdapter() ?: return
        val phraseSearch = searching && showingPhrases
        val search = query.takeIf { phraseSearch }
        val filter = phraseCategory.takeUnless { phraseSearch }
        phraseRows = projectPhraseRows(binding.phrase.source(adapter), filter, search, binding.phrase::words, binding.phrase::isLink, ::phraseOrigin)
        val popup = popupRef.get() ?: return
        if (showingPhrases && (isPhraseProjected || phraseOverrideEmpty)) {
            phraseOverrideEmpty = isPhraseProjected
            showRows(popup, phraseRows, search, filter, "暂无常用语")
        }
    }

    private fun showRows(
        popup: PopupWindow,
        items: List<Any>,
        search: MiuiClipboardSearchQuery?,
        filter: MiuiClipboardCategory?,
        emptyText: String,
    ) {
        val recycler = binding.recycler.get(popup) as View
        val empty = binding.emptyView.get(popup) as TextView
        recycler.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        if (items.isEmpty()) {
            empty.text = when {
                search != null -> "没有匹配的条目"
                filter != null -> "暂无${filter.label}"
                else -> emptyText
            }
        }
    }

    fun updateHeader() {
        headerPage?.invoke()
        if (showingPhrases) refreshPhrases() else refresh()
    }

    fun installHeader(
        bar: LinearLayout,
        clipboard: TextView,
        phrase: TextView,
        ime: InputMethodService,
        controller: MiuiClipboardInlineSearch,
    ) {
        val popup = popupRef.get() ?: return
        val clear = binding.clear.get(popup) as ImageView
        val title = clear.parent as? ViewGroup ?: return
        if (bar.parent !== title) return
        val container = title.parent as? LinearLayout ?: return
        val titleColor = clipboard.currentTextColor
        palette?.let {
            container.backgroundTintList = ColorStateList.valueOf(it.panel)
            clear.imageTintList = ColorStateList.valueOf(it.secondaryText)
            (binding.emptyView.get(popup) as TextView).setTextColor(it.secondaryText)
        }
        bar.minimumWidth = 0
        bar.layoutParams = bar.layoutParams.apply { width = 0 }
        palette?.let { bar.backgroundTintList = ColorStateList.valueOf(it.control) }
        val clipboardFilters = installTabs(bar, clipboard, phrase, categories, { category }) { filter ->
            category = filter
            adapterRef.get()?.let { adapter ->
                binding.closeRows.invoke(adapter)
                binding.notifyChanged.invoke(adapter)
            }
        }
        val phraseTabs = categories.filter { it == null || it == MiuiClipboardCategory.Text || it == MiuiClipboardCategory.Link }
        val phraseFilters = installTabs(bar, clipboard, phrase, phraseTabs, { phraseCategory }) { filter ->
            phraseCategory = filter
            phraseAdapter()?.let { adapter ->
                binding.phrase.closeRows.invoke(adapter)
                binding.notifyChanged.invoke(adapter)
            }
        }
        clipboard.visibility = View.GONE
        phrase.visibility = View.GONE

        val index = title.indexOfChild(clear)
        val clearParams = clear.layoutParams
        val actionRow = LinearLayout(title.context).apply {
            id = clear.id
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconSize = title.dp(36)
        val switchPage = MiuiClipboardModeButton(title.context, palette?.accent ?: titleColor).apply {
            setOnClickListener {
                controller.finish(popup)
                (popup as View.OnClickListener).onClick(if (clipboard.isSelected) phrase else clipboard)
            }
        }
        val margins = container.layoutParams as? FrameLayout.LayoutParams
        val search = if (showSearch && margins != null) ClipboardSearchButton(title.context, palette?.accent ?: titleColor) else null
        title.removeView(clear)
        clear.id = View.NO_ID
        clear.setOnClickListener { (popup as View.OnClickListener).onClick(actionRow) }
        actionRow.addView(switchPage, LinearLayout.LayoutParams(iconSize, iconSize))
        if (search != null) actionRow.addView(search, LinearLayout.LayoutParams(iconSize, iconSize))
        val manage = clipboardManageButton(ime, palette?.accent ?: titleColor, true, marks,
            all = { adapterRef.get()?.let { binding.source(it).toTypedArray().filterNotNull().map(::entry) }.orEmpty() },
            visible = { refresh(); rows.map(::entry) },
            remove = ::delete,
        ) {
            adapterRef.get()?.let { binding.notifyChanged.invoke(it) }
            headerPage?.invoke()
        }
        actionRow.addView(manage, LinearLayout.LayoutParams(title.dp(42), iconSize))
        actionRow.addView(clear, LinearLayout.LayoutParams(clearParams.width, clearParams.height))
        clearParams.width = ViewGroup.LayoutParams.WRAP_CONTENT
        clearParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        title.addView(actionRow, index, clearParams)

        if (search != null && margins != null) installSearch(bar, title, container, margins, ime, controller, search, titleColor)
        headerPage = {
            val isClipboard = clipboard.isSelected
            clipboardFilters.visibility = if (isClipboard) View.VISIBLE else View.GONE
            phraseFilters.visibility = if (isClipboard) View.GONE else View.VISIBLE
            manage.visibility = if (isClipboard && !searching) View.VISIBLE else View.GONE
            clear.visibility = if (isClipboard && marks.filtered) View.GONE else View.VISIBLE
            if (!searching) search?.contentDescription = if (isClipboard) "搜索剪贴板" else "搜索常用语"
            switchPage.showPhrasesTarget(isClipboard)
        }
        updateHeader()
    }

    private fun installSearch(
        bar: LinearLayout,
        title: ViewGroup,
        container: LinearLayout,
        margins: FrameLayout.LayoutParams,
        ime: InputMethodService,
        controller: MiuiClipboardInlineSearch,
        search: ClipboardSearchButton,
        titleColor: Int,
    ) {
        val popup = popupRef.get() ?: return
        val barParams = bar.layoutParams
        val barIndex = title.indexOfChild(bar)
        val filterSlot = FrameLayout(title.context).apply {
            id = bar.id
            minimumWidth = bar.minimumWidth
            minimumHeight = barParams.height.coerceAtLeast(0)
        }
        title.removeView(bar)
        bar.id = View.NO_ID
        filterSlot.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        title.addView(filterSlot, barIndex, barParams)

        val input = controller.createEditor(ime).apply {
            id = View.generateViewId()
            hint = "搜索正文、文件名或应用"
            setTextColor(palette?.text ?: titleColor)
            palette?.let {
                setHintTextColor(it.secondaryText)
                highlightColor = it.selected
                backgroundTintList = ColorStateList.valueOf(it.accent)
            }
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            showSoftInputOnFocus = false
            filters = arrayOf(InputFilter.LengthFilter(200))
            textSize = 14f
            isFocusableInTouchMode = true
            setPaddingRelative(dp(10), 0, dp(10), 0)
            visibility = View.GONE
            doAfterTextChanged { if (searching) applyQuery(it?.toString()?.trim().orEmpty()) }
        }
        filterSlot.addView(input, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        search.setOnClickListener {
            if (searching) {
                controller.finish(popup)
                return@setOnClickListener
            }
            val bottomMargin = margins.bottomMargin
            fun restore() {
                searching = false
                input.text.clear()
                input.visibility = View.GONE
                bar.visibility = View.VISIBLE
                search.showClose(false)
                search.contentDescription = if (showingPhrases) "搜索常用语" else "搜索剪贴板"
                margins.bottomMargin = bottomMargin
                container.layoutParams = margins
                headerPage?.invoke()
                applyQuery("")
            }
            searching = true
            headerPage?.invoke()
            input.hint = if (showingPhrases) "搜索常用语或应用" else "搜索正文、文件名或应用"
            bar.visibility = View.GONE
            input.visibility = View.VISIBLE
            search.showClose(true)
            margins.bottomMargin = 0
            container.layoutParams = margins
            if (controller.start(popup, ime, input, ::restore)) {
                applyQuery("")
            } else {
                if (searching) restore()
                Toast.makeText(bar.context, "当前键盘窗口无法打开搜索框", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun installTabs(
        bar: LinearLayout,
        clipboard: TextView,
        phrase: TextView,
        categories: List<MiuiClipboardCategory?>,
        selected: () -> MiuiClipboardCategory?,
        onSelect: (MiuiClipboardCategory?) -> Unit,
    ): View {
        val selectedTypeface = clipboard.typeface
        val idleTypeface = phrase.typeface
        val tabsRow = LinearLayout(bar.context).apply { gravity = Gravity.CENTER_VERTICAL }
        val filters = HorizontalScrollView(bar.context).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
            addView(tabsRow, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        bar.addView(filters, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val tabs = categories.map { filter ->
            TextView(bar.context).apply {
                text = filter?.label ?: "全部"
                setTextSize(TypedValue.COMPLEX_UNIT_PX, clipboard.textSize)
                setTextColor(palette?.tabText ?: clipboard.textColors)
                gravity = clipboard.gravity
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                isFocusable = true
                val span = dp(4)
                setPaddingRelative(span, clipboard.paddingTop, span, clipboard.paddingBottom)
                background = palette?.tabBackground(dp(12).toFloat())
                    ?: clipboard.background?.constantState?.newDrawable(resources, context.theme)?.mutate()
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, clipboard.layoutParams.height, 1f)
                tabsRow.addView(this)
            }
        }
        fun updateTabs() {
            tabs.forEachIndexed { index, tab ->
                tab.isSelected = categories[index] == selected()
                tab.typeface = if (tab.isSelected) selectedTypeface else idleTypeface
            }
        }
        tabs.forEachIndexed { index, tab ->
            tab.setOnClickListener {
                val filter = categories[index]
                if (filter == selected()) return@setOnClickListener
                onSelect(filter)
                updateTabs()
            }
        }
        updateTabs()
        return filters
    }
}

internal fun projectClipboardRows(
    source: List<*>,
    category: MiuiClipboardCategory?,
    viewType: (Any) -> Int,
): List<Any> {
    // The MIUI clipboard worker mutates the ArrayList in place.
    val history = source.toTypedArray().filterNotNull()
    return if (category == null) history else history.filter { MiuiClipboardCategory.fromViewType(viewType(it)) == category }
}

internal fun clipboardIdentityIndex(source: List<*>?, item: Any?): Int =
    if (item == null) -1 else source?.toTypedArray()?.indexOfFirst { it === item } ?: -1

private fun View.clipboardRowAction(): String? = try {
    resources.getResourceEntryName(id)
} catch (_: Resources.NotFoundException) {
    null
}

private fun View.isClipboardRowAction(): Boolean {
    val name = clipboardRowAction()
    return name == "clipboard_item_layout" || name == "clipboard_type_layout" || name == "delete_button"
}

private fun Class<*>.field(name: String) = getDeclaredField(name).apply { isAccessible = true }
private fun Class<*>.method(name: String, vararg types: Class<*>) =
    getDeclaredMethod(name, *types).apply { isAccessible = true }

private fun View.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

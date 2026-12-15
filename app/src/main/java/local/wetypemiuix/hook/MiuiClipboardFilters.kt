package local.wetypemiuix.hook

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
import android.widget.ImageView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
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
import local.wetypemiuix.miuiClipboardFileNames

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
        val popups = Collections.synchronizedMap(WeakHashMap<Any, WeakReference<FilteredClipboardPanel>>())
        val adapters = Collections.synchronizedMap(WeakHashMap<Any, WeakReference<FilteredClipboardPanel>>())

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
                    val palette = if (preferences.usesKeyboardMonet() && !preferences.getBoolean(Settings.KEY_MIUI_CLIPBOARD_STOCK_COLORS, false)) {
                        monetAssets.refreshPalette()
                        miuiClipboardMonetPalette(bar.context.isNightUi()) { role -> monetAssets.color(bar.resources, role) }
                    } else null
                    val panel = FilteredClipboardPanel(
                        popup, adapter, binding, tabs, palette,
                        showSource = !preferences.getBoolean(Settings.KEY_MIUI_CLIPBOARD_HIDE_SOURCE, false),
                        showSearch = !preferences.getBoolean(Settings.KEY_MIUI_CLIPBOARD_HIDE_SEARCH, false),
                    )
                    popups[popup] = WeakReference(panel)
                    adapters[adapter] = WeakReference(panel)
                    panel.installTabs(bar, clipboard, phrase)
                    panel.installSearch(bar, ime, search)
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
            if (panel.showSource) binding.placeSourceBelowContent(holder, item) else binding.hideSource(holder)
            panel.palette?.let { binding.applyRowPalette(holder, it) }
            result
        }

        intercept(binding.onItemClick) { chain ->
            val popup = chain.thisObject ?: return@intercept chain.proceed()
            val panel = popups[popup]?.get() ?: return@intercept chain.proceed()
            if (!panel.isProjected) return@intercept chain.proceed()
            val view = chain.getArg(0) as View
            if (!view.isClipboardRowAction()) return@intercept chain.proceed()
            val visiblePosition = chain.getArg(1) as Int
            val item = panel.boundItems[view] ?: return@intercept null
            // Ignore stale holders when an incoming clip or a tab change has moved the row.
            if (panel.rows.getOrNull(visiblePosition) !== item) return@intercept null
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
            val item = adapters[adapter]?.get()?.clickedItem ?: return@intercept chain.proceed()
            val position = clipboardIdentityIndex(binding.source(adapter), item)
            if (position >= 0) chain.proceed(arrayOf(position)) else null
        }

        // Xiaomi writes the adapter's full list back on deletion and mutates it on incoming clips.
        // Only positions and RecyclerView notifications are projected.
        intercept(binding.notifyChanged) { chain ->
            adapters[chain.thisObject]?.get()?.refresh()
            chain.proceed()
        }
        for (method in binding.incrementalNotifications) {
            intercept(method) { chain ->
                val adapter = chain.thisObject
                if (adapters[adapter]?.get()?.isProjected != true) return@intercept chain.proceed()
                binding.notifyChanged.invoke(adapter)
                null
            }
        }
        intercept(binding.updateEmptyView) { chain ->
            val result = chain.proceed()
            val popup = chain.thisObject
            if (popup != null && chain.getArg(0) !== binding.phrases.get(popup)) {
                popups[popup]?.get()?.let {
                    it.ready = true
                    it.refresh()
                }
            }
            result
        }
        intercept(binding.titleClick) { chain ->
            val result = chain.proceed()
            popups[chain.thisObject]?.get()?.refresh()
            result
        }
        moduleLog(preferences, Log.INFO, "Installed MIUI clipboard categories, sources and search")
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
    val rowActions = listOf(itemLayout, typeLayout, holder.field("deleteButton"))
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
    private val isAcrossDevices = model.method("isAcrossDevices")

    fun source(instance: Any): List<*> = getList.invoke(instance) as List<*>
    fun viewType(item: Any): Int = getType.invoke(item) as Int
    fun content(item: Any): String? = getContent.invoke(item) as? String

    fun origin(item: Any): MiuiClipboardSource? = if (isAcrossDevices.invoke(item) == true) null else clipboardAppSource(item)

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

    fun placeSourceBelowContent(holder: Any, item: Any) {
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
            sourceIcons.get(icon.context, source.packageName) { bitmap ->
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
    private val binding: ClipboardPanelBinding,
    private val categories: List<MiuiClipboardCategory?>,
    val palette: MiuiClipboardMonetPalette?,
    val showSource: Boolean,
    private val showSearch: Boolean,
) {
    private val popupRef = WeakReference(popup)
    private val adapterRef = WeakReference(adapter)
    val boundItems = WeakHashMap<View, Any>()
    var rows: List<Any> = emptyList()
        private set
    var clickedItem: Any? = null
    var ready = false
    private var category: MiuiClipboardCategory? = null
    private var query: MiuiClipboardSearchQuery? = null
    private var searching = false
    private val names = IdentityHashMap<Any, Pair<String?, List<String>>>()
    private var overrideEmpty = false
    val isProjected: Boolean get() = if (searching) query != null else category != null

    fun applyQuery(value: String) {
        query = value.takeIf(String::isNotBlank)?.let(::MiuiClipboardSearchQuery)?.takeUnless { it.isEmpty }
        adapterRef.get()?.let(binding.notifyChanged::invoke)
    }

    fun recordBinding(holder: Any, item: Any?) {
        for (field in binding.rowActions) {
            val action = field.get(holder) as? View ?: continue
            if (item == null) boundItems.remove(action) else boundItems[action] = item
        }
    }

    fun refresh() {
        val adapter = adapterRef.get() ?: return
        val source = binding.source(adapter)
        val search = query
        rows = when {
            search != null -> source.toTypedArray().filterNotNull().filter { item ->
                if (search.matchesSource(binding.origin(item))) {
                    true
                } else {
                    val content = binding.content(item)
                    val cached = names[item]?.takeIf { it.first === content }?.second
                        ?: miuiClipboardFileNames(content).also { names[item] = content to it }
                    cached.any(search::matches)
                }
            }
            else -> projectClipboardRows(source, if (searching) null else category, binding::viewType)
        }
        val popup = popupRef.get() ?: return
        val clipboard = binding.clipboardTitle.get(popup) as TextView
        if (!clipboard.isSelected || !ready || (!isProjected && !overrideEmpty)) return
        val recycler = binding.recycler.get(popup) as View
        val empty = binding.emptyView.get(popup) as TextView
        recycler.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        overrideEmpty = isProjected
        if (rows.isEmpty()) {
            empty.text = when {
                search != null -> "没有匹配的条目"
                !searching && category != null -> "暂无${category?.label}"
                else -> "剪贴板为空"
            }
        }
    }

    fun installSearch(bar: LinearLayout, ime: InputMethodService, controller: MiuiClipboardInlineSearch) {
        val popup = popupRef.get() ?: return
        val clear = binding.clear.get(popup) as ImageView
        val title = clear.parent as? ViewGroup ?: return
        if (bar.parent !== title) return
        val container = title.parent as? LinearLayout ?: return
        val titleColor = (binding.clipboardTitle.get(popup) as TextView).currentTextColor
        palette?.let {
            container.backgroundTintList = ColorStateList.valueOf(it.panel)
            clear.imageTintList = ColorStateList.valueOf(it.secondaryText)
            (binding.emptyView.get(popup) as TextView).setTextColor(it.secondaryText)
        }
        if (!showSearch) return
        val margins = container.layoutParams as? FrameLayout.LayoutParams ?: return
        val index = title.indexOfChild(clear)
        val clearParams = clear.layoutParams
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
            hint = "搜索文件名或应用"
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
        val actionRow = LinearLayout(title.context).apply {
            id = clear.id
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconSize = title.dp(36)
        val search = ClipboardSearchButton(title.context, palette?.accent ?: titleColor)
        title.removeView(clear)
        clear.id = View.NO_ID
        clear.setOnClickListener { (popup as View.OnClickListener).onClick(actionRow) }
        actionRow.addView(search, LinearLayout.LayoutParams(iconSize, iconSize))
        actionRow.addView(clear, LinearLayout.LayoutParams(clearParams.width, clearParams.height))
        clearParams.width = ViewGroup.LayoutParams.WRAP_CONTENT
        clearParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        title.addView(actionRow, index, clearParams)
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
                margins.bottomMargin = bottomMargin
                container.layoutParams = margins
                names.clear()
                applyQuery("")
            }
            searching = true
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
        refresh()
    }

    fun installTabs(bar: LinearLayout, clipboard: TextView, phrase: TextView) {
        palette?.let { bar.backgroundTintList = ColorStateList.valueOf(it.control) }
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
                layoutParams = LinearLayout.LayoutParams(0, clipboard.layoutParams.height, 1f)
                bar.addView(this)
            }
        }
        fun updateTabs() {
            tabs.forEachIndexed { index, tab ->
                tab.isSelected = categories[index] == category
                tab.typeface = if (tab.isSelected) clipboard.typeface else phrase.typeface
            }
        }
        tabs.forEachIndexed { index, tab ->
            tab.setOnClickListener {
                val filter = categories[index]
                if (filter == category) return@setOnClickListener
                category = filter
                query = null
                names.clear()
                updateTabs()
                adapterRef.get()?.let { adapter ->
                    binding.closeRows.invoke(adapter)
                    binding.notifyChanged.invoke(adapter)
                }
            }
        }
        clipboard.visibility = View.GONE
        phrase.visibility = View.GONE
        updateTabs()
        refresh()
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

private fun View.isClipboardRowAction(): Boolean {
    val name = try {
        resources.getResourceEntryName(id)
    } catch (_: Resources.NotFoundException) {
        return false
    }
    return name == "clipboard_item_layout" || name == "clipboard_type_layout" || name == "delete_button"
}

private fun Class<*>.field(name: String) = getDeclaredField(name).apply { isAccessible = true }
private fun Class<*>.method(name: String, vararg types: Class<*>) =
    getDeclaredMethod(name, *types).apply { isAccessible = true }

private fun View.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

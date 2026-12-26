package local.wetypemiuix.hook

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.text.TextUtils
import android.text.format.Formatter
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.drawable.toDrawable
import local.wetypemiuix.MiuiClipboardSource

internal fun clipboardManageButton(
    ime: InputMethodService,
    color: Int,
    system: Boolean,
    marks: ClipboardMarks,
    all: () -> List<ClipboardEntry>,
    visible: () -> List<ClipboardEntry>,
    remove: (ClipboardEntry) -> Boolean,
    refresh: () -> Unit,
): TextView {
    val button = TextView(ime).apply {
        textSize = 13f
        setTextColor(color)
        gravity = Gravity.CENTER
        isSingleLine = true
    }
    fun label() {
        button.text = if (marks.filtered) "筛选" else "管理"
        button.contentDescription = if (marks.filtered) "剪贴板管理，筛选已开启" else "剪贴板管理"
    }
    label()
    button.setOnClickListener {
        fun update() {
            label()
            refresh()
        }
        val rows = all()
        val menu = PopupMenu(ime, button)
        val sources = menu.menu.addSubMenu("来源应用")
        fun option(name: String, pkg: String?) {
            sources.add(name).apply {
                isCheckable = true
                isChecked = marks.sourcePackage == pkg
                setOnMenuItemClickListener {
                    marks.sourcePackage = pkg
                    update()
                    true
                }
            }
        }
        option("所有来源", null)
        val apps = rows.mapNotNull { it.source }.distinctBy { it.packageName }.sortedBy { it.label }
        val duplicateNames = apps.groupingBy { it.label }.eachCount()
        for (app in apps) {
            val name = if (duplicateNames.getValue(app.label) > 1) "${app.label}（${app.packageName}）" else app.label
            option(name, app.packageName)
        }
        if (rows.any { it.source == null }) option(MiuiClipboardSource.UNKNOWN_LABEL, "")
        menu.menu.add("只看收藏").apply {
            isCheckable = true
            isChecked = marks.onlyFavorites
            setOnMenuItemClickListener {
                marks.onlyFavorites = !marks.onlyFavorites
                update()
                true
            }
        }
        if (marks.filtered) menu.menu.add("清除筛选").setOnMenuItemClickListener {
            marks.sourcePackage = null
            marks.onlyFavorites = false
            update()
            true
        }
        fun open(items: List<ClipboardEntry>, storage: Boolean) {
            if (items.isEmpty()) {
                ime.notice(if (storage) "没有本地附件" else "当前列表没有可管理的记录")
                return
            }
            ClipboardBatchWindow(ime, button, items, storage, marks, remove, ::update).show()
        }
        menu.menu.add("多选与管理").setOnMenuItemClickListener {
            open(visible(), false)
            true
        }
        if (system) {
            menu.menu.add("附件管理").setOnMenuItemClickListener {
                open(all().filter { it.isLocalFile }, true)
                true
            }
        } else if (rows.any { it.attachment != null }) {
            menu.menu.add("系统附件管理").setOnMenuItemClickListener {
                ime.notice("请在小米系统剪贴板的「管理 → 附件管理」中清理附件")
                true
            }
        }
        menu.show()
    }
    return button
}

private class ClipboardBatchWindow(
    private val ime: InputMethodService,
    private val anchor: View,
    items: List<ClipboardEntry>,
    private val storage: Boolean,
    private val marks: ClipboardMarks,
    private val remove: (ClipboardEntry) -> Boolean,
    private val refresh: () -> Unit,
) {
    private val rows = items.toMutableList()
    private val selection = ClipboardSelection()
    private val target = ime.currentInputConnection
    private val body = LinearLayout(ime).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(4))
    }
    private val popup = PopupWindow(body, ViewGroup.LayoutParams.MATCH_PARENT, dp(270), false)
    private val header = TextView(ime).apply { textSize = 14f; gravity = Gravity.CENTER_VERTICAL }
    private val actions = LinearLayout(ime).apply { gravity = Gravity.CENTER_VERTICAL }
    private var changed = false
    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = getItem(position)
            val number = selection.order(row)
            return ((convertView as? TextView) ?: TextView(parent.context).apply {
                textSize = 14f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(42)
                setPadding(dp(6), dp(6), dp(6), dp(6))
            }).apply {
                text = buildString {
                    append(if (number == 0) "○  " else "[$number]  ")
                    if (marks.pinned(row)) append("置顶 · ")
                    if (marks.favorite(row)) append("★  ")
                    if (storage) append(usage(listOf(row)) + "  ")
                    append(row.title.ifBlank { row.category.label })
                }
                isSelected = number > 0
            }
        }
    }

    fun show() {
        val root = ime.window?.window?.decorView ?: return
        if (!root.isAttachedToWindow || !anchor.isAttachedToWindow || !ime.isInputViewShown) return
        val color = TypedValue()
        val background = if (ime.theme.resolveAttribute(android.R.attr.colorBackground, color, true)) color.data else Color.WHITE
        popup.setBackgroundDrawable(background.toDrawable())
        popup.isOutsideTouchable = true
        val top = LinearLayout(ime).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(header, LinearLayout.LayoutParams(0, dp(40), 1f))
        top.addView(action("完成") { popup.dismiss() })
        body.addView(top)
        val list = ListView(ime).apply {
            adapter = this@ClipboardBatchWindow.adapter
            setOnItemClickListener { _, _, position, _ ->
                if (!selection.confirming) {
                    selection.toggle(rows[position])
                    redraw()
                }
            }
        }
        body.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        body.addView(HorizontalScrollView(ime).apply { addView(actions); isHorizontalScrollBarEnabled = true })
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) = popup.dismiss()
        }
        anchor.addOnAttachStateChangeListener(listener)
        popup.setOnDismissListener {
            anchor.removeOnAttachStateChangeListener(listener)
            if (changed && anchor.isAttachedToWindow) refresh()
        }
        redraw()
        popup.showAtLocation(root, Gravity.BOTTOM, 0, 0)
    }

    private fun usage(items: List<ClipboardEntry>): String {
        val (size, unknown) = clipboardStorageBytes(items)
        return when {
            unknown && size == 0L -> "大小未知"
            unknown -> "至少 " + Formatter.formatShortFileSize(ime, size)
            else -> Formatter.formatShortFileSize(ime, size)
        }
    }

    private fun redraw() {
        adapter.notifyDataSetChanged()
        val selected = selection.selected
        val count = selected.size
        actions.removeAllViews()
        fun add(title: String, run: () -> Unit) = actions.addView(action(title, run))
        if (selection.confirming) {
            header.text = if (storage) "清理已选 $count 条附件记录？" else "删除已选 $count 条记录？"
            add("取消") { selection.confirming = false; redraw() }
            add("确认删除") { delete(count) }
            return
        }
        header.text = when {
            storage && count == 0 -> "本地附件 · " + usage(rows)
            storage -> "已选 $count 条 · " + usage(selected)
            count == 0 -> "按顺序点选记录"
            else -> "已选 $count 条"
        }
        if (count == 0) {
            actions.addView(TextView(ime).apply {
                text = if (storage) "按历史记录显示附件大小，清理会删除选中的记录" else "收藏和置顶标记随历史记录保留"
                textSize = 12f
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(42)
            })
            return
        }
        val borrowed = selected.any { it.attachment != null }
        if (storage) add("清理所选") { selection.confirming = true; redraw() }
        if (selected.all { it.isText }) {
            add("纯文本粘贴") { paste(false) }
            add("去空行粘贴") { paste(true) }
            if (count > 1) add("合并复制") {
                val text = selection.text() ?: return@add
                try {
                    ime.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("", text))
                        ?: return@add ime.notice("剪贴板不可用")
                    popup.dismiss()
                } catch (_: SecurityException) {
                    ime.notice("无法写入剪贴板")
                }
            }
        }
        add(if (selected.all(marks::favorite)) "取消收藏" else "收藏") { mark(selected, false) }
        add(if (selected.all(marks::pinned)) "取消置顶" else "置顶") { mark(selected, true) }
        if (borrowed) add("系统附件管理") { ime.notice("请在小米系统剪贴板的「管理 → 附件管理」中清理附件") }
        else if (!storage) add("删除") { selection.confirming = true; redraw() }
    }

    private fun mark(selected: List<ClipboardEntry>, pin: Boolean) {
        marks.toggle(selected, pin)
        changed = true
        redraw()
    }

    private fun paste(stripBlankLines: Boolean) {
        val value = selection.text(stripBlankLines)
        if (value.isNullOrEmpty()) return ime.notice("没有可粘贴的文字")
        if (target == null || ime.currentInputConnection !== target || !ime.isInputViewShown ||
            !target.commitText(value, 1)
        ) {
            ime.notice("当前输入框未接收文字")
            return
        }
        popup.dismiss()
    }

    private fun delete(count: Int) {
        val deleted = selection.deleteConfirmed { row ->
            if (!anchor.isAttachedToWindow || !ime.isInputViewShown || ime.currentInputConnection !== target) {
                return@deleteConfirmed false
            }
            try {
                remove(row)
            } catch (error: ReflectiveOperationException) {
                Log.w("WeTypeMiuix", "Clipboard deletion failed: ${error.javaClass.simpleName}")
                false
            }
        }
        rows.removeAll(deleted.toSet())
        marks.deleted(deleted)
        changed = true
        if (deleted.size < count) ime.notice("有 ${count - deleted.size} 条记录未能删除，请重新打开剪贴板核对")
        if (rows.isEmpty()) popup.dismiss() else redraw()
    }

    private fun action(label: String, run: () -> Unit) = TextView(ime).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        minHeight = dp(42)
        setPadding(dp(9), 0, dp(9), 0)
        setOnClickListener { run() }
    }

    private fun dp(value: Int) = (value * ime.resources.displayMetrics.density + 0.5f).toInt()
}

private fun Context.notice(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

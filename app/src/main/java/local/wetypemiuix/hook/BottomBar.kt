package local.wetypemiuix.hook

import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Point
import android.graphics.Rect
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import kotlin.math.roundToInt
import local.wetypemiuix.BottomBarAction
import local.wetypemiuix.BottomBarLayout
import local.wetypemiuix.Settings

internal class BottomBar(
    private val prefs: SharedPreferences,
    private val nativePanels: NativePanels,
    private val version: WeTypeVersion,
) {
    private var attachedBar: WeakReference<AttachedBar>? = null
    private var candidateView: WeakReference<RelativeLayout>? = null
    private var nativeInputFrame: WeakReference<ViewGroup>? = null
    private var nativeBottomArea: WeakReference<ViewGroup>? = null
    private var nativeLayoutObserver: ViewTreeObserver? = null
    private var nativeBottomOccupiesSpace = false
    private val onNativeLayout = ViewTreeObserver.OnGlobalLayoutListener {
        val frame = nativeInputFrame?.get() ?: return@OnGlobalLayoutListener
        val occupiesSpace = nativeBottomOccupiesSpaceBelow(frame.getChildAt(0))
        if (occupiesSpace != nativeBottomOccupiesSpace) {
            nativeBottomOccupiesSpace = occupiesSpace
            frame.requestApplyInsets()
        }
    }
    private val onNativeAttach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            nativeLayoutObserver = view.viewTreeObserver.also { it.addOnGlobalLayoutListener(onNativeLayout) }
            view.requestApplyInsets()
        }

        override fun onViewDetachedFromWindow(view: View) = stopObservingNativeLayout()
    }

    fun attach(service: InputMethodService, view: View) {
        if (view !is ViewGroup) return

        val current = attachedBar?.get()
        if (current?.inputView === view) {
            refresh()
            return
        }

        current?.dispose()
        val bar = AttachedBar(service, view, prefs, nativePanels, version)
        attachedBar = WeakReference(bar)
        bar.start()
        bar.update(candidateView?.get())
    }

    fun onCandidateLayout(candidate: View) {
        if (candidate !is RelativeLayout) return
        if (candidateView?.get() !== candidate) candidateView = WeakReference(candidate)
        attachedBar?.get()?.update(candidate)
    }

    fun refresh() {
        attachedBar?.get()?.update(candidateView?.get())
    }

    fun observeNativeBottomArea(frame: ViewGroup?, area: ViewGroup?) {
        val oldFrame = nativeInputFrame?.get()
        if (oldFrame === frame && nativeBottomArea?.get() === area) return
        oldFrame?.removeOnAttachStateChangeListener(onNativeAttach)
        if (nativeLayoutObserver != null) oldFrame?.requestApplyInsets()
        stopObservingNativeLayout()
        nativeInputFrame = frame?.let(::WeakReference)
        nativeBottomArea = area?.let(::WeakReference)
        if (frame == null || area == null || Build.VERSION.SDK_INT < 35) return
        frame.addOnAttachStateChangeListener(onNativeAttach)
        if (frame.isAttachedToWindow) onNativeAttach.onViewAttachedToWindow(frame)
    }

    private fun stopObservingNativeLayout() {
        nativeLayoutObserver?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(onNativeLayout)
        nativeLayoutObserver = null
        nativeBottomOccupiesSpace = false
    }

    fun nativeBottomOccupiesSpaceBelow(input: View?): Boolean {
        val frame = nativeInputFrame?.get() ?: return false
        val area = nativeBottomArea?.get() ?: return false
        val parent = frame.parent as? LinearLayout ?: return false
        val params = area.layoutParams as? LinearLayout.LayoutParams ?: return false
        return input != null && input === frame.getChildAt(0) && parent.orientation == LinearLayout.VERTICAL &&
            area.parent === parent && parent.indexOfChild(area) == parent.indexOfChild(frame) + 1 &&
            area.isShown && area.height > 0 && area.childCount > 0 && params.height != 0 && params.weight == 0f
    }

    private class AttachedBar(
        private val service: InputMethodService,
        val inputView: ViewGroup,
        private val prefs: SharedPreferences,
        private val nativePanels: NativePanels,
        version: WeTypeVersion,
    ) : View.OnAttachStateChangeListener {
        private val dockedKeyboardContainerId = version.select(2131296985, 2131297020)
        private val toolbarId = version.select(2131296706, 2131296741)
        private val toolbarConfirmId = version.select(2131296690, 2131296726)
        private val hideButtonId = version.select(2131296691, 2131296727)
        private val settingToolbarId = version.select(2131297534, 2131297569)
        private val logoId = version.select(2131297066, 2131297101)
        private val logoContainerId = version.select(2131297065, 2131297100)
        private val logoGuideId = version.select(2131297739, 2131297774)
        private val rightContainerId = version.select(2131297342, 2131297377)
        private val packUpId = version.select(2131297216, 2131297251)
        private val strikeContainerId = version.select(2131297595, 2131297630)
        private val strikeTextId = version.select(2131297597, 2131297632)
        private val strikeSuffixId = version.select(2131297229, 2131297264)
        private val row = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        private val bounds = Rect()
        private val toolbarBounds = Rect()
        private val hostBounds = Rect()
        private val hostOrigin = Point()
        private var selectedLayout: BottomBarLayout? = null
        private var associationClass: Class<*>? = null
        private var associationCount: java.lang.reflect.Method? = null
        private var latestCandidate: WeakReference<RelativeLayout>? = null
        private val skin = try {
            HostMonetSkin(service.javaClass.classLoader!!)
        } catch (_: ReflectiveOperationException) {
            null
        }

        fun start() {
            inputView.addOnAttachStateChangeListener(this)
        }

        fun dispose() {
            inputView.removeOnAttachStateChangeListener(this)
            unmount(disposed = true)
        }

        override fun onViewAttachedToWindow(view: View) = update(latestCandidate?.get())

        override fun onViewDetachedFromWindow(view: View) = unmount()

        private fun unmount(disposed: Boolean = false) {
            row.visibility = View.GONE
            val parent = row.parent as? ViewGroup ?: return
            parent.post {
                if ((disposed || !inputView.isAttachedToWindow) && row.parent === parent) parent.removeView(row)
            }
        }

        fun update(candidate: RelativeLayout?) {
            if (candidate != null && latestCandidate?.get() !== candidate) latestCandidate = WeakReference(candidate)
            if (candidate == null || !prefs.getBoolean(Settings.KEY_BOTTOM_BAR, false) ||
                !inputView.isAttachedToWindow || !inputView.isShown || !candidate.isShown ||
                inputView.rootView !== candidate.rootView || service.isFullscreenMode || service.isExtractViewShown ||
                dockedKeyboard() == null || !candidate.getGlobalVisibleRect(hostBounds, hostOrigin)
            ) {
                row.visibility = View.GONE
                return
            }

            val toolbar = candidate.findViewById<ViewGroup>(toolbarId)
            if (toolbar == null || !toolbar.isShown || !toolbar.getGlobalVisibleRect(toolbarBounds) || hasNativeContent(candidate)) {
                row.visibility = View.GONE
                return
            }

            var start = hostBounds.left
            val logo = candidate.findViewById<View>(logoId)
            if (logo != null && logo.isShown && logo.alpha > 0f) {
                val logoContainer = candidate.findViewById<View>(logoContainerId)
                if (logoContainer != null && logoContainer.getGlobalVisibleRect(bounds)) start = bounds.right
            }
            val end = nativeControlsStart(candidate, toolbar)
            val layout = BottomBarLayout.forSetting(prefs.getInt(Settings.KEY_BOTTOM_BAR_LAYOUT, 0))
            val density = row.resources.displayMetrics.density
            val gap = (3 * density).roundToInt()
            val minimumWidth = (layout.actions.size * 28 * density).roundToInt()
            val slot = shortcutBarSlot(hostBounds.left, hostBounds.right, start, end, gap, minimumWidth)
            if (slot == null) {
                row.visibility = View.GONE
                return
            }

            if (selectedLayout != layout) {
                addButtons(layout)
                selectedLayout = layout
            }
            applyAppearance()
            val configuredHeight = (prefs.getInt(Settings.KEY_BOTTOM_BAR_HEIGHT, 40).coerceIn(32, 60) * density).roundToInt()
            val top = maxOf(hostBounds.top, toolbarBounds.top)
            val availableHeight = minOf(hostBounds.bottom, toolbarBounds.bottom) - top
            val height = minOf(configuredHeight, availableHeight)
            if (height <= 0) {
                row.visibility = View.GONE
                return
            }

            val x = slot.first - hostOrigin.x
            val y = top - hostOrigin.y + (availableHeight - height) / 2
            val width = slot.last - slot.first + 1
            if (row.parent !== candidate) {
                (row.parent as? ViewGroup)?.removeView(row)
                candidate.addView(row, newLayoutParams(x, y, width, height))
            } else {
                val params = row.layoutParams as RelativeLayout.LayoutParams
                if (params.width != width || params.height != height || params.leftMargin != x || params.topMargin != y) {
                    row.layoutParams = newLayoutParams(x, y, width, height)
                }
            }
            row.visibility = View.VISIBLE
        }

        private fun newLayoutParams(x: Int, y: Int, width: Int, height: Int) =
            RelativeLayout.LayoutParams(width, height).apply {
                addRule(RelativeLayout.ALIGN_PARENT_LEFT)
                addRule(RelativeLayout.ALIGN_PARENT_TOP)
                leftMargin = x
                topMargin = y
            }

        private fun hasNativeContent(candidate: RelativeLayout): Boolean {
            if (candidate.findViewById<View>(settingToolbarId)?.isShown == true ||
                candidate.findViewById<View>(toolbarConfirmId)?.isShown == true ||
                candidate.findViewById<View>(logoGuideId)?.isShown == true
            ) return true

            if (candidate.findViewById<View>(strikeContainerId)?.isShown == true) {
                val strike = candidate.findViewById<View>(strikeTextId)
                val suffix = candidate.findViewById<View>(strikeSuffixId) as? TextView
                if (suffix?.isShown == true && suffix.text.isNotEmpty()) return true
                if (strike?.isShown == true) {
                    val composing = try {
                        strike.javaClass.getMethod("getText").invoke(strike) as? CharSequence
                    } catch (_: ReflectiveOperationException) {
                        return true
                    }
                    if (!composing.isNullOrEmpty()) return true
                }
            }

            val candidates = candidate.findViewById<ViewGroup>(HOST_CANDIDATE_CONTAINER) ?: return false
            if (!candidates.isShown) return false
            val association = candidate.findViewById<View>(HOST_ASSOCIATION)
            if (association?.isShown == true) {
                if (associationClass != association.javaClass) {
                    associationClass = association.javaClass
                    associationCount = try {
                        association.javaClass.getMethod("getItemCount")
                    } catch (_: ReflectiveOperationException) {
                        null
                    }
                }
                val count = try {
                    associationCount?.invoke(association) as? Int
                } catch (_: ReflectiveOperationException) {
                    null
                }
                if (count == null || count > 0) return true
            }
            return (0 until candidates.childCount).any { index ->
                val child = candidates.getChildAt(index)
                child.id != HOST_NORMAL_CANDIDATE_CONTAINER && child.isShown && child.width > 0 && child.height > 0
            }
        }

        private fun nativeControlsStart(candidate: RelativeLayout, toolbar: ViewGroup): Int {
            // The stock horizontal list is right-aligned. Reuse its leading space only when it has no scroll range.
            var start = toolbarBounds.left
            if (!toolbar.canScrollHorizontally(-1) && !toolbar.canScrollHorizontally(1)) {
                var firstIcon = toolbarBounds.right
                for (index in 0 until toolbar.childCount) {
                    val child = toolbar.getChildAt(index)
                    if (child.isShown && child.getGlobalVisibleRect(bounds)) firstIcon = minOf(firstIcon, bounds.left)
                }
                if (firstIcon < toolbarBounds.right) start = firstIcon
            }
            for (id in intArrayOf(hideButtonId, rightContainerId, packUpId)) {
                val button = candidate.findViewById<View>(id)
                if (button?.isShown == true && button.getGlobalVisibleRect(bounds) &&
                    bounds.bottom > toolbarBounds.top && bounds.top < toolbarBounds.bottom
                ) start = minOf(start, bounds.left)
            }
            return start
        }

        private var appliedBackground: Int? = null

        private fun applyAppearance() {
            val night = skin?.night(row.resources, skin.theme()) ?: (row.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES)
            val base = if (night) DARK_BACKGROUND else LIGHT_BACKGROUND
            val custom = prefs.getBoolean(Settings.KEY_BOTTOM_BAR_USE_COLOR, false)
            val background = if (custom) prefs.getInt(Settings.KEY_BOTTOM_BAR_COLOR, base) else Color.TRANSPARENT
            val opacity = prefs.getInt(Settings.KEY_BOTTOM_BAR_OPACITY, 100).coerceIn(30, 100)
            val alpha = (Color.alpha(background) * opacity / 100f).roundToInt()
            val fill = Color.argb(alpha, Color.red(background), Color.green(background), Color.blue(background))
            if (appliedBackground != fill) {
                row.setBackgroundColor(fill)
                appliedBackground = fill
            }
            val foreground = readableForeground(background, base, alpha)
            val textSize = prefs.getInt(Settings.KEY_BOTTOM_BAR_TEXT_SIZE, 13).coerceIn(11, 18)
            val textSizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSize.toFloat(), row.resources.displayMetrics)
            for (index in 0 until row.childCount) {
                val button = row.getChildAt(index) as Button
                if (button.currentTextColor != foreground) button.setTextColor(foreground)
                if (button.textSize != textSizePx) button.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx)
            }
        }

        private fun dockedKeyboard(): View? {
            val layout = inputView.getChildAt(0) ?: return null
            if (layout.javaClass.name in NON_DOCKED_CLASSES) return null
            return layout.findViewById<View>(dockedKeyboardContainerId)?.takeIf { it.isShown }
        }

        private fun addButtons(layout: BottomBarLayout) {
            row.removeAllViews()
            for (action in layout.actions) {
                addButton(action.label, action.description) { button ->
                    when (action) {
                        BottomBarAction.SwitchInputMethod -> service.getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
                        BottomBarAction.HideKeyboard -> service.requestHideSelf(0)
                        BottomBarAction.MoveLeft -> service.sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
                        BottomBarAction.MoveRight -> service.sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT)
                        BottomBarAction.SelectAll -> performEditorAction(android.R.id.selectAll)
                        BottomBarAction.Cut -> performEditorAction(android.R.id.cut)
                        BottomBarAction.Copy -> performEditorAction(android.R.id.copy)
                        BottomBarAction.Paste -> performEditorAction(android.R.id.paste)
                        BottomBarAction.Phrases -> nativePanels.openPhrases(service)
                        BottomBarAction.Clipboard -> nativePanels.openClipboard(service)
                        BottomBarAction.AdjustKeyboard -> nativePanels.openLayoutEditor(service, button)
                    }
                }
            }
        }

        private fun addButton(label: String, description: String, onClick: (View) -> Unit) {
            val button = Button(service).apply {
                text = label
                contentDescription = description
                isAllCaps = false
                minWidth = 0
                minHeight = 0
                minimumWidth = 0
                minimumHeight = 0
                maxLines = 1
                setPadding(0, 0, 0, 0)
                gravity = Gravity.CENTER
                isFocusableInTouchMode = false
                setOnClickListener { button ->
                    if (prefs.getBoolean(Settings.KEY_BOTTOM_BAR_HAPTICS, false)) {
                        button.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    }
                    onClick(button)
                }
                val ripple = TypedValue()
                if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
                    setBackgroundResource(ripple.resourceId)
                }
            }
            row.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }

        private fun performEditorAction(id: Int) {
            service.currentInputConnection?.performContextMenuAction(id)
        }

        private fun readableForeground(color: Int, base: Int, alpha: Int): Int {
            fun blend(channel: Int, under: Int): Int = (channel * alpha + under * (255 - alpha)) / 255
            val visibleColor = Color.rgb(
                blend(Color.red(color), Color.red(base)),
                blend(Color.green(color), Color.green(base)),
                blend(Color.blue(color), Color.blue(base)),
            )
            return if (Color.luminance(visibleColor) >= 0.179f) Color.BLACK else Color.WHITE
        }

        companion object {
            private const val HOST_CANDIDATE_CONTAINER = 2131296488
            private const val HOST_NORMAL_CANDIDATE_CONTAINER = 2131296510
            private const val HOST_ASSOCIATION = 2131296396
            private val NON_DOCKED_CLASSES = setOf(
                "com.tencent.wetype.plugin.hld.float.c",
                "com.tencent.wetype.plugin.hld.hardware.f",
            )
            private const val LIGHT_BACKGROUND = 0xFFF2F3F5.toInt()
            private const val DARK_BACKGROUND = 0xFF292B30.toInt()
        }
    }
}

internal fun shortcutBarSlot(
    hostLeft: Int,
    hostRight: Int,
    logoRight: Int,
    controlsLeft: Int,
    gap: Int,
    minimumWidth: Int,
): IntRange? {
    val start = maxOf(hostLeft, logoRight) + gap
    val end = minOf(hostRight, controlsLeft) - gap
    return if (end - start >= minimumWidth) start until end else null
}

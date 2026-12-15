package local.wetypemiuix

internal enum class BottomBarAction(val label: String, val description: String = label) {
    SwitchInputMethod("切换输入法"),
    HideKeyboard("收起键盘"),
    MoveLeft("←", "光标左移"),
    MoveRight("→", "光标右移"),
    SelectAll("全选"),
    Cut("剪切"),
    Copy("复制"),
    Paste("粘贴"),
    Phrases("常用语"),
    Clipboard("剪切板"),
    AdjustKeyboard("调节键盘"),
}

internal enum class BottomBarLayout(val actions: List<BottomBarAction>) {
    InputMethod(listOf(BottomBarAction.SwitchInputMethod, BottomBarAction.HideKeyboard)),
    TextEdit(listOf(
        BottomBarAction.MoveLeft, BottomBarAction.MoveRight, BottomBarAction.SelectAll,
        BottomBarAction.Cut, BottomBarAction.Copy, BottomBarAction.Paste,
    )),
    NativePanels(listOf(BottomBarAction.Phrases, BottomBarAction.Clipboard, BottomBarAction.AdjustKeyboard));

    companion object {
        fun forSetting(value: Int): BottomBarLayout = entries[value.coerceIn(entries.indices)]
    }
}

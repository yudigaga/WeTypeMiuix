package local.wetypemiuix

internal enum class MiuiClipboardCategory(val label: String, val bit: Int) {
    Text("文本", 1),
    Image("图片", 2),
    File("文件", 4),
    Link("链接", 8);

    companion object {
        const val ALL = 15

        fun tabs(mask: Int): List<MiuiClipboardCategory?> = listOf(null) + visible(mask)

        fun visible(mask: Int): List<MiuiClipboardCategory> = entries.filter { mask and it.bit != 0 }

        // Values are the view types emitted by Xiaomi's clipboard manager.
        fun fromViewType(type: Int): MiuiClipboardCategory = when (type) {
            3 -> Link
            in 11..13 -> Image
            in 14..24 -> File
            else -> Text
        }
    }
}

package local.wetypemiuix.hook

import android.content.SharedPreferences
import androidx.core.content.edit
import java.security.MessageDigest
import java.util.Base64
import local.wetypemiuix.ClipboardFile
import local.wetypemiuix.ClipboardSearchFields
import local.wetypemiuix.MiuiClipboardCategory
import local.wetypemiuix.MiuiClipboardSearchQuery
import local.wetypemiuix.MiuiClipboardSource

internal class ClipboardEntry(
    val record: Any,
    val category: MiuiClipboardCategory,
    val title: String,
    val timestamp: Long,
    val source: MiuiClipboardSource?,
    private val nativeId: String,
    val files: List<ClipboardFile> = emptyList(),
    val attachment: WeTypeClipboardAttachment? = null,
    val synced: Boolean = false,
) {
    val isText get() = category == MiuiClipboardCategory.Text || category == MiuiClipboardCategory.Link
    val isLocalFile get() = !isText && !synced && attachment == null

    // Only a record fingerprint is persisted. Attachments can have regenerated thumbnails.
    val key by lazy(LazyThreadSafetyMode.NONE) {
        val names = files.joinToString("\u0000") { it.uri ?: it.name }
        val identity = "$timestamp\u0000$nativeId\u0000$category\u0000$title\u0000$names"
        Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8)),
        )
    }
    private val fields by lazy(LazyThreadSafetyMode.NONE) {
        ClipboardSearchFields(source, when {
            isText -> listOf(title)
            attachment != null -> attachment.names
            else -> files.map { it.name }
        })
    }
    fun matches(query: MiuiClipboardSearchQuery) = fields.matches(query)
}

internal class ClipboardResults {
    private var entries = emptyList<ClipboardEntry>()
    private var query = MiuiClipboardSearchQuery("")
    var visible = emptyList<ClipboardEntry>()
        private set

    fun replace(rows: List<ClipboardEntry>) {
        entries = rows
        applyQuery()
    }

    fun search(value: String) {
        query = MiuiClipboardSearchQuery(value)
        applyQuery()
    }

    private fun applyQuery() {
        visible = if (query.isEmpty) entries else entries.filter { it.matches(query) }
    }
}

internal class ClipboardMarks(private val prefs: SharedPreferences) {
    private var pins = prefs.getStringSet("pin", null).orEmpty()
    private var favorites = prefs.getStringSet("favorite", null).orEmpty()
    var onlyFavorites = false
    var sourcePackage: String? = null
    val filtered get() = onlyFavorites || sourcePackage != null
    val projects get() = filtered || pins.isNotEmpty()

    fun favorite(row: ClipboardEntry) = favorites.isNotEmpty() && row.key in favorites
    fun pinned(row: ClipboardEntry) = pins.isNotEmpty() && row.key in pins

    fun project(rows: List<ClipboardEntry>): List<ClipboardEntry> {
        val filteredRows = if (!filtered) rows else rows.filter { row ->
            (!onlyFavorites || favorite(row)) &&
                (sourcePackage == null || sourcePackage == row.source?.packageName.orEmpty())
        }
        return if (pins.isEmpty()) filteredRows else filteredRows.sortedByDescending(::pinned)
    }

    fun toggle(rows: List<ClipboardEntry>, pin: Boolean) {
        val current = if (pin) pins else favorites
        val selected = rows.mapTo(mutableSetOf()) { it.key }
        val next = if (current.containsAll(selected)) current - selected else current + selected
        if (pin) pins = next else favorites = next
        prefs.edit { putStringSet(if (pin) "pin" else "favorite", next) }
    }

    fun deleted(rows: List<ClipboardEntry>) {
        if (rows.isEmpty() || pins.isEmpty() && favorites.isEmpty()) return
        val keys = rows.filter { pinned(it) || favorite(it) }.mapTo(mutableSetOf()) { it.key }
        if (keys.isEmpty()) return
        pins = pins - keys
        favorites = favorites - keys
        prefs.edit {
            putStringSet("pin", pins)
            putStringSet("favorite", favorites)
        }
    }
}

internal inline fun removeClipboardEntry(
    row: ClipboardEntry,
    currentRows: () -> List<*>,
    removeAt: (Int) -> Boolean,
): Boolean {
    // Each deletion and each incoming clip can move the next selected item.
    val index = clipboardIdentityIndex(currentRows(), row.record)
    return index >= 0 && removeAt(index) && clipboardIdentityIndex(currentRows(), row.record) < 0
}

internal class ClipboardSelection {
    private val entries = mutableListOf<ClipboardEntry>()
    val selected: List<ClipboardEntry> get() = entries.toList()
    var confirming = false

    fun order(row: ClipboardEntry) = entries.indexOf(row) + 1

    fun toggle(row: ClipboardEntry) {
        confirming = false
        if (!entries.remove(row)) entries.add(row)
    }

    fun text(stripBlankLines: Boolean = false): String? {
        if (entries.isEmpty() || entries.any { !it.isText || it.title.isEmpty() }) return null
        val full = entries.joinToString("\n") { it.title }
        return if (stripBlankLines) full.lineSequence().filterNot(String::isBlank).joinToString("\n").ifEmpty { null }
        else full
    }

    fun deleteConfirmed(remove: (ClipboardEntry) -> Boolean): List<ClipboardEntry> {
        if (!confirming) return emptyList()
        confirming = false
        val removed = entries.filter { it.attachment == null && remove(it) }
        entries.removeAll(removed.toSet())
        return removed
    }
}

internal fun clipboardStorageBytes(rows: List<ClipboardEntry>): Pair<Long, Boolean> {
    var bytes = 0L
    var unknown = false
    val seen = mutableSetOf<String>()
    for (row in rows) {
        if (!row.isLocalFile) continue
        if (row.files.isEmpty()) unknown = true
        for (file in row.files) {
            if (file.uri != null && !seen.add(file.uri)) continue
            val size = file.bytes
            if (size == null || Long.MAX_VALUE - bytes < size) unknown = true else bytes += size
        }
    }
    return bytes to unknown
}

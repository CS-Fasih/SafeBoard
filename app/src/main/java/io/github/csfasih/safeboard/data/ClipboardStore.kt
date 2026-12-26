package io.github.csfasih.safeboard.data

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Clipboard history. Off by default. Unpinned clips disappear after an hour, pinned ones stay. Content
 * that apps mark as sensitive, such as passwords from a password manager, is never kept.
 */
class ClipboardStore(private val context: Context, private val prefs: Prefs, private val images: RecentImages) {
    data class Clip(val text: String, val time: Long, val pinned: Boolean)

    private val file = File(context.filesDir, "clipboard.json")
    private val manager = context.getSystemService(ClipboardManager::class.java)
    private var items: List<Clip>? = null
    var onChange: (() -> Unit)? = null

    /** The last thing copied, offered in the suggestion strip for a minute. */
    var fresh: Clip? = null
        private set

    private val listener = ClipboardManager.OnPrimaryClipChangedListener { capture() }

    fun start() = manager.addPrimaryClipChangedListener(listener)
    fun stop() = manager.removePrimaryClipChangedListener(listener)

    private fun capture() {
        // Do not even look at the clipboard unless a feature that needs it is on.
        if (!prefs.clipboardHistory && !prefs.clipboardSuggestion) return
        val clip = try { manager.primaryClip } catch (e: SecurityException) { null } ?: return
        if (clip.itemCount == 0) return
        val sensitive = clip.description.extras?.let {
            it.getBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", false)
        } ?: false
        val first = clip.getItemAt(0)
        first.uri?.let { if (!sensitive && prefs.clipboardSuggestion && clip.description.hasMimeType("image/*")) { fresh = null; images.copied(it); return } }
        val text = first.text?.toString()?.takeIf { it.isNotBlank() }
        if (text == null || sensitive) {
            fresh = null
            onChange?.invoke()
            return
        }
        val entry = Clip(text.take(MAX_LENGTH), System.currentTimeMillis(), false)
        fresh = entry
        if (prefs.clipboardHistory && !prefs.incognito) {
            val list = all()
            val old = list.firstOrNull { it.text == entry.text }
            save(listOf(entry.copy(pinned = old?.pinned ?: false)) + list.filter { it.text != entry.text })
        }
        onChange?.invoke()
    }

    fun takeFresh(): Clip? = fresh?.takeIf { prefs.clipboardSuggestion && System.currentTimeMillis() - it.time < FRESH_MS }
    fun clearFresh() { fresh = null }

    fun all(): List<Clip> {
        val limit = System.currentTimeMillis() - KEEP_MS
        val current = items ?: read()
        val alive = current.filter { it.pinned || it.time > limit }
        if (alive.size != current.size) save(alive) else items = alive
        return alive
    }

    fun pin(clip: Clip, pinned: Boolean) = save(all().map { if (it.text == clip.text) it.copy(pinned = pinned, time = System.currentTimeMillis()) else it })
    fun remove(clip: Clip) = save(all().filter { it.text != clip.text })
    fun clear() { save(emptyList()); fresh = null }

    private fun read(): List<Clip> = try {
        val a = JSONArray(file.readText())
        List(a.length()) { i -> a.getJSONObject(i).let { Clip(it.getString("text"), it.getLong("time"), it.getBoolean("pinned")) } }
    } catch (e: Exception) {
        emptyList()
    }

    private fun save(list: List<Clip>) {
        val kept = list.sortedByDescending { it.time }.let { l -> l.filter { it.pinned } + l.filter { !it.pinned }.take(MAX_ITEMS) }
        items = kept
        try {
            if (kept.isEmpty()) file.delete() else {
                val a = JSONArray()
                for (c in kept) a.put(JSONObject().put("text", c.text).put("time", c.time).put("pinned", c.pinned))
                file.writeText(a.toString())
            }
        } catch (e: java.io.IOException) {
            Log.w("SafeBoard", "Clipboard history could not be saved", e)
        }
    }

    private companion object {
        const val MAX_ITEMS = 40
        const val MAX_LENGTH = 20_000
        const val KEEP_MS = 60 * 60 * 1000L
        const val FRESH_MS = 60 * 1000L
    }
}

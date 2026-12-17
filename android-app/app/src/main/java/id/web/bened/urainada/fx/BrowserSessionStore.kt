package id.web.bened.urainada.fx

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class SavedTabItem(
    val id: String,
    val url: String,
    val title: String,
    val parentTabId: String? = null,
    val urlHistory: List<String> = emptyList()
)

data class SavedTabSession(
    val tabs: List<SavedTabItem>,
    val activeIndex: Int
)

data class BrowserHistoryEntry(
    val url: String,
    val title: String,
    val timestampMs: Long
)

/**
 * Persistent storage for open Browser Tabs (with per-tab back history),
 * Recently Closed Tabs, and Browsing History (shared by Lite & Pro).
 */
object BrowserSessionStore {

    private const val PREFS_NAME = "urainada_browser_session_v1"
    private const val KEY_OPEN_TABS = "open_tabs_json"
    private const val KEY_ACTIVE_INDEX = "active_tab_index"
    private const val KEY_HISTORY = "browsing_history_json"
    private const val KEY_CLOSED_TABS = "recently_closed_tabs_json"

    private const val MAX_HISTORY_ITEMS = 60
    private const val MAX_CLOSED_TABS = 10
    private const val MAX_TAB_URL_HISTORY = 15

    private fun isPersistableUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val clean = url.trim()
        if (!clean.startsWith("http://", true) && !clean.startsWith("https://", true)) return false
        return runCatching {
            val uri = Uri.parse(clean)
            !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    @Synchronized
    fun saveSession(
        context: Context,
        tabs: List<SavedTabItem>,
        activeIndex: Int,
        syncCommit: Boolean = false
    ) {
        val valid = tabs.filter { isPersistableUrl(it.url) }.take(5)
        val arr = JSONArray()
        for (t in valid) {
            val histArr = JSONArray()
            for (h in t.urlHistory.filter { isPersistableUrl(it) }.takeLast(MAX_TAB_URL_HISTORY)) {
                histArr.put(h)
            }
            val obj = JSONObject().apply {
                put("id", t.id)
                put("url", t.url.trim())
                put("title", t.title.trim())
                if (!t.parentTabId.isNullOrBlank()) put("parentTabId", t.parentTabId)
                put("urlHistory", histArr)
            }
            arr.put(obj)
        }
        val safeIdx = if (valid.isEmpty()) 0 else activeIndex.coerceIn(0, valid.lastIndex)
        val editor = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_OPEN_TABS, arr.toString())
            .putInt(KEY_ACTIVE_INDEX, safeIdx)
        if (syncCommit) editor.commit() else editor.apply()
    }

    @Synchronized
    fun loadSession(context: Context): SavedTabSession? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_OPEN_TABS, null) ?: return null
        val savedIdx = prefs.getInt(KEY_ACTIVE_INDEX, 0)
        val tabs = ArrayList<SavedTabItem>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url", "").trim()
                if (!isPersistableUrl(url)) continue
                val id = obj.optString("id", "").trim().ifEmpty { "tab_$i" }
                val title = obj.optString("title", "").trim()
                val parentId = obj.optString("parentTabId", "").trim().takeIf { it.isNotEmpty() }
                val hist = ArrayList<String>()
                val histArr = obj.optJSONArray("urlHistory")
                if (histArr != null) {
                    for (j in 0 until histArr.length()) {
                        val hu = histArr.optString(j, "").trim()
                        if (isPersistableUrl(hu) && hist.lastOrNull() != hu) {
                            hist.add(hu)
                        }
                    }
                }
                if (hist.lastOrNull() != url) {
                    hist.add(url)
                }
                tabs.add(
                    SavedTabItem(
                        id = id,
                        url = url,
                        title = title,
                        parentTabId = parentId,
                        urlHistory = hist.takeLast(MAX_TAB_URL_HISTORY)
                    )
                )
            }
        }
        if (tabs.isEmpty()) return null
        return SavedTabSession(
            tabs = tabs.take(5),
            activeIndex = savedIdx.coerceIn(0, tabs.take(5).lastIndex)
        )
    }

    @Synchronized
    fun recordVisit(context: Context, url: String, title: String) {
        if (!isPersistableUrl(url)) return
        val cleanUrl = url.trim()
        val cleanTitle = title.trim()
        val list = getHistory(context).toMutableList()
        val existingIdx = list.indexOfFirst { it.url == cleanUrl }
        val resolvedTitle = when {
            cleanTitle.isNotEmpty() && !cleanTitle.equals("Tab Baru", true) -> cleanTitle
            existingIdx >= 0 && list[existingIdx].title.isNotEmpty() -> list[existingIdx].title
            else -> runCatching { Uri.parse(cleanUrl).host.orEmpty().removePrefix("www.") }.getOrDefault(cleanUrl)
        }
        if (existingIdx >= 0) {
            list.removeAt(existingIdx)
        }
        list.add(
            0,
            BrowserHistoryEntry(
                url = cleanUrl,
                title = resolvedTitle.take(120),
                timestampMs = System.currentTimeMillis()
            )
        )
        saveEntryList(context, KEY_HISTORY, list.take(MAX_HISTORY_ITEMS))
    }

    @Synchronized
    fun getHistory(context: Context): List<BrowserHistoryEntry> =
        readEntryList(context, KEY_HISTORY)

    @Synchronized
    fun removeHistoryItem(context: Context, url: String) {
        val list = getHistory(context).filterNot { it.url == url }
        saveEntryList(context, KEY_HISTORY, list)
    }

    @Synchronized
    fun clearHistory(context: Context) {
        saveEntryList(context, KEY_HISTORY, emptyList())
    }

    @Synchronized
    fun recordClosedTab(context: Context, url: String, title: String) {
        if (!isPersistableUrl(url)) return
        val cleanUrl = url.trim()
        val cleanTitle = title.trim().ifEmpty {
            runCatching { Uri.parse(cleanUrl).host.orEmpty().removePrefix("www.") }.getOrDefault(cleanUrl)
        }
        val list = getClosedTabs(context).toMutableList()
        list.removeAll { it.url == cleanUrl }
        list.add(
            0,
            BrowserHistoryEntry(
                url = cleanUrl,
                title = cleanTitle.take(120),
                timestampMs = System.currentTimeMillis()
            )
        )
        saveEntryList(context, KEY_CLOSED_TABS, list.take(MAX_CLOSED_TABS))
    }

    @Synchronized
    fun getClosedTabs(context: Context): List<BrowserHistoryEntry> =
        readEntryList(context, KEY_CLOSED_TABS)

    @Synchronized
    fun popLatestClosedTab(context: Context): BrowserHistoryEntry? {
        val list = getClosedTabs(context).toMutableList()
        if (list.isEmpty()) return null
        val first = list.removeAt(0)
        saveEntryList(context, KEY_CLOSED_TABS, list)
        return first
    }

    @Synchronized
    fun clearClosedTabs(context: Context) {
        saveEntryList(context, KEY_CLOSED_TABS, emptyList())
    }

    private fun readEntryList(context: Context, key: String): List<BrowserHistoryEntry> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(key, null) ?: return emptyList()
        val out = ArrayList<BrowserHistoryEntry>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url", "").trim()
                if (!isPersistableUrl(url)) continue
                out.add(
                    BrowserHistoryEntry(
                        url = url,
                        title = obj.optString("title", "").trim(),
                        timestampMs = obj.optLong("timestampMs", 0L)
                    )
                )
            }
        }
        return out
    }

    private fun saveEntryList(context: Context, key: String, list: List<BrowserHistoryEntry>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("url", item.url)
                    put("title", item.title)
                    put("timestampMs", item.timestampMs)
                }
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key, arr.toString())
            .apply()
    }
}

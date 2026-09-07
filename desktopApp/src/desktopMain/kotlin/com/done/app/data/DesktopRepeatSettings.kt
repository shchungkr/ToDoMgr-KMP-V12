package com.done.app.data

import com.done.app.util.RepeatSettingsStore
import java.util.prefs.Preferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class DesktopRepeatSettings : RepeatSettingsStore {
    private val prefs = Preferences.userRoot().node("com/done/todomgr/repeat")

    override fun getDailyCount()   = prefs.getInt("daily_count",   2)
    override fun getWeeklyCount()  = prefs.getInt("weekly_count",  2)
    override fun getMonthlyCount() = prefs.getInt("monthly_count", 2)
    override fun getWeeklyDay()    = prefs.get("weekly_day",   "")
    override fun getMonthlyDay()   = prefs.get("monthly_day",  "")

    override fun setDailyCount(v: Int)   { prefs.putInt("daily_count",   v.coerceIn(1, 31)) }
    override fun setWeeklyCount(v: Int)  { prefs.putInt("weekly_count",  v.coerceIn(1, 52)) }
    override fun setMonthlyCount(v: Int) { prefs.putInt("monthly_count", v.coerceIn(1, 12)) }
    override fun setWeeklyDay(v: String)  { prefs.put("weekly_day",  v) }
    override fun setMonthlyDay(v: String) { prefs.put("monthly_day", v) }

    override fun getViewRange(): String = prefs.get("view_range", "prev_next")
    override fun setViewRange(v: String) { prefs.put("view_range", v) }

    fun getWifiOnlyUpload(): Boolean = prefs.getBoolean("wifi_only_upload", false)
    fun setWifiOnlyUpload(v: Boolean) { prefs.putBoolean("wifi_only_upload", v) }

    fun getMaxAttachmentBytes(): Long = prefs.getLong("max_attachment_bytes", 30L * 1024 * 1024)
    fun setMaxAttachmentBytes(v: Long) { prefs.putLong("max_attachment_bytes", v) }

    override fun getHideCompleted(): Boolean = prefs.getBoolean("hide_completed", false)
    override fun setHideCompleted(v: Boolean) { prefs.putBoolean("hide_completed", v) }

    // Top 고정 - StateFlow로 외부 observe 가능
    private val _topKeyFlow = MutableStateFlow(prefs.get("top_key", ""))
    val topKeyFlow: StateFlow<String> = _topKeyFlow

    fun getTopKey(): String = prefs.get("top_key", "")
    fun setTopKey(v: String) {
        prefs.put("top_key", v)
        prefs.putLong("top_updated_at", System.currentTimeMillis())
        _topKeyFlow.value = v
    }
    fun clearTopKey() {
        prefs.put("top_key", "")
        prefs.putLong("top_updated_at", System.currentTimeMillis())
        _topKeyFlow.value = ""
    }
    fun getTopUpdatedAt(): Long = prefs.getLong("top_updated_at", 0L)
    fun setTopKeyFromRemote(key: String, updatedAt: Long) {
        prefs.put("top_key", key)
        prefs.putLong("top_updated_at", updatedAt)
        _topKeyFlow.value = key
    }
}

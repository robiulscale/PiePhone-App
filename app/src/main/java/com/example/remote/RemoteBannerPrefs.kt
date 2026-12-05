package com.example.remote

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object RemoteBannerPrefs {

    const val DISMISS_COOLDOWN_MS: Long = 5L * 60L * 60L * 1000L // 5 hours

    private const val PREFS_NAME = "piphone_remote_sync_prefs"
    private const val KEY_IS_PUBLISHER_DEVICE = "is_admin_publisher_device"
    private const val KEY_DISMISSED_NOTICE_ENTRIES = "dismissed_notice_entries"
    private const val KEY_DISMISSED_ANNOUNCEMENT_SIG = "dismissed_announcement_sig"
    private const val KEY_DISMISSED_ANNOUNCEMENT_AT = "dismissed_announcement_at"
    private const val KEY_DISMISSED_UPDATE_SIG = "dismissed_update_sig"
    private const val KEY_DISMISSED_UPDATE_AT = "dismissed_update_at"
    private const val KEY_DISMISSED_MAINTENANCE_SIG = "dismissed_maintenance_sig"
    private const val KEY_DISMISSED_MAINTENANCE_AT = "dismissed_maintenance_at"

    @Volatile
    private var loadedPublisher = false
    private val _isPublisherDevice = MutableStateFlow(false)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun ensurePublisherLoaded(context: Context) {
        if (!loadedPublisher) {
            synchronized(this) {
                if (!loadedPublisher) {
                    _isPublisherDevice.value = prefs(context).getBoolean(KEY_IS_PUBLISHER_DEVICE, false)
                    loadedPublisher = true
                }
            }
        }
    }

    fun isPublisherDevice(context: Context): Boolean {
        ensurePublisherLoaded(context)
        return _isPublisherDevice.value
    }

    fun observeIsPublisherDevice(context: Context): StateFlow<Boolean> {
        ensurePublisherLoaded(context)
        return _isPublisherDevice.asStateFlow()
    }

    fun setPublisherDevice(context: Context, enabled: Boolean) {
        loadedPublisher = true
        _isPublisherDevice.value = enabled
        prefs(context).edit().putBoolean(KEY_IS_PUBLISHER_DEVICE, enabled).apply()
    }

    fun noticeToken(notice: BroadcastNotice): String =
        "${notice.id}:${notice.updatedAt?.seconds ?: 0L}"

    fun getDismissedNotices(context: Context): Map<String, Long> {
        val raw = prefs(context).getStringSet(KEY_DISMISSED_NOTICE_ENTRIES, emptySet()).orEmpty()
        val result = LinkedHashMap<String, Long>()
        for (entry in raw) {
            val sep = entry.lastIndexOf('@')
            if (sep > 0) {
                val token = entry.substring(0, sep)
                val ts = entry.substring(sep + 1).toLongOrNull() ?: continue
                result[token] = ts
            }
        }
        return result
    }

    fun isNoticeWithinCooldown(
        dismissedNotices: Map<String, Long>,
        token: String,
        nowMs: Long
    ): Boolean {
        val ts = dismissedNotices[token] ?: return false
        return nowMs >= ts && (nowMs - ts) < DISMISS_COOLDOWN_MS
    }

    fun markNoticeDismissed(
        context: Context,
        token: String,
        nowMs: Long = System.currentTimeMillis()
    ): Map<String, Long> {
        val updated = LinkedHashMap(getDismissedNotices(context))
        updated[token] = nowMs
        // Keep only recent entries within cooldown (or latest 100) so prefs stay small
        val trimmed = updated.entries
            .filter { (_, ts) -> nowMs >= ts && (nowMs - ts) < DISMISS_COOLDOWN_MS * 2L }
            .sortedByDescending { it.value }
            .take(100)
            .associate { it.key to it.value }
        val encoded = trimmed.entries.map { (k, v) -> "$k@$v" }.toSet()
        prefs(context).edit().putStringSet(KEY_DISMISSED_NOTICE_ENTRIES, encoded).apply()
        return trimmed
    }

    fun getDismissedAnnouncement(context: Context): Pair<String?, Long> {
        val p = prefs(context)
        return p.getString(KEY_DISMISSED_ANNOUNCEMENT_SIG, null) to
            p.getLong(KEY_DISMISSED_ANNOUNCEMENT_AT, 0L)
    }

    fun markAnnouncementDismissed(
        context: Context,
        sig: String,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<String?, Long> {
        prefs(context).edit()
            .putString(KEY_DISMISSED_ANNOUNCEMENT_SIG, sig)
            .putLong(KEY_DISMISSED_ANNOUNCEMENT_AT, nowMs)
            .apply()
        return sig to nowMs
    }

    fun getDismissedUpdate(context: Context): Pair<String?, Long> {
        val p = prefs(context)
        return p.getString(KEY_DISMISSED_UPDATE_SIG, null) to
            p.getLong(KEY_DISMISSED_UPDATE_AT, 0L)
    }

    fun markUpdateDismissed(
        context: Context,
        sig: String,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<String?, Long> {
        prefs(context).edit()
            .putString(KEY_DISMISSED_UPDATE_SIG, sig)
            .putLong(KEY_DISMISSED_UPDATE_AT, nowMs)
            .apply()
        return sig to nowMs
    }

    fun getDismissedMaintenance(context: Context): Pair<String?, Long> {
        val p = prefs(context)
        return p.getString(KEY_DISMISSED_MAINTENANCE_SIG, null) to
            p.getLong(KEY_DISMISSED_MAINTENANCE_AT, 0L)
    }

    fun markMaintenanceDismissed(
        context: Context,
        sig: String,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<String?, Long> {
        prefs(context).edit()
            .putString(KEY_DISMISSED_MAINTENANCE_SIG, sig)
            .putLong(KEY_DISMISSED_MAINTENANCE_AT, nowMs)
            .apply()
        return sig to nowMs
    }

    fun isWithinCooldown(
        currentSig: String?,
        dismissed: Pair<String?, Long>,
        nowMs: Long
    ): Boolean {
        if (currentSig == null || dismissed.first != currentSig) return false
        val ts = dismissed.second
        return nowMs >= ts && (nowMs - ts) < DISMISS_COOLDOWN_MS
    }
}

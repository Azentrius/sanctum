// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.content.Context

/**
 * What the user chose for the native sync (which accounts sync, how often) and how each account's
 * last sync ended. Nothing here is secret; the app passwords stay in [CredentialStore].
 */
class SyncSettings(private val store: KeyValueStore) {

    fun isEnabled(accountId: String): Boolean = store.get(KEY_ENABLED + accountId) == "1"

    fun setEnabled(accountId: String, enabled: Boolean) {
        if (enabled) {
            store.put(KEY_ENABLED + accountId, "1")
        } else {
            store.remove(KEY_ENABLED + accountId)
        }
    }

    /** Minutes between two background syncs; 0 means only when the user asks for one. */
    var intervalMinutes: Int
        get() = store.get(KEY_INTERVAL)?.toIntOrNull()?.takeIf { it in INTERVALS } ?: DEFAULT_INTERVAL
        set(value) {
            require(value in INTERVALS) { "unsupported interval" }
            store.put(KEY_INTERVAL, value.toString())
        }

    fun lastOutcome(accountId: String): SyncOutcome? =
        store.get(KEY_OUTCOME + accountId)?.let(SyncOutcome::decode)

    fun setLastOutcome(accountId: String, outcome: SyncOutcome) =
        store.put(KEY_OUTCOME + accountId, outcome.encode())

    fun clearLastOutcome(accountId: String) = store.remove(KEY_OUTCOME + accountId)

    /** Whether the app has had access to the contacts when it last looked, to notice when the user gives it. */
    var contactsAccess: Boolean
        get() = store.get(KEY_CONTACTS) == "1"
        set(value) = if (value) store.put(KEY_CONTACTS, "1") else store.remove(KEY_CONTACTS)

    /** Forgets an account that was removed. */
    fun forget(accountId: String) {
        store.remove(KEY_ENABLED + accountId)
        store.remove(KEY_OUTCOME + accountId)
    }

    companion object {
        const val DEFAULT_INTERVAL = 15

        /** 15 minutes is the shortest interval WorkManager allows; 0 is "manually". */
        val INTERVALS = setOf(0, 15, 60, 240)

        private const val PREFS = "sanctum_sync_settings"
        private const val KEY_ENABLED = "enabled:"
        private const val KEY_INTERVAL = "interval_minutes"
        private const val KEY_OUTCOME = "outcome:"
        private const val KEY_CONTACTS = "contacts_access"

        fun forContext(context: Context): SyncSettings = SyncSettings(
            SharedPreferencesStore(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)),
        )
    }
}

/**
 * How a sync of one account ended, how many events and contacts it added, changed or removed (on the
 * device or on the server), and how many conflicts left a copy of the device's version.
 */
data class SyncOutcome(val finishedAt: Long, val code: Code, val changes: Int = 0, val conflicts: Int = 0) {

    enum class Code(val wire: String, val retry: Boolean) {
        OK("ok", false),
        /** The server rejected the app password; no further try until the user signs in again. */
        AUTH("auth", false),
        /** No readable app password on the device. */
        CREDENTIALS("credentials", false),
        /** No permission to write the Android calendar, nor the contacts. */
        PERMISSION("permission", false),
        /** The server's certificate does not match its pin, or TLS failed. */
        CERTIFICATE("certificate", false),
        NETWORK("network", true),
        /** The server is in the local network and Android 17 keeps the app out of it. */
        LOCAL_NETWORK("local_network", false),
        SERVER("server", true),
        ERROR("error", false),
    }

    fun encode(): String = "$VERSION|$finishedAt|${code.wire}|$changes|$conflicts"

    companion object {
        private const val VERSION = "v2"

        /** Reads what [encode] wrote, and the "v1" of earlier versions, which had no conflicts. */
        fun decode(raw: String): SyncOutcome? {
            val parts = raw.split('|')
            val conflicts = when {
                parts.size == 5 && parts[0] == VERSION -> parts[4].toIntOrNull() ?: return null
                parts.size == 4 && parts[0] == "v1" -> 0
                else -> return null
            }
            val finishedAt = parts[1].toLongOrNull() ?: return null
            val code = Code.entries.firstOrNull { it.wire == parts[2] } ?: return null
            val changes = parts[3].toIntOrNull() ?: return null
            return SyncOutcome(finishedAt, code, changes, conflicts)
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.content.Context
import java.net.URLDecoder
import java.net.URLEncoder

/** An address book of a Sanctum account, as the last sync found it, with the user's choice. */
data class AddressBook(
    /** Its address on the server, with a slash at the end; this identifies it. */
    val url: String,
    val displayName: String?,
    /** Whether the user may change its contacts on the server. */
    val writable: Boolean,
    /** Whether its contacts are on the device. */
    val enabled: Boolean,
) {
    /** The last path segment of the URL. */
    val folder: String get() = url.trimEnd('/').substringAfterLast('/').ifEmpty { url }

    val name: String get() = displayName ?: folder

    companion object {
        /**
         * What Nextcloud puts into every account by itself: all users of the server, and "Recently
         * contacted". They are off until the user switches them on.
         */
        private val AUTOMATIC = listOf("z-server-generated--", "z-app-generated--")

        /**
         * The address books after a sync: names and rights from the server, the switch from the
         * device. A new one is on, unless Nextcloud made it by itself; one that is gone goes.
         */
        fun merge(known: List<AddressBook>, remote: List<RemoteAddressBook>): List<AddressBook> {
            val switches = known.associate { it.url to it.enabled }
            return remote.distinctBy { it.url }.map { found ->
                val book = AddressBook(found.url, found.displayName, found.writable, enabled = true)
                book.copy(enabled = switches[found.url] ?: AUTOMATIC.none { book.folder.startsWith(it) })
            }
        }
    }
}

/**
 * The address books of each account with the user's switches. An address book that is off has no
 * trace in the Android contacts, so what the user chose is kept here. Nothing here is secret.
 */
class AddressBookStore(private val store: KeyValueStore) {

    fun list(accountId: String): List<AddressBook> =
        store.get(KEY_BOOKS + accountId)?.lines()?.mapNotNull(::decode).orEmpty()

    fun set(accountId: String, books: List<AddressBook>) =
        store.put(KEY_BOOKS + accountId, books.joinToString("\n", transform = ::encode))

    /** Switches one address book; false when it is not known. */
    fun setEnabled(accountId: String, url: String, enabled: Boolean): Boolean {
        val books = list(accountId)
        if (books.none { it.url == url }) return false
        set(accountId, books.map { if (it.url == url) it.copy(enabled = enabled) else it })
        return true
    }

    /** Forgets an account that was removed. */
    fun forget(accountId: String) = store.remove(KEY_BOOKS + accountId)

    private fun encode(book: AddressBook): String = listOf(
        URLEncoder.encode(book.url, CHARSET),
        flag(book.enabled),
        flag(book.writable),
        URLEncoder.encode(book.displayName.orEmpty(), CHARSET),
    ).joinToString(" ")

    private fun decode(line: String): AddressBook? {
        val parts = line.split(' ')
        if (parts.size != 4) return null
        return AddressBook(
            url = URLDecoder.decode(parts[0], CHARSET),
            displayName = URLDecoder.decode(parts[3], CHARSET).ifEmpty { null },
            writable = parts[2] == flag(true),
            enabled = parts[1] == flag(true),
        )
    }

    private fun flag(value: Boolean): String = if (value) "1" else "0"

    companion object {
        /** Kept out of backups, see `backup_rules.xml` and `data_extraction_rules.xml`. */
        private const val PREFS = "sanctum_address_books"
        private const val KEY_BOOKS = "books:"
        private const val CHARSET = "UTF-8"

        fun forContext(context: Context): AddressBookStore = AddressBookStore(
            SharedPreferencesStore(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)),
        )
    }
}

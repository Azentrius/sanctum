// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.accounts.Account
import android.content.ContentUris
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.RawContacts
import androidx.core.content.contentValuesOf
import at.bitfire.synctools.storage.LocalStorageClient
import at.bitfire.synctools.storage.LocalStorageException
import at.bitfire.synctools.storage.contacts.AddressContract.asSyncAdapter

/**
 * What the user sets for a contact on the device only: favourite, place among the favourites,
 * calls straight to voicemail, and the ringtone.
 *
 * Apps set these for the contact a person sees, which the provider merges from the raw contacts of
 * all accounts. It copies them to the raw contacts, but not to read-only ones, and after a change it
 * works them out again from there. So a favourite would be gone once its contact changes on the server.
 */
internal data class ContactMarks(
    val starred: Int = 0,
    val pinned: Int = 0,
    val voicemail: Int = 0,
    val ringtone: String? = null,
) {
    companion object {
        /** The columns have the same names for contacts and raw contacts. */
        private val COLUMNS = arrayOf(Contacts.STARRED, Contacts.PINNED, Contacts.SEND_TO_VOICEMAIL, Contacts.CUSTOM_RINGTONE)

        private const val MARKED = "(${Contacts.STARRED}!=0 OR ${Contacts.PINNED}!=0 OR " +
            "${Contacts.SEND_TO_VOICEMAIL}!=0 OR ${Contacts.CUSTOM_RINGTONE} IS NOT NULL)"

        /**
         * The address books of DAVx5. Whoever moves from DAVx5 to Sanctum has every contact twice for a
         * while; the marks have to be in Sanctum's as well before DAVx5's go.
         */
        private const val DAVX5 = "at.bitfire.davdroid.address_book"

        /**
         * Copies the marks to the read-only contacts of all address books, also those of other
         * Sanctum accounts: a person may be in several, and one that is left out would bring back a
         * favourite the user has taken away. One run at a time, for the same reason. Before a sync
         * changes any contact.
         */
        @Synchronized
        fun keep(client: LocalStorageClient) {
            val own = client.rows(
                RawContacts.CONTENT_URI,
                arrayOf(RawContacts._ID, RawContacts.CONTACT_ID, RawContacts.ACCOUNT_NAME, *COLUMNS),
                "${RawContacts.ACCOUNT_TYPE}=? AND ${RawContacts.DELETED}=0 AND ${RawContacts.RAW_CONTACT_IS_READ_ONLY}!=0",
                arrayOf(AddressBookAccounts.ACCOUNT_TYPE),
            ) { Own(it.getLong(0), it.getLong(1), it.getString(2), marks(it, 3)) }
            if (own.isEmpty()) return
            val merged = client.rows(Contacts.CONTENT_URI, arrayOf(Contacts._ID, *COLUMNS), MARKED) {
                it.getLong(0) to marks(it, 1)
            }.toMap()
            val others = client.rows(
                RawContacts.CONTENT_URI,
                arrayOf(RawContacts.CONTACT_ID, *COLUMNS),
                "$MARKED AND ${RawContacts.DELETED}=0 AND " +
                    "(${RawContacts.ACCOUNT_TYPE} IS NULL OR ${RawContacts.ACCOUNT_TYPE} NOT IN (?, ?))",
                arrayOf(AddressBookAccounts.ACCOUNT_TYPE, DAVX5),
            ) { it.getLong(0) to marks(it, 1) }.groupBy({ it.first }, { it.second })

            for (contact in own) {
                val wanted = wanted(merged[contact.contactId], others[contact.contactId].orEmpty())
                if (wanted == contact.marks) continue
                client.update(
                    ContentUris.withAppendedId(RawContacts.CONTENT_URI, contact.id)
                        .asSyncAdapter(Account(contact.accountName, AddressBookAccounts.ACCOUNT_TYPE)),
                    contentValuesOf(
                        RawContacts.STARRED to wanted.starred,
                        RawContacts.PINNED to wanted.pinned,
                        RawContacts.SEND_TO_VOICEMAIL to wanted.voicemail,
                        RawContacts.CUSTOM_RINGTONE to wanted.ringtone,
                    ),
                    null,
                    null,
                )
            }
        }

        /**
         * What a raw contact of Sanctum should have when its [merged] contact has these marks. A mark
         * that a raw contact of [others] has stays with that one: a second copy would bring it back
         * after the user has taken it away. Only voicemail takes every raw contact to agree.
         */
        fun wanted(merged: ContactMarks?, others: List<ContactMarks>): ContactMarks {
            if (merged == null) return ContactMarks()
            return ContactMarks(
                starred = if (others.any { it.starred != 0 }) 0 else merged.starred,
                pinned = if (others.any { it.pinned != 0 }) 0 else merged.pinned,
                voicemail = merged.voicemail,
                ringtone = merged.ringtone.takeIf { others.none { it.ringtone != null } },
            )
        }

        private class Own(val id: Long, val contactId: Long, val accountName: String, val marks: ContactMarks)

        private fun marks(row: Cursor, first: Int) =
            ContactMarks(row.getInt(first), row.getInt(first + 1), row.getInt(first + 2), row.getString(first + 3))

        private fun <T> LocalStorageClient.rows(
            uri: Uri,
            columns: Array<String>,
            where: String,
            arguments: Array<String>? = null,
            read: (Cursor) -> T,
        ): List<T> {
            val cursor = query(uri, columns, where, arguments) ?: throw LocalStorageException("No answer about contacts")
            return cursor.use { buildList { while (it.moveToNext()) add(read(it)) } }
        }
    }
}

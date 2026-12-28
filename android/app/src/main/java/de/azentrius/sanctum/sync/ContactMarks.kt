// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.RawContacts
import androidx.core.content.contentValuesOf
import at.bitfire.synctools.storage.contacts.AndroidAddressBook

/**
 * What the user sets for a contact on the device only: favourite, place among the favourites,
 * ringtone, and calls straight to voicemail.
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

        private const val MARKED = "${Contacts.STARRED}!=0 OR ${Contacts.PINNED}!=0 OR " +
            "${Contacts.SEND_TO_VOICEMAIL}!=0 OR ${Contacts.CUSTOM_RINGTONE} IS NOT NULL"

        /** Copies the marks of the merged contacts to the raw contacts of a read-only address book. */
        fun keep(book: AndroidAddressBook) {
            val marked = book.rows(Contacts.CONTENT_URI, arrayOf(Contacts._ID, *COLUMNS), MARKED) { it.getLong(0) to marks(it, 1) }.toMap()
            val writable = if (marked.isEmpty()) {
                emptySet()
            } else {
                book.rows(
                    RawContacts.CONTENT_URI,
                    arrayOf(RawContacts.CONTACT_ID),
                    "${RawContacts.CONTACT_ID} IN (${marked.keys.joinToString()}) AND ${RawContacts.DELETED}=0 AND " +
                        "${RawContacts.RAW_CONTACT_IS_READ_ONLY}=0",
                ) { it.getLong(0) }.toSet()
            }
            val own = book.rows(
                book.rawContactsSyncUri(),
                arrayOf(RawContacts._ID, RawContacts.CONTACT_ID, *COLUMNS),
                "${RawContacts.DELETED}=0 AND ${RawContacts.RAW_CONTACT_IS_READ_ONLY}!=0",
            ) { Triple(it.getLong(0), it.getLong(1), marks(it, 2)) }
            for ((id, contactId, current) in own) {
                val wanted = wanted(marked[contactId], contactId in writable)
                if (wanted == current) continue
                book.client.update(
                    book.rawContactSyncUri(id),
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
         * What the raw contact should have when its contact has [contact]. When the contact also has a
         * [writable] raw contact, that one keeps them: a second copy would bring back a favourite that
         * the user has just taken away. Only voicemail takes every raw contact to agree.
         */
        fun wanted(contact: ContactMarks?, writable: Boolean): ContactMarks = when {
            contact == null -> ContactMarks()
            writable -> ContactMarks(voicemail = contact.voicemail)
            else -> contact
        }

        private fun marks(row: Cursor, first: Int) =
            ContactMarks(row.getInt(first), row.getInt(first + 1), row.getInt(first + 2), row.getString(first + 3))

        private fun <T> AndroidAddressBook.rows(uri: Uri, columns: Array<String>, where: String, read: (Cursor) -> T): List<T> =
            client.query(uri, columns, where)?.use { cursor ->
                buildList { while (cursor.moveToNext()) add(read(cursor)) }
            }.orEmpty()
    }
}

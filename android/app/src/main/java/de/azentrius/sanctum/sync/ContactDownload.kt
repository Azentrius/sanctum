// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.RawContacts
import androidx.core.content.contentValuesOf
import at.bitfire.dav4jvm.ktor.DavAddressBook
import at.bitfire.dav4jvm.ktor.MultiStatusItem
import at.bitfire.dav4jvm.property.carddav.AddressData
import at.bitfire.synctools.mapping.contacts.Contact
import at.bitfire.synctools.mapping.contacts.ContactReader
import at.bitfire.synctools.storage.LocalStorageException
import at.bitfire.synctools.storage.contacts.AddressContract.GroupColumns
import at.bitfire.synctools.storage.contacts.AddressContract.RawContactColumns
import at.bitfire.synctools.storage.contacts.AndroidAddressBook
import at.bitfire.synctools.storage.contacts.AndroidContact
import at.bitfire.synctools.storage.contacts.ContactsBatchOperation
import at.bitfire.synctools.vcard.VCardParser
import io.ktor.client.HttpClient
import io.ktor.http.Url
import kotlinx.coroutines.flow.Flow
import java.io.StringReader
import java.util.logging.Level
import kotlin.coroutines.cancellation.CancellationException
import at.bitfire.dav4jvm.ktor.Response as DavResponse

/**
 * Downloads the contacts of one address book into its Android account ([CollectionDownload]). Each
 * contact goes through DAVx5's synctools; its file name is the source id of the raw contact.
 *
 * The device does not upload contacts yet, so what an app changed or deleted here in spite of the
 * read-only marks is undone first ([prepare]).
 */
@Suppress("DEPRECATION") // AndroidContact: its successor in synctools does not map contacts yet
internal class ContactDownload(
    http: HttpClient,
    private val book: AndroidAddressBook,
    url: Url,
    /** Asks for vCard 4, which keeps more than the vCard 3 the server would convert to. */
    private val vCard4: Boolean,
) : CollectionDownload(http, url) {

    /** Categories that have a group on the device, as far as this run has seen. */
    private val groups = mutableSetOf<String>()

    override fun readSyncState(): String? = book.syncState?.toString(Charsets.UTF_8)

    override fun writeSyncState(state: String?) {
        book.syncState = state?.toByteArray(Charsets.UTF_8)
    }

    override fun multiget(hrefs: List<Url>): Flow<MultiStatusItem> =
        DavAddressBook(http, url).multiget(hrefs, "text/vcard", if (vCard4) "4.0" else null)

    override fun dataOf(response: DavResponse): String? = response[AddressData::class.java]?.card

    /**
     * Undoes what apps did to downloaded contacts and groups. A changed or deleted contact loses its
     * ETag or its row, and a listing of the whole address book then fetches it again. Contacts and
     * groups an app added are left alone; they have no source id.
     */
    override suspend fun prepare() {
        val changedGroups = book.countGroups(CHANGED_GROUP, null) > 0
        val deletedGroups = book.countGroups(DELETED, null) > 0
        val changedContacts = book.countRawContacts("$CHANGED AND $DOWNLOADED", null) > 0
        if (!changedGroups && !deletedGroups && !changedContacts) return

        // First, so that an interrupted sync lists everything next time
        if (deletedGroups || changedContacts) writeSyncState(null)
        val batch = ContactsBatchOperation(book.client)
        book.deleteRawContacts("$DELETED AND $DOWNLOADED", batch = batch)
        // With a deleted group its members are gone too, so nobody knows any more who they were
        book.updateRawContactRows(
            contentValuesOf(RawContactColumns.ETAG to null, RawContacts.DIRTY to 0),
            if (deletedGroups) DOWNLOADED else "$CHANGED AND $DOWNLOADED",
            batch = batch,
        )
        book.deleteGroups(DELETED, batch = batch)
        book.queryGroupRows(where = CHANGED_GROUP).collect { group ->
            book.updateGroups(
                contentValuesOf(Groups.TITLE to group.getAsString(GroupColumns.UID), Groups.DIRTY to 0),
                "${Groups._ID}=?",
                arrayOf(group.getAsLong(Groups._ID).toString()),
                batch,
            )
        }
        batch.commit()
    }

    override fun localItems(): Map<String, LocalItem> {
        // No answer is not an empty address book, or every contact would be added a second time
        val rows = book.client.query(
            book.rawContactsSyncUri(),
            arrayOf(RawContacts._ID, RawContactColumns.FILENAME, RawContactColumns.ETAG),
            "$DOWNLOADED AND ${RawContacts.DELETED}=0",
        ) ?: throw LocalStorageException("No answer about contacts")
        val result = mutableMapOf<String, LocalItem>()
        rows.use { cursor ->
            while (cursor.moveToNext()) {
                result[cursor.getString(1)] = LocalItem(cursor.getLong(0), cursor.getString(2), pending = false)
            }
        }
        return result
    }

    override suspend fun store(name: String, data: String, eTag: String?, response: DavResponse, existingId: Long?): Boolean {
        // A contact that cannot be read is skipped, not the whole sync; it is tried again when it
        // changes on the server
        val contact = try {
            read(data)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // No message: it may quote the contact
            logger.log(Level.WARNING, "Skipping a contact that could not be mapped (${e.javaClass.simpleName})")
            null
        } ?: return false
        contact.categories.forEach(::ensureGroup)

        // The provider works on a photo only after the contact is saved. The ETag goes in last, so a
        // sync that ends in between fetches the contact again.
        val hasPhoto = contact.photo != null
        val firstETag = if (hasPhoto) null else eTag
        val row = if (existingId == null) {
            AndroidContact(book, contact, name, firstETag).also { it.add() }
        } else {
            AndroidContact(
                book,
                contentValuesOf(
                    RawContacts._ID to existingId,
                    RawContactColumns.FILENAME to name,
                    RawContactColumns.ETAG to firstETag,
                ),
            ).also { it.update(contact) }
        }
        if (hasPhoto) row.update(contentValuesOf(RawContactColumns.ETAG to eTag))
        return true
    }

    /**
     * Without a downloader, so a photo that is only a link is not loaded: in a shared address book
     * someone else chose the link, and the device would open it with the user's address.
     */
    private suspend fun read(data: String): Contact? {
        val contact = ContactReader.fromVCard(VCardParser().parse(StringReader(data)) ?: return null)
        // Groups are categories here; a group that is a vCard of its own arrives as a contact
        contact.group = false
        contact.members.clear()
        val categories = contact.categories.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        contact.categories.clear()
        contact.categories.addAll(categories)
        return contact
    }

    /**
     * Makes the group of a category before synctools does, visible from the start: Android hides
     * contacts that are only in hidden groups from car kits and other apps. The title is kept a second
     * time for [prepare].
     */
    private fun ensureGroup(title: String) {
        if (!groups.add(title)) return
        if (book.getGroupOrNull("${Groups.TITLE}=?", arrayOf(title)) != null) return
        book.client.insert(
            book.groupsSyncUri(),
            contentValuesOf(
                Groups.TITLE to title,
                GroupColumns.UID to title,
                Groups.GROUP_VISIBLE to 1,
                Groups.GROUP_IS_READ_ONLY to 1,
            ),
        )
    }

    override fun delete(id: Long) {
        book.client.delete(book.rawContactSyncUri(id))
    }

    override suspend fun finish(changes: Int) {
        if (changes > 0) book.deleteGroupsWithoutMembers()
    }

    private companion object {
        /** The columns have the same names for contacts and groups. */
        const val DELETED = "${RawContacts.DELETED}!=0"
        const val CHANGED = "(${RawContacts.DIRTY}!=0 OR $DELETED)"
        const val DOWNLOADED = "${RawContactColumns.FILENAME} IS NOT NULL"

        /** Changed but not deleted, and made by [ensureGroup]. */
        const val CHANGED_GROUP = "${Groups.DIRTY}!=0 AND ${Groups.DELETED}=0 AND ${GroupColumns.UID} IS NOT NULL"
    }
}

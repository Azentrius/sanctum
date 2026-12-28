// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.Manifest
import android.accounts.Account
import android.content.ContentProviderClient
import android.content.ContentResolver
import android.content.ContentUris
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import android.provider.ContactsContract
import android.provider.ContactsContract.AggregationExceptions
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.RawContacts
import androidx.core.content.contentValuesOf
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.UUID

/**
 * The address books of the native sync against a real Nextcloud (CI job `sync`), on the emulator's
 * Contacts Provider: which address books are on from the start, the first download with photo and
 * groups, a repeated sync without duplicates, changes and deletions on the server, a contact deleted
 * and made again there (which Nextcloud reports as deleted), a sync token the server rejects; what
 * apps change on the device in spite of the read-only marks; favourites and ringtones; an address
 * book renamed, switched off and on and removed on the server, two with the same name, and a Sanctum
 * account that is gone. The calendars and the other contacts on the device stay as they are.
 */
@RunWith(AndroidJUnit4::class)
class ContactsSyncTest {

    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
    )

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val server = TestServer.fromArguments()
    private val accounts = SyncAccounts(context)
    private val addressBookAccounts = AddressBookAccounts(context)
    private val credentials = CredentialStore.forContext(context)
    private val store = AddressBookStore.forContext(context)

    private val run = UUID.randomUUID().toString().take(8)
    private val accountId = "ci-contacts-$run"
    private val account = SanctumAccount(accountId, server.url, server.user)
    private val owner = account.androidAccountName
    private val bookUrl = "${server.addressBookHome}sanctum-ci-$run/"
    private val otherUrl = "${server.addressBookHome}sanctum-ci-other-$run/"
    private val calendarUrl = "${server.calendarHome}sanctum-ci-contacts-$run/"

    /** A contact of the device itself, in no account. */
    private var deviceContact = 0L

    @Before
    fun setUp() {
        deviceContact = insertDeviceContact()
        accounts.ensure(account)
        credentials.put(accountId, server.password)
    }

    @After
    fun tearDown() {
        LocalAddressBooks.remove(context, accountId)
        resolver.delete(ContentUris.withAppendedId(RawContacts.CONTENT_URI, deviceContact), null, null)
        accounts.remove(accountId)
        credentials.remove(accountId)
        store.forget(accountId)
        server.delete(bookUrl)
        server.delete(otherUrl)
        server.delete(calendarUrl)
    }

    @Test
    fun followsTheServer(): Unit = runBlocking {
        server.makeCalendar(calendarUrl, "Sanctum CI contacts", "VEVENT")
        server.putEvent(calendarUrl + "event.ics", EVENT)
        val others = otherContacts()
        // What Nextcloud puts into a new account first, so the counts below are this test's contacts only
        syncOk()
        val calendars = calendarEvents()
        assertTrue("event not on the device", calendars.any { it.startsWith("event.ics") })

        // The user's own address books are on, those Nextcloud makes by itself are listed but off
        val (automatic, own) = store.list(accountId).partition { it.folder.startsWith("z-") }
        assertTrue("no address book of the user", own.isNotEmpty() && own.all { it.enabled })
        assertTrue("no automatic address book", automatic.isNotEmpty())
        assertTrue("an automatic address book is on", automatic.none { it.enabled })
        assertEquals(own.map { it.url }.toSet(), addressBookAccounts.listFor(accountId).map { it.url }.toSet())

        server.makeAddressBook(bookUrl, "Sanctum CI")
        server.putContact(bookUrl + "anna.vcf", card("anna", "Anna Arendt", "TEL;TYPE=CELL:+49 171 1111111", "CATEGORIES:Friends", photo()))
        server.putContact(bookUrl + "ben.vcf", card("ben", "Ben Becker", "EMAIL:ben@example.com", "CATEGORIES:Friends,Work"))
        server.putContact(bookUrl + "cleo.vcf", card("cleo", "Cleo Curie", "NOTE:No group"))

        // First download
        assertSync(changes = 3)
        val initial = mapOf("anna.vcf" to "Anna Arendt", "ben.vcf" to "Ben Becker", "cleo.vcf" to "Cleo Curie")
        assertEquals("Sanctum CI ($owner)", accountOf(bookUrl)?.name)
        assertEquals(initial, contacts(bookUrl))
        assertEquals(listOf("+49 171 1111111"), data(bookUrl, "anna.vcf", Phone.CONTENT_ITEM_TYPE, Phone.NUMBER))
        assertEquals(mapOf("Friends" to setOf("anna.vcf", "ben.vcf"), "Work" to setOf("ben.vcf")), groups(bookUrl))
        assertNotNull("no photo in full size", data(bookUrl, "anna.vcf", Photo.CONTENT_ITEM_TYPE, Photo.PHOTO_FILE_ID).single())
        assertMarkedReadOnly(bookUrl)
        assertVisible(bookUrl)

        // Again without changes: nothing to do, and the same rows as before
        val rows = rowIds(bookUrl)
        assertSync(changes = 0)
        assertEquals(rows, rowIds(bookUrl))

        // Changed, moved out of a group, deleted and new on the server
        server.putContact(bookUrl + "anna.vcf", card("anna", "Anna Adler", "TEL;TYPE=CELL:+49 171 2222222", "CATEGORIES:Friends"))
        server.putContact(bookUrl + "ben.vcf", card("ben", "Ben Becker", "CATEGORIES:Friends"))
        server.delete(bookUrl + "cleo.vcf")
        server.putContact(bookUrl + "dora.vcf", card("dora", "Dora Diaz"))
        assertSync(changes = 4)
        val changed = mapOf("anna.vcf" to "Anna Adler", "ben.vcf" to "Ben Becker", "dora.vcf" to "Dora Diaz")
        assertEquals(changed, contacts(bookUrl))
        assertEquals(rows["anna.vcf"], rowIds(bookUrl)["anna.vcf"])
        assertEquals(listOf("+49 171 2222222"), data(bookUrl, "anna.vcf", Phone.CONTENT_ITEM_TYPE, Phone.NUMBER))
        assertEquals(emptyList<String?>(), data(bookUrl, "anna.vcf", Photo.CONTENT_ITEM_TYPE, Photo.PHOTO_FILE_ID))
        assertEquals(mapOf("Friends" to setOf("anna.vcf", "ben.vcf")), groups(bookUrl))

        // Deleted and made again on the server between two syncs: Nextcloud reports it as deleted,
        // and the device keeps it
        server.delete(bookUrl + "dora.vcf")
        server.putContact(bookUrl + "dora.vcf", card("dora", "Dora Diaz"))
        syncOk()
        assertEquals(changed, contacts(bookUrl))

        // A sync token the server rejects: the whole address book is listed again, nothing doubles
        withProvider { ContactsContract.SyncState.set(it, accountOf(bookUrl), "sync-token:urn:sanctum:invalid".toByteArray()) }
        assertSync(changes = 0)
        assertEquals(changed, contacts(bookUrl))
        assertMarkedReadOnly(bookUrl)

        // Removed on the server, removed on the device
        server.delete(bookUrl)
        assertSync(changes = 0)
        assertNull("address book still on the device", accountOf(bookUrl))
        assertEquals(0, rowCount("Sanctum CI ($owner)"))

        // Everything else is as it was
        assertEquals(calendars, calendarEvents())
        assertEquals(others, otherContacts())
        assertEquals("the device's own contact cannot be changed", 1, changeNumber(deviceContact))
    }

    @Test
    fun undoesWhatAppsChange(): Unit = runBlocking {
        server.makeAddressBook(bookUrl, "Sanctum CI")
        server.putContact(bookUrl + "anna.vcf", card("anna", "Anna Arendt", "TEL:+49 30 1111", "NOTE:From the server", "CATEGORIES:Friends"))
        server.putContact(bookUrl + "ben.vcf", card("ben", "Ben Becker", "CATEGORIES:Friends"))
        syncOk()
        val contacts = contacts(bookUrl)
        val groups = groups(bookUrl)
        assertEquals(2, contacts.size)

        // Contacts apps see that this account takes no changes
        val adapter = ContentResolver.getSyncAdapterTypes()
            .single { it.accountType == AddressBookAccounts.ACCOUNT_TYPE && it.authority == ContactsContract.AUTHORITY }
        assertFalse("the sync adapter offers uploads", adapter.supportsUploading())

        // The provider lets apps change nothing in a contact, but add to it, and delete contacts and groups
        val anna = rowIds(bookUrl).getValue("anna.vcf")
        assertEquals("an app changed a phone number", 0, changeNumber(anna))
        resolver.insert(
            Data.CONTENT_URI,
            contentValuesOf(
                Data.RAW_CONTACT_ID to anna,
                Data.MIMETYPE to Note.CONTENT_ITEM_TYPE,
                Note.NOTE to "From an app",
            ),
        )
        assertEquals("the provider did not mark the change", "1", rawContact(anna, RawContacts.DIRTY))
        resolver.delete(ContentUris.withAppendedId(RawContacts.CONTENT_URI, rowIds(bookUrl).getValue("ben.vcf")), null, null)
        assertEquals(setOf("anna.vcf"), contacts(bookUrl).keys)
        resolver.update(groupUri(bookUrl, "Friends"), contentValuesOf(Groups.TITLE to "Enemies"), null, null)
        syncOk()
        assertEquals(contacts, contacts(bookUrl))
        assertEquals(groups, groups(bookUrl))
        assertEquals(listOf("From the server"), data(bookUrl, "anna.vcf", Note.CONTENT_ITEM_TYPE, Note.NOTE))
        assertMarkedReadOnly(bookUrl)
        assertSync(changes = 0)

        // The group deleted: it comes back with its members
        resolver.delete(groupUri(bookUrl, "Friends"), null, null)
        assertEquals(emptyMap<String, Set<String>>(), groups(bookUrl))
        syncOk()
        assertEquals(groups, groups(bookUrl))
        assertEquals(contacts, contacts(bookUrl))
        assertSync(changes = 0)

        // A contact an app adds in spite of everything is not lost
        val name = checkNotNull(accountOf(bookUrl)).name
        val added = resolver.insert(
            RawContacts.CONTENT_URI,
            contentValuesOf(RawContacts.ACCOUNT_NAME to name, RawContacts.ACCOUNT_TYPE to AddressBookAccounts.ACCOUNT_TYPE),
        )
        assertSync(changes = 0)
        assertEquals("0", rawContact(ContentUris.parseId(checkNotNull(added)), RawContacts.DELETED))
    }

    /** Favourites and ringtones are only on the phone: they stay until the user takes them away. */
    @Test
    fun keepsFavourites(): Unit = runBlocking {
        server.makeAddressBook(bookUrl, "Sanctum CI")
        server.putContact(bookUrl + "anna.vcf", card("anna", "Anna Arendt", "CATEGORIES:Friends"))
        syncOk()
        val anna = rowIds(bookUrl).getValue("anna.vcf")
        val marked = listOf("1", "content://settings/system/ringtone")
        val unmarked = listOf("0", null)
        setMarks(anna, marked)
        assertSync(changes = 0)
        assertEquals(marked, marks(anna))
        assertEquals("1", rawContact(anna, RawContacts.STARRED))

        // Also when the contact changes on the server
        server.putContact(bookUrl + "anna.vcf", card("anna", "Anna Adler", "CATEGORIES:Friends"))
        assertSync(changes = 1)
        assertEquals(marked, marks(anna))
        assertMarkedReadOnly(bookUrl)

        // The same person in two address books: a favourite taken away does not come back
        server.makeAddressBook(otherUrl, "Sanctum CI other")
        server.putContact(otherUrl + "anna.vcf", card("other-anna", "Anna Adler"))
        assertSync(changes = 1)
        merge(anna, rowIds(otherUrl).getValue("anna.vcf"))
        assertSync(changes = 0)
        assertEquals(marked, marks(anna))
        setMarks(anna, unmarked)
        server.putContact(bookUrl + "anna.vcf", card("anna", "Anna Arendt", "CATEGORIES:Friends"))
        assertSync(changes = 1)
        assertEquals(unmarked, marks(anna))

        // Later the person gets a contact that can be changed: the favourite stays, now with that one
        setMarks(anna, marked)
        assertSync(changes = 0)
        merge(anna, deviceContact)
        server.putContact(bookUrl + "anna.vcf", card("anna", "Anna Adler", "CATEGORIES:Friends"))
        assertSync(changes = 1)
        assertEquals(marked, marks(anna))
        assertEquals(marked, marks(deviceContact))
    }

    @Test
    fun followsSwitchesAndNames(): Unit = runBlocking {
        server.makeAddressBook(bookUrl, "Sanctum CI")
        server.putContact(bookUrl + "anna.vcf", card("anna", "Anna Arendt", "CATEGORIES:Friends"))
        server.putContact(bookUrl + "ben.vcf", card("ben", "Ben Becker"))
        syncOk()
        val contacts = contacts(bookUrl)
        val groups = groups(bookUrl)
        val rows = rowIds(bookUrl)
        assertEquals(2, contacts.size)

        // Another name on the server: the contacts move, nothing is downloaded again
        val others = otherContacts()
        server.rename(bookUrl, "Sanctum CI renamed")
        assertSync(changes = 0)
        assertEquals("Sanctum CI renamed ($owner)", accountOf(bookUrl)?.name)
        assertEquals(rows, rowIds(bookUrl))
        assertEquals(contacts, contacts(bookUrl))
        assertEquals(groups, groups(bookUrl))
        assertEquals(0, rowCount("Sanctum CI ($owner)"))
        assertMarkedReadOnly(bookUrl)
        assertVisible(bookUrl)

        // A second one with the same name
        server.makeAddressBook(otherUrl, "Sanctum CI renamed")
        server.putContact(otherUrl + "cleo.vcf", card("cleo", "Cleo Curie", "CATEGORIES:Friends"))
        assertSync(changes = 1)
        assertEquals("Sanctum CI renamed, sanctum-ci-$run ($owner)", accountOf(bookUrl)?.name)
        assertEquals("Sanctum CI renamed, sanctum-ci-other-$run ($owner)", accountOf(otherUrl)?.name)
        assertEquals(rows, rowIds(bookUrl))
        assertEquals(mapOf("cleo.vcf" to "Cleo Curie"), contacts(otherUrl))
        assertEquals(mapOf("Friends" to setOf("cleo.vcf")), groups(otherUrl))

        // Switched off its contacts go and stay away; switched on, they come back
        val name = checkNotNull(accountOf(bookUrl)).name
        assertTrue(store.setEnabled(accountId, bookUrl, false))
        LocalAddressBooks.remove(context, accountId, bookUrl)
        assertNull("address book still on the device", accountOf(bookUrl))
        assertEquals(0, rowCount(name))
        assertSync(changes = 0)
        assertNull("address book back on the device", accountOf(bookUrl))
        assertEquals(1, contacts(otherUrl).size)
        assertTrue(store.setEnabled(accountId, bookUrl, true))
        assertSync(changes = 2)
        assertEquals(contacts, contacts(bookUrl))
        assertEquals(groups, groups(bookUrl))
        assertEquals(others, otherContacts())
    }

    @Test
    fun goesWithTheAccount(): Unit = runBlocking {
        server.makeAddressBook(bookUrl, "Sanctum CI")
        server.putContact(bookUrl + "anna.vcf", card("anna", "Anna Arendt"))
        syncOk()
        assertEquals(1, contacts(bookUrl).size)

        // An address book removed in the Android settings comes back
        assertTrue(addressBookAccounts.remove(checkNotNull(accountOf(bookUrl))))
        assertNull(accountOf(bookUrl))
        assertSync(changes = 1)
        assertEquals(1, contacts(bookUrl).size)

        // As long as the Sanctum account is there, its address books are no orphans
        LocalAddressBooks.removeOrphans(context)
        assertNotNull("address book removed", accountOf(bookUrl))

        // The Sanctum account removed in the Android settings: the clean-up at the start of the app
        accounts.remove(accountId)
        LocalAddressBooks.removeOrphans(context)
        assertEquals(emptyList<AddressBookAccounts.Entry>(), addressBookAccounts.listFor(accountId))
        assertEquals(0, rowCount("Sanctum CI ($owner)"))

        // The same when a background sync comes first
        accounts.ensure(account)
        assertEquals(1, syncOk().let { contacts(bookUrl).size })
        accounts.remove(accountId)
        assertEquals(SyncOutcome.Code.ERROR, sync().code)
        assertEquals(emptyList<AddressBookAccounts.Entry>(), addressBookAccounts.listFor(accountId))
        assertEquals(0, rowCount("Sanctum CI ($owner)"))
    }

    private suspend fun sync(): SyncOutcome = AccountSync(context) { server.trust(this) }.run(accountId)

    private suspend fun syncOk(): SyncOutcome = sync().also { assertEquals(SyncOutcome.Code.OK, it.code) }

    private suspend fun assertSync(changes: Int) = assertEquals(changes, syncOk().changes)

    private fun accountOf(url: String): Account? =
        addressBookAccounts.listFor(accountId).singleOrNull { it.url == url }?.account

    /** Contacts of an address book: file name to display name. */
    private fun contacts(url: String): Map<String, String?> =
        rawContacts(url, RawContacts.DISPLAY_NAME_PRIMARY).associate { (name, value) -> name to value }.toSortedMap()

    private fun rowIds(url: String): Map<String, Long> =
        rawContacts(url, RawContacts._ID).associate { (name, id) -> name to id!!.toLong() }

    /** File name and one column of each contact in an address book; fails when a name is there twice. */
    private fun rawContacts(url: String, column: String): List<Pair<String, String?>> {
        val account = accountOf(url) ?: return emptyList()
        val rows = query(
            RawContacts.CONTENT_URI,
            arrayOf(RawContacts.SOURCE_ID, column),
            "$OF_ACCOUNT AND ${RawContacts.DELETED}=0 AND ${RawContacts.SOURCE_ID} IS NOT NULL",
            arrayOf(account.name, account.type),
        ).map { it[0]!! to it[1] }
        assertEquals("a contact twice", rows.size, rows.map { it.first }.toSet().size)
        return rows
    }

    private fun rawContact(id: Long, column: String): String? =
        query(ContentUris.withAppendedId(RawContacts.CONTENT_URI, id), arrayOf(column), null, null).singleOrNull()?.get(0)

    /** The contact a person sees, which the provider merges from raw contacts. */
    private fun mergedContact(rawContactId: Long): Uri =
        ContentUris.withAppendedId(Contacts.CONTENT_URI, checkNotNull(rawContact(rawContactId, RawContacts.CONTACT_ID)).toLong())

    /** As the contacts app does it: favourite and ringtone. */
    private fun setMarks(rawContactId: Long, marks: List<String?>) {
        val values = contentValuesOf(Contacts.STARRED to marks[0], Contacts.CUSTOM_RINGTONE to marks[1])
        assertEquals(1, resolver.update(mergedContact(rawContactId), values, null, null))
        assertEquals(marks, marks(rawContactId))
    }

    /** Makes one person of two raw contacts, as the user can in the contacts app. */
    private fun merge(first: Long, second: Long) {
        resolver.update(
            AggregationExceptions.CONTENT_URI,
            contentValuesOf(
                AggregationExceptions.TYPE to AggregationExceptions.TYPE_KEEP_TOGETHER,
                AggregationExceptions.RAW_CONTACT_ID1 to first,
                AggregationExceptions.RAW_CONTACT_ID2 to second,
            ),
            null,
            null,
        )
        assertEquals("not merged", mergedContact(first), mergedContact(second))
    }

    private fun marks(rawContactId: Long): List<String?> =
        query(mergedContact(rawContactId), arrayOf(Contacts.STARRED, Contacts.CUSTOM_RINGTONE), null, null).single()

    /** Rows of raw contacts and groups under an account name, also deleted ones. */
    private fun rowCount(accountName: String): Int {
        val arguments = arrayOf(accountName, AddressBookAccounts.ACCOUNT_TYPE)
        return query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID), OF_ACCOUNT, arguments).size +
            query(Groups.CONTENT_URI, arrayOf(Groups._ID), OF_ACCOUNT, arguments).size
    }

    /** One column of the data rows of a type, for one contact. */
    private fun data(url: String, name: String, mimeType: String, column: String): List<String?> =
        query(
            Data.CONTENT_URI,
            arrayOf(column),
            "${Data.RAW_CONTACT_ID}=? AND ${Data.MIMETYPE}=?",
            arrayOf(rowIds(url).getValue(name).toString(), mimeType),
        ).map { it[0] }

    /** Groups of an address book: title to the file names of the members. */
    private fun groups(url: String): Map<String, Set<String>> {
        val names = rowIds(url).entries.associate { it.value to it.key }
        return groupRows(url).associate { (id, title) ->
            val members = query(
                Data.CONTENT_URI,
                arrayOf(Data.RAW_CONTACT_ID),
                "${Data.MIMETYPE}=? AND ${GroupMembership.GROUP_ROW_ID}=?",
                arrayOf(GroupMembership.CONTENT_ITEM_TYPE, id),
            )
            title to members.map { names.getValue(it[0]!!.toLong()) }.toSet()
        }.toSortedMap()
    }

    private fun groupUri(url: String, title: String): Uri =
        ContentUris.withAppendedId(Groups.CONTENT_URI, groupRows(url).single { it.second == title }.first.toLong())

    private fun groupRows(url: String): List<Pair<String, String>> {
        val account = checkNotNull(accountOf(url))
        return query(
            Groups.CONTENT_URI,
            arrayOf(Groups._ID, Groups.TITLE),
            "$OF_ACCOUNT AND ${Groups.DELETED}=0",
            arrayOf(account.name, account.type),
        ).map { it[0]!! to it[1]!! }
    }

    /** The mark can only be asked for in the selection: the provider does not return its column. */
    private fun assertMarkedReadOnly(url: String) {
        val account = checkNotNull(accountOf(url))
        val arguments = arrayOf(account.name, account.type)
        val marked = "$OF_ACCOUNT AND ${RawContacts.RAW_CONTACT_IS_READ_ONLY}=1 AND ${RawContacts.DIRTY}=0"
        val contacts = query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID), OF_ACCOUNT, arguments)
        assertTrue("no contacts", contacts.isNotEmpty())
        assertEquals(contacts, query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID), marked, arguments))
        val groups = query(Groups.CONTENT_URI, arrayOf(Groups.GROUP_IS_READ_ONLY, Groups.DIRTY), OF_ACCOUNT, arguments)
        assertTrue("groups $groups", groups.isNotEmpty() && groups.all { it == listOf("1", "0") })
    }

    /** Contacts with and without a group show in every app. */
    private fun assertVisible(url: String) {
        val account = checkNotNull(accountOf(url))
        val hidden = query(
            Groups.CONTENT_URI,
            arrayOf(Groups.TITLE),
            "$OF_ACCOUNT AND ${Groups.GROUP_VISIBLE}=0",
            arrayOf(account.name, account.type),
        )
        assertEquals(emptyList<List<String?>>(), hidden)
        val settings = query(
            ContactsContract.Settings.CONTENT_URI,
            arrayOf(ContactsContract.Settings.UNGROUPED_VISIBLE),
            "${ContactsContract.Settings.ACCOUNT_NAME}=? AND ${ContactsContract.Settings.ACCOUNT_TYPE}=?",
            arrayOf(account.name, account.type),
        )
        assertEquals(listOf(listOf<String?>("1")), settings)
    }

    private fun insertDeviceContact(): Long {
        val noAccount = contentValuesOf(RawContacts.ACCOUNT_NAME to null, RawContacts.ACCOUNT_TYPE to null)
        val id = ContentUris.parseId(checkNotNull(resolver.insert(RawContacts.CONTENT_URI, noAccount)))
        resolver.insert(
            Data.CONTENT_URI,
            contentValuesOf(
                Data.RAW_CONTACT_ID to id,
                Data.MIMETYPE to Phone.CONTENT_ITEM_TYPE,
                Phone.NUMBER to "+49 30 2222",
            ),
        )
        return id
    }

    /** As an app does it that edits a contact; returns how many numbers the provider let it change. */
    private fun changeNumber(rawContactId: Long): Int = resolver.update(
        Data.CONTENT_URI,
        contentValuesOf(Phone.NUMBER to "+49 30 3333"),
        "${Data.RAW_CONTACT_ID}=? AND ${Data.MIMETYPE}=?",
        arrayOf(rawContactId.toString(), Phone.CONTENT_ITEM_TYPE),
    )

    /** Contacts outside Sanctum's address books with their data; the versions count every change. */
    private fun otherContacts(): List<List<String?>> {
        val others = query(
            RawContacts.CONTENT_URI,
            arrayOf(RawContacts._ID, RawContacts.VERSION, RawContacts.DIRTY, RawContacts.DELETED),
            "${RawContacts.ACCOUNT_TYPE} IS NULL OR ${RawContacts.ACCOUNT_TYPE}!=?",
            arrayOf(AddressBookAccounts.ACCOUNT_TYPE),
        )
        assertTrue("no contact of the device", others.any { it[0] == "$deviceContact" })
        return others + others.flatMap { contact ->
            query(
                Data.CONTENT_URI,
                arrayOf(Data._ID, Data.DATA_VERSION, Data.DATA1),
                "${Data.RAW_CONTACT_ID}=?",
                arrayOf(contact[0]!!),
            )
        }
    }

    /** The events of all calendars of the account, as file name and row. */
    private fun calendarEvents(): Set<String> {
        val account = checkNotNull(accounts.find(accountId))
        return query(
            Events.CONTENT_URI,
            arrayOf(Events._SYNC_ID, Events._ID, Events.TITLE, Events.DIRTY),
            "${CalendarContract.Calendars.ACCOUNT_NAME}=? AND ${CalendarContract.Calendars.ACCOUNT_TYPE}=? AND ${Events.DELETED}=0",
            arrayOf(account.name, account.type),
        ).map { it.joinToString(" ") }.toSet()
    }

    private fun query(uri: Uri, columns: Array<String>, where: String?, arguments: Array<String>?): List<List<String?>> {
        val rows = mutableListOf<List<String?>>()
        checkNotNull(resolver.query(uri, columns, where, arguments, null)).use { cursor ->
            while (cursor.moveToNext()) rows += columns.indices.map { cursor.getString(it) }
        }
        return rows
    }

    private fun withProvider(block: (ContentProviderClient) -> Unit) {
        checkNotNull(ContactsAccess.client(context)).use(block)
    }

    private fun card(uid: String, name: String, vararg lines: String): String {
        val (given, family) = name.split(' ')
        return (
            listOf("BEGIN:VCARD", "VERSION:3.0", "UID:sanctum-ci-$uid", "FN:$name", "N:$family;$given;;;") +
                lines + "END:VCARD"
            ).joinToString("\r\n", postfix = "\r\n")
    }

    /** Larger than a thumbnail, so the provider keeps a file in full size. */
    private fun photo(): String {
        val bitmap = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(201, 162, 39)) }
        val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        return "PHOTO;ENCODING=b;TYPE=JPEG:" + Base64.getEncoder().encodeToString(bytes)
    }

    private companion object {
        const val OF_ACCOUNT = "${RawContacts.ACCOUNT_NAME}=? AND ${RawContacts.ACCOUNT_TYPE}=?"

        val EVENT = listOf(
            "BEGIN:VCALENDAR",
            "VERSION:2.0",
            "PRODID:-//Azentrius//Sanctum CI//EN",
            "BEGIN:VEVENT",
            "UID:sanctum-ci-contacts-event",
            "DTSTAMP:20261101T000000Z",
            "DTSTART:20261110T090000Z",
            "DTEND:20261110T100000Z",
            "SUMMARY:Untouched",
            "END:VEVENT",
            "END:VCALENDAR",
        ).joinToString("\r\n", postfix = "\r\n")
    }
}

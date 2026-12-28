// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.Manifest
import android.provider.CalendarContract
import android.provider.ContactsContract.RawContacts
import androidx.core.content.contentValuesOf
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.getcapacitor.Bridge
import com.getcapacitor.JSObject
import de.azentrius.sanctum.LocalNetwork
import de.azentrius.sanctum.MainActivity
import de.azentrius.sanctum.RecordedCall
import de.azentrius.sanctum.WAIT_MS
import de.azentrius.sanctum.waitUntil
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
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/** The app has to load its page first. */
private const val START_MS = 60_000

/**
 * The calls of the plugins SanctumSync and LocalNetwork that may wait (CI job `sync`), sent through
 * the bridge of the running app as the page sends them. While a sync waits for a server that does not
 * answer, switching a calendar waits for the sync, but no other native call does. Removing the account
 * ends the sync. The calls keep their order, and each gets exactly one answer. The calls for address
 * books answer the same way.
 */
@RunWith(AndroidJUnit4::class)
class WaitingCallsTest {

    @get:Rule
    val access: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.WRITE_CALENDAR,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
    )

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val accounts = SyncAccounts(context)
    private val credentials = CredentialStore.forContext(context)
    private val settings = SyncSettings.forContext(context)
    private val addressBooks = AddressBookStore.forContext(context)

    private val run = UUID.randomUUID().toString().take(8)
    private val strayId = "ci-stray-$run"
    private val accountId = "ci-waiting-$run"
    private val nextAccountId = "ci-next-$run"

    /** Takes connections and never answers. */
    private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1")).apply { soTimeout = WAIT_MS }
    private val account = SanctumAccount(accountId, "https://127.0.0.1:${server.localPort}", "waiting-$run")

    private val syncThread = Executors.newSingleThreadExecutor()
    private lateinit var app: ActivityScenario<MainActivity>
    private lateinit var bridge: Bridge
    private var calendarId = 0L

    @Before
    fun setUp() {
        // On its start the app removes the Android accounts it does not know. Once this one is gone,
        // the account of the test is safe.
        accounts.ensure(SanctumAccount(strayId, "https://stray.invalid", "stray-$run"))
        app = ActivityScenario.launch(MainActivity::class.java)
        app.onActivity { bridge = it.getBridge() }
        waitUntil("the app removes an account it does not know", START_MS) { accounts.find(strayId) == null }

        accounts.ensure(account)
        credentials.put(accountId, "password")
        settings.setEnabled(accountId, true)
        calendarId = withCalendars { calendars ->
            calendars.update(listOf(RemoteCalendar("${account.serverUrl}/calendar/", "Waiting", null, writable = true))).single().id
        }
    }

    @After
    fun tearDown() {
        for (id in listOf(strayId, accountId, nextAccountId)) {
            settings.setEnabled(id, false)
            SyncScheduler(context).cancel(id)
            AccountSync.stop(id)
            LocalAddressBooks.remove(context, id)
            addressBooks.forget(id)
            accounts.remove(id)
            credentials.remove(id)
            settings.forget(id)
        }
        server.close()
        syncThread.shutdownNow()
        app.close()
    }

    @Test
    fun switchesWaitForTheSyncAndKeepTheirOrder() {
        val sync = startSync()
        val connection = server.accept()

        val off = switch(enabled = false)
        val on = switch(enabled = true)
        assertOtherCallsAreAnswered()
        assertFalse("switched off during the sync", off.isAnswered)
        assertFalse("switched on during the sync", on.isAnswered)

        // The sync fails, and the switches follow
        server.close()
        connection.close()
        assertNotNull("the sync did not end by itself", sync.get(WAIT_MS.toLong(), TimeUnit.MILLISECONDS))
        assertNull(off.onlyAnswer().error)
        assertNull(on.onlyAnswer().error)
        assertTrue("switched in the wrong order", withCalendars { it.list().single().syncEnabled })
    }

    @Test
    fun removingAnAccountStopsItsSync() {
        val sync = startSync()
        val connection = server.accept()

        // One right after the other: a switch, the removal, and the user signs in again
        val off = switch(enabled = false)
        val removal = call("SanctumSync", "removeAccount", JSObject().put("accountId", accountId))
        val signIn = call(
            "SanctumSync",
            "registerAccount",
            JSObject()
                .put("accountId", nextAccountId)
                .put("serverUrl", account.serverUrl)
                .put("username", account.username)
                .put("appPassword", "password"),
        )
        assertOtherCallsAreAnswered()

        assertNull("the switch came after the removal", off.onlyAnswer().error)
        assertEquals(true, removal.onlyAnswer().data?.getBoolean("removed"))
        assertEquals(account.androidAccountName, signIn.onlyAnswer().data?.getString("name"))
        assertNull("the sync was not stopped", sync.get(WAIT_MS.toLong(), TimeUnit.MILLISECONDS))
        connection.close()

        assertFalse(AccountSync.isActive(accountId))
        assertNull("the account is still there", accounts.find(accountId))
        assertFalse(credentials.has(accountId))
        assertFalse(settings.isEnabled(accountId))
        assertNotNull("not signed in again", accounts.find(nextAccountId))
        assertTrue(credentials.has(nextAccountId))
        assertTrue(settings.isEnabled(nextAccountId))
    }

    @Test
    fun answersEveryRefusalOnce() {
        // Should Android start a sync, it ends at once
        server.close()
        val now = System.currentTimeMillis()
        DeviceEvents(context).create(calendarId, EventFields("Not uploaded", null, now, now + 3_600_000L, false, "UTC"))
        assertEquals("PENDING_CHANGES", switch(enabled = false).onlyAnswer().code)
        assertNull(switch(enabled = false, discardChanges = true).onlyAnswer().error)
        assertFalse("still switched on", withCalendars { it.list().single().syncEnabled })

        assertEquals("NOT_FOUND", switch(enabled = false, calendar = -1L).onlyAnswer().code)
        val unknown = call("SanctumSync", "removeAccount", JSObject().put("accountId", "ci-unknown-$run"))
        assertEquals(false, unknown.onlyAnswer().data?.getBoolean("removed"))

        assertNotNull(call("LocalNetwork", "check", JSObject()).onlyAnswer().error)
        val check = call("LocalNetwork", "check", JSObject().put("url", account.serverUrl)).onlyAnswer()
        assertEquals(LocalNetwork.blocks(context, account.serverUrl), check.data?.getBoolean("blocked"))
    }

    @Test
    fun switchesAnAddressBook() {
        // Should a sync start, it ends at once
        server.close()
        val url = "${account.serverUrl}/contacts/"
        addressBooks.set(accountId, listOf(AddressBook(url, "Waiting", writable = true, enabled = true)))
        checkNotNull(ContactsAccess.client(context)).use { client ->
            LocalAddressBooks(context, accountId, client).update(addressBooks.list(accountId), account.androidAccountName)
        }
        val accountNames = { AddressBookAccounts(context).listFor(accountId).map { it.account.name } }
        assertEquals(listOf("Waiting (${account.androidAccountName})"), accountNames())

        val access = call("SanctumSync", "requestContactsAccess", JSObject()).onlyAnswer()
        assertEquals(true, access.data?.getBoolean("granted"))
        val overview = checkNotNull(call("SanctumSync", "getSyncOverview", JSObject()).onlyAnswer().data)
        assertEquals("granted", overview.getString("contactsAccess"))
        val listed = overview.getJSONArray("accounts")
        val state = (0 until listed.length()).map { listed.getJSONObject(it) }.single { it.getString("accountId") == accountId }
        val book = state.getJSONArray("addressBooks").getJSONObject(0)
        assertEquals(listOf(url, "Waiting", true), listOf(book.get("url"), book.get("name"), book.get("syncEnabled")))

        assertEquals("INVALID_ARGUMENT", call("SanctumSync", "setAddressBookSync", JSObject()).onlyAnswer().code)
        assertEquals("NOT_FOUND", switchAddressBook("$url-", enabled = false).onlyAnswer().code)
        // A contact an app added is nowhere else: it does not go without a word
        context.contentResolver.insert(
            RawContacts.CONTENT_URI,
            contentValuesOf(
                RawContacts.ACCOUNT_NAME to accountNames().single(),
                RawContacts.ACCOUNT_TYPE to AddressBookAccounts.ACCOUNT_TYPE,
            ),
        )
        assertEquals("PENDING_CHANGES", switchAddressBook(url, enabled = false).onlyAnswer().code)
        assertTrue("switched off", addressBooks.list(accountId).single().enabled)
        assertEquals(1, accountNames().size)
        assertNull(switchAddressBook(url, enabled = false, discardChanges = true).onlyAnswer().error)
        assertEquals(emptyList<String>(), accountNames())
        assertFalse("still switched on", addressBooks.list(accountId).single().enabled)
        assertNull(switchAddressBook(url, enabled = true).onlyAnswer().error)
        assertTrue("still switched off", addressBooks.list(accountId).single().enabled)

        val removal = call("SanctumSync", "removeAccount", JSObject().put("accountId", accountId)).onlyAnswer()
        assertEquals(true, removal.data?.getBoolean("removed"))
        assertEquals(emptyList<AddressBook>(), addressBooks.list(accountId))
    }

    private fun switchAddressBook(url: String, enabled: Boolean, discardChanges: Boolean = false): RecordedCall = call(
        "SanctumSync",
        "setAddressBookSync",
        JSObject().put("accountId", accountId).put("url", url).put("enabled", enabled).put("discardChanges", discardChanges),
    )

    /** Runs a sync the way the sync adapter does; the scheduled job is not involved. */
    private fun startSync(): Future<SyncOutcome?> =
        syncThread.submit(Callable { runBlocking { AccountSync.runIfEnabled(context, accountId, manual = true) } })

    private fun assertOtherCallsAreAnswered() {
        assertNotNull(call("DistributionFlavor", "getFlavor", JSObject()).onlyAnswer().data)
        val overview = call("SanctumSync", "getSyncOverview", JSObject()).onlyAnswer()
        assertNotNull("the overview failed: ${overview.error}", overview.data)
    }

    private fun switch(enabled: Boolean, discardChanges: Boolean = false, calendar: Long = calendarId): RecordedCall =
        call(
            "SanctumSync",
            "setCalendarSync",
            JSObject()
                .put("accountId", accountId)
                .put("calendarId", calendar)
                .put("enabled", enabled)
                .put("discardChanges", discardChanges),
        )

    private fun call(plugin: String, method: String, data: JSObject): RecordedCall =
        RecordedCall(plugin, method, data).also { bridge.callPluginMethod(plugin, method, it) }

    private fun <T> withCalendars(block: (LocalCalendars) -> T): T {
        val androidAccount = checkNotNull(accounts.find(accountId)) { "no Android account" }
        val client = checkNotNull(context.contentResolver.acquireContentProviderClient(CalendarContract.AUTHORITY))
        return try {
            block(LocalCalendars(androidAccount, client))
        } finally {
            client.close()
        }
    }
}

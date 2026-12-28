// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.Manifest
import android.accounts.Account
import android.content.ContentProviderClient
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import at.bitfire.dav4jvm.ktor.exception.DavException
import at.bitfire.dav4jvm.ktor.exception.HttpException
import at.bitfire.dav4jvm.ktor.exception.UnauthorizedException
import at.bitfire.synctools.storage.LocalStorageClient
import de.azentrius.sanctum.CertPinStore
import de.azentrius.sanctum.LocalNetwork
import io.ktor.client.HttpClient
import io.ktor.http.Url
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Level
import java.util.logging.Logger
import javax.net.ssl.SSLException
import kotlin.coroutines.cancellation.CancellationException

/**
 * One sync of one Sanctum account: its calendars from the server, then for every calendar that
 * syncs the changes made on the device up and the changes on the server down; after that its
 * address books, from the server only. Each half needs its own permission and runs without the other.
 * A run that only uploads leaves the address books out: nothing of them goes to the server yet.
 * Returns how it ended instead of throwing; the caller stores the outcome.
 */
internal class AccountSync(
    private val context: Context,
    /** Changes to the HTTP client; the instrumented tests trust their test server's certificate here. */
    private val configureHttp: OkHttpClient.Builder.() -> Unit = {},
) {

    private val logger = Logger.getLogger(javaClass.name)

    suspend fun run(accountId: String, onlyUpload: Boolean = false): SyncOutcome {
        val accounts = SyncAccounts(context)
        val androidAccount = accounts.find(accountId)
        if (androidAccount == null) {
            // Removed in the Android settings; its calendars went with it, its address books did not
            LocalAddressBooks.remove(context, accountId)
            return outcome(SyncOutcome.Code.ERROR)
        }
        val account = accounts.read(androidAccount) ?: return outcome(SyncOutcome.Code.ERROR)
        val appPassword = CredentialStore.forContext(context).get(accountId)
            ?: return outcome(SyncOutcome.Code.CREDENTIALS)

        val calendars = hasCalendarPermission(context)
        val contacts = !onlyUpload && ContactsAccess.isGranted(context)
        if (!calendars && !contacts) return outcome(SyncOutcome.Code.PERMISSION)

        val version = appVersion()
        return try {
            SyncHttp.client(account, appPassword, "Sanctum/$version (Android)", configureHttp).use { http ->
                val parts = buildList<suspend () -> Changes> {
                    if (calendars) add { syncCalendars(http, androidAccount, account, version) }
                    if (contacts) add { syncAddressBooks(http, androidAccount, account) }
                }
                runParts(account, parts)
            }
        } catch (e: Exception) {
            outcome(failureOf(account, e))
        }
    }

    /**
     * Runs the parts one after the other. An error in one does not hold up the next, unless that would
     * fail the same way; the first error is the outcome of the sync.
     */
    private suspend fun runParts(account: SanctumAccount, parts: List<suspend () -> Changes>): SyncOutcome {
        var changes = Changes()
        var failure: SyncOutcome.Code? = null
        for (part in parts) {
            try {
                changes += part()
            } catch (e: Exception) {
                val code = failureOf(account, e)
                if (failure == null) failure = code
                if (code in SERVER_OUT_OF_REACH) break
            }
        }
        return outcome(failure ?: SyncOutcome.Code.OK, changes.items, changes.conflicts)
    }

    /** What to report for an exception; throws when the sync was stopped. */
    private suspend fun failureOf(account: SanctumAccount, error: Exception): SyncOutcome.Code {
        if (error is CancellationException) throw error
        // A sync that was stopped may end with an error of its connection
        currentCoroutineContext().ensureActive()
        val code = when {
            LocalNetwork.causes(context, account.serverUrl, error) -> SyncOutcome.Code.LOCAL_NETWORK
            else -> codeOf(error)
        }
        // No message: it may name the server or the account
        logger.log(Level.WARNING, "Sync failed: ${code.wire} (${error.javaClass.simpleName})")
        return code
    }

    private suspend fun syncCalendars(
        http: HttpClient,
        androidAccount: Account,
        account: SanctumAccount,
        version: String,
    ): Changes = withProvider(CalendarContract.AUTHORITY) { client ->
        val calendars = LocalCalendars(androidAccount, client)
        val remote = CalendarDiscovery(http).discover(account)
        var changes = Changes()
        for (local in calendars.update(remote).filter { it.syncEnabled }) {
            val calendar = calendars.provider.getCalendar(local.id) ?: continue
            val upload = CalendarUpload(
                http = http,
                calendar = calendar,
                url = Url(local.url),
                accountName = androidAccount.name,
                prodId = "-//Azentrius//Sanctum $version//EN",
                copyLabel = copyLabel(),
            ).run()
            changes += Changes(upload.uploaded, upload.conflicts)
            changes += Changes(CalendarDownload(http, calendar, Url(local.url)).run())
        }
        changes
    }

    private suspend fun syncAddressBooks(http: HttpClient, androidAccount: Account, account: SanctumAccount): Changes =
        withProvider(ContactsContract.AUTHORITY) { client ->
            val store = AddressBookStore.forContext(context)
            val remote = AddressBookDiscovery(http).discover(account)
            val books = AddressBook.merge(store.list(account.accountId), remote)
            store.set(account.accountId, books)
            val storage = LocalStorageClient(client)
            ContactMarks.keep(storage)
            val local = LocalAddressBooks(context, account.accountId, client).update(books, androidAccount.name)
            var changes = Changes()
            for (found in remote) {
                val book = local[found.url] ?: continue
                changes += Changes(ContactDownload(http, book, Url(found.url), found.vCard4).run())
            }
            // A new contact may belong to a person who has a favourite in another account
            if (changes.items > 0) ContactMarks.keep(storage)
            changes
        }

    private suspend fun <T> withProvider(authority: String, block: suspend (ContentProviderClient) -> T): T {
        val client = context.contentResolver.acquireContentProviderClient(authority)
            ?: throw SyncFailure(SyncOutcome.Code.ERROR, "no provider")
        return try {
            block(client)
        } finally {
            client.close()
        }
    }

    /** What a part of a sync did: items added, changed or removed, and conflicts that left a copy. */
    private data class Changes(val items: Int = 0, val conflicts: Int = 0) {
        operator fun plus(other: Changes) = Changes(items + other.items, conflicts + other.conflicts)
    }

    private fun outcome(code: SyncOutcome.Code, changes: Int = 0, conflicts: Int = 0) =
        SyncOutcome(System.currentTimeMillis(), code, changes, conflicts)

    private fun appVersion(): String {
        val version = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        return version ?: "unknown"
    }

    /** Goes into the title of a conflict copy, which every calendar app shows; German or English. */
    private fun copyLabel(): String = if (Locale.getDefault().language == "de") "Kopie" else "copy"

    companion object {
        /** After these the next part would fail the same way, or feed the brute-force protection. */
        private val SERVER_OUT_OF_REACH = setOf(
            SyncOutcome.Code.AUTH,
            SyncOutcome.Code.CERTIFICATE,
            SyncOutcome.Code.NETWORK,
            SyncOutcome.Code.LOCAL_NETWORK,
        )

        /** One sync per account at a time: periodic runs, "sync now" and switches wait for each other. */
        private val locks = ConcurrentHashMap<String, Mutex>()

        /** The syncs that run right now in this process, by account, also outside WorkManager. */
        private val active = ConcurrentHashMap<String, Job>()

        /** Waits for a running sync of the account; who waits first goes first. */
        suspend fun <T> withAccountLock(accountId: String, block: suspend () -> T): T =
            locks.getOrPut(accountId) { Mutex() }.withLock { block() }

        fun isActive(accountId: String): Boolean = active.containsKey(accountId)

        /**
         * Stops the running sync of an account, also while it waits for the server. It holds the
         * lock of the account until it has ended. Switch the sync of the account off before, or a
         * sync that is just starting may be missed.
         */
        fun stop(accountId: String) {
            active[accountId]?.cancel()
        }

        /**
         * Syncs an account if its sync is switched on, and stores how it ended. Returns null when
         * it did not run or was stopped. Shared by the background job and the sync adapter.
         *
         * A rejected app password stays rejected until the user signs in again (which clears the
         * outcome); trying on every run would only feed the server's brute-force protection, so
         * only a sync the user asked for tries again.
         */
        suspend fun runIfEnabled(
            context: Context,
            accountId: String,
            manual: Boolean,
            onlyUpload: Boolean = false,
        ): SyncOutcome? {
            val settings = SyncSettings.forContext(context)
            if (!settings.isEnabled(accountId)) return null
            if (!manual && settings.lastOutcome(accountId)?.code == SyncOutcome.Code.AUTH) return null
            return withAccountLock(accountId) {
                stoppable(accountId) {
                    if (settings.isEnabled(accountId)) {
                        SyncAccounts(context).find(accountId)?.let { SyncFramework.enableUploads(it) }
                        AccountSync(context).run(accountId, onlyUpload).also { settings.setLastOutcome(accountId, it) }
                    } else {
                        // Switched off while waiting for the lock
                        null
                    }
                }
            }
        }

        /** Runs a sync that [stop] can end; null when it did. */
        private suspend fun stoppable(accountId: String, sync: suspend () -> SyncOutcome?): SyncOutcome? =
            coroutineScope {
                // Known to stop() before it looks whether the account still syncs
                val job = async(start = CoroutineStart.LAZY) { sync() }
                active[accountId] = job
                job.invokeOnCompletion { active.remove(accountId, job) }
                try {
                    job.await()
                } catch (_: CancellationException) {
                    // Not stop(), but the background job or the sync adapter itself was cancelled
                    ensureActive()
                    null
                }
            }

        /** Whether a calendar of the account that syncs has a change the server does not have yet. */
        fun hasLocalChanges(context: Context, accountId: String): Boolean {
            if (!hasCalendarPermission(context)) return false
            val account = SyncAccounts(context).find(accountId) ?: return false
            val client = context.contentResolver.acquireContentProviderClient(CalendarContract.AUTHORITY) ?: return false
            return try {
                LocalCalendars(account, client).pendingChanges() > 0
            } finally {
                client.close()
            }
        }

        fun hasCalendarPermission(context: Context): Boolean =
            listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR).all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }

        internal fun codeOf(error: Throwable): SyncOutcome.Code = when {
            error is UnauthorizedException -> SyncOutcome.Code.AUTH
            CertPinStore.isPinMismatch(error) || error is SSLException -> SyncOutcome.Code.CERTIFICATE
            error is SyncFailure -> error.code
            error is HttpException && error.statusCode >= 500 -> SyncOutcome.Code.SERVER
            error is DavException -> SyncOutcome.Code.SERVER
            error is SecurityException -> SyncOutcome.Code.PERMISSION
            error is IOException -> SyncOutcome.Code.NETWORK
            else -> SyncOutcome.Code.ERROR
        }
    }
}

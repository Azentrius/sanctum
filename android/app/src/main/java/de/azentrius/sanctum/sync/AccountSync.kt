// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import at.bitfire.dav4jvm.ktor.exception.DavException
import at.bitfire.dav4jvm.ktor.exception.HttpException
import at.bitfire.dav4jvm.ktor.exception.UnauthorizedException
import de.azentrius.sanctum.CertPinStore
import de.azentrius.sanctum.LocalNetwork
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
 * syncs the changes made on the device up and the changes on the server down. Returns how it ended
 * instead of throwing; the caller stores the outcome.
 */
internal class AccountSync(
    private val context: Context,
    /** Changes to the HTTP client; the instrumented tests trust their test server's certificate here. */
    private val configureHttp: OkHttpClient.Builder.() -> Unit = {},
) {

    private val logger = Logger.getLogger(javaClass.name)

    suspend fun run(accountId: String): SyncOutcome {
        val accounts = SyncAccounts(context)
        val androidAccount = accounts.find(accountId) ?: return outcome(SyncOutcome.Code.ERROR)
        val account = accounts.read(androidAccount) ?: return outcome(SyncOutcome.Code.ERROR)
        val appPassword = CredentialStore.forContext(context).get(accountId)
            ?: return outcome(SyncOutcome.Code.CREDENTIALS)
        if (!hasCalendarPermission(context)) return outcome(SyncOutcome.Code.PERMISSION)
        val client = context.contentResolver.acquireContentProviderClient(CalendarContract.AUTHORITY)
            ?: return outcome(SyncOutcome.Code.ERROR)

        val version = appVersion()
        return try {
            SyncHttp.client(account, appPassword, "Sanctum/$version (Android)", configureHttp).use { http ->
                val calendars = LocalCalendars(androidAccount, client)
                val remote = CalendarDiscovery(http).discover(account)
                var changes = 0
                var conflicts = 0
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
                    changes += upload.uploaded
                    conflicts += upload.conflicts
                    changes += CalendarDownload(http, calendar, Url(local.url)).run()
                }
                outcome(SyncOutcome.Code.OK, changes, conflicts)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A sync that was stopped may end with an error of its connection
            currentCoroutineContext().ensureActive()
            val code = when {
                LocalNetwork.causes(context, account.serverUrl, e) -> SyncOutcome.Code.LOCAL_NETWORK
                else -> codeOf(e)
            }
            // No message: it may name the server or the account
            logger.log(Level.WARNING, "Sync failed: ${code.wire} (${e.javaClass.simpleName})")
            outcome(code)
        } finally {
            client.close()
        }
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
        suspend fun runIfEnabled(context: Context, accountId: String, manual: Boolean): SyncOutcome? {
            val settings = SyncSettings.forContext(context)
            if (!settings.isEnabled(accountId)) return null
            if (!manual && settings.lastOutcome(accountId)?.code == SyncOutcome.Code.AUTH) return null
            return withAccountLock(accountId) {
                stoppable(accountId) {
                    if (settings.isEnabled(accountId)) {
                        SyncAccounts(context).find(accountId)?.let { SyncFramework.enableUploads(it) }
                        AccountSync(context).run(accountId).also { settings.setLastOutcome(accountId, it) }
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

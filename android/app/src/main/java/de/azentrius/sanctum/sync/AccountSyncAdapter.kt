// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.accounts.Account
import android.content.AbstractThreadedSyncAdapter
import android.content.ContentProviderClient
import android.content.ContentResolver
import android.content.Context
import android.content.SyncResult
import android.os.Build
import android.os.Bundle
import kotlinx.coroutines.runBlocking
import java.util.logging.Level
import java.util.logging.Logger

/**
 * A sync that Android's sync framework starts. It runs right here, while the framework keeps the
 * app running for it; when the network or the server fails, the background job tries again later.
 */
internal abstract class AccountSyncAdapter(context: Context) : AbstractThreadedSyncAdapter(context, true, true) {

    private val logger = Logger.getLogger(javaClass.name)

    /**
     * The id of the Sanctum account to sync for an Android account, or null when there is nothing to
     * do. [upload] is true when an app changed something on the device, false for a refresh.
     */
    protected abstract fun accountToSync(account: Account, upload: Boolean): String?

    override fun onPerformSync(
        account: Account,
        extras: Bundle,
        authority: String,
        provider: ContentProviderClient,
        syncResult: SyncResult,
    ) {
        try {
            val upload = extras.containsKey(ContentResolver.SYNC_EXTRAS_UPLOAD)
            val accountId = accountToSync(account, upload) ?: return
            val outcome = runBlocking { AccountSync.runIfEnabled(context, accountId, manual = !upload, onlyUpload = upload) }
            if (outcome?.code?.retry == true) SyncScheduler(context).syncNow(accountId)
        } catch (e: Exception) {
            // Also when the framework cancels the sync (an interrupt); the next run picks up
            logger.log(Level.WARNING, "Sync from the sync framework stopped (${e.javaClass.simpleName})")
        } finally {
            // Since Android 14 the framework may keep a finished sync pending; DAVx5 does the same
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ContentResolver.cancelSync(account, authority)
            }
        }
    }
}

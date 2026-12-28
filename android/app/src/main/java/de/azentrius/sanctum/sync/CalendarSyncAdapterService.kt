// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.accounts.Account
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

/**
 * Makes Sanctum's accounts the sync adapter of their calendars, as DAVx5's are: Android then treats
 * the calendars as synced ones. The framework calls it when a calendar app changed an event (an
 * upload) and when a calendar app asks for a refresh.
 */
class CalendarSyncAdapterService : Service() {

    private val adapter by lazy { Adapter(applicationContext) }

    override fun onBind(intent: Intent?): IBinder = adapter.syncAdapterBinder

    private class Adapter(context: Context) : AccountSyncAdapter(context) {

        override fun accountToSync(account: Account, upload: Boolean): String? {
            val accountId = SyncAccounts(context).read(account)?.accountId ?: return null
            if (!AccountSync.hasCalendarPermission(context)) return null
            // Any change in any calendar on the device asks every account to upload
            if (upload && !AccountSync.hasLocalChanges(context, accountId)) return null
            return accountId
        }
    }
}

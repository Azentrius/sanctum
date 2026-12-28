// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.accounts.Account
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

/**
 * Makes the accounts of the address books ones that sync contacts: contacts apps then show them
 * as such. It names no fields to edit and does not support uploads, so contacts apps treat the
 * contacts as read-only. The framework calls it when a contacts app asks for a refresh; the whole
 * Sanctum account syncs then.
 */
class ContactsSyncAdapterService : Service() {

    private val adapter by lazy { Adapter(applicationContext) }

    override fun onBind(intent: Intent?): IBinder = adapter.syncAdapterBinder

    private class Adapter(context: Context) : AccountSyncAdapter(context) {

        override fun accountToSync(account: Account, upload: Boolean): String? {
            if (upload || !ContactsAccess.isGranted(context)) return null
            return AddressBookAccounts(context).find(account)?.accountId
        }
    }
}

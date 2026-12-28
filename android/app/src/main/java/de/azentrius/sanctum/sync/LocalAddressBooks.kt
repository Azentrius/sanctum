// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.accounts.Account
import android.content.ContentProviderClient
import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.RawContacts
import androidx.core.content.contentValuesOf
import at.bitfire.synctools.storage.LocalStorageClient
import at.bitfire.synctools.storage.contacts.AddressContract.RawContactColumns
import at.bitfire.synctools.storage.contacts.AndroidAddressBook
import at.bitfire.synctools.storage.contacts.ContactsBatchOperation
import at.bitfire.synctools.vcard.GroupMethod
import java.util.logging.Level
import java.util.logging.Logger

/**
 * The address books of one Sanctum account in the Android contacts. Each one that is switched on has
 * an Android account of its own ([AddressBookAccounts]), matched by its URL; switching it off removes
 * the account with its contacts.
 *
 * All of them are read-only on the device: changes made there do not go to the server yet.
 */
internal class LocalAddressBooks(
    private val context: Context,
    private val accountId: String,
    client: ContentProviderClient,
) {

    /** Does not own the client: the caller closes it. */
    private val storage = LocalStorageClient(client)

    private val accounts = AddressBookAccounts(context)

    private val logger = Logger.getLogger(javaClass.name)

    /**
     * Brings the Android accounts in line with [books]: removes those that are gone or switched off,
     * takes over changed names and adds new ones. Returns the address books that sync, by URL.
     * [owner] is the name of the Sanctum account in Android.
     */
    fun update(books: List<AddressBook>, owner: String): Map<String, AndroidAddressBook> {
        val names = AddressBookNames.of(books.filter { it.enabled }, owner)
        val plan = AccountPlan.of(accounts.listFor(accountId).map { it.account.name to it.url }, names)

        // In this order each name is free when it is needed
        for (name in plan.delete) remove(accountOf(name))
        for ((url, rename) in plan.rename) move(accountOf(rename.first), rename.second, url)
        for ((url, name) in plan.create) create(name, url)

        return names.mapValues { (_, name) ->
            open(accountOf(name)).also { book ->
                // Not before the account is complete, so an interrupted start is made up for
                if (!book.readOnly) {
                    book.settings = contentValuesOf(
                        ContactsContract.Settings.SHOULD_SYNC to 1,
                        // Otherwise car kits and some apps do not see contacts without a group
                        ContactsContract.Settings.UNGROUPED_VISIBLE to 1,
                    )
                    book.readOnly = true
                }
            }
        }
    }

    private fun create(name: String, url: String): AndroidAddressBook {
        // An account that lost its data, and with it its Sanctum account, may still have the name
        accounts.find(accountOf(name))?.let { remove(it.account) }
        val book = open(accounts.create(name, accountId, url))
        // The provider tidies up after a removed account only some time later: a new address book
        // with an old name must not take over its contacts or its sync token
        wipe(book)
        return book
    }

    /**
     * Gives an address book a new name. The provider drops the contacts of an account that is renamed,
     * so they move to a new account, as in DAVx5. The sync token stays behind; the next sync lists
     * the address book once and finds everything there.
     */
    private fun move(from: Account, name: String, url: String) {
        val old = open(from)
        val target = create(name, url).addressBookAccount
        val batch = ContactsBatchOperation(storage)
        old.updateGroups(
            contentValuesOf(Groups.ACCOUNT_NAME to target.name, Groups.ACCOUNT_TYPE to target.type),
            batch = batch,
        )
        old.updateRawContactRows(
            contentValuesOf(RawContacts.ACCOUNT_NAME to target.name, RawContacts.ACCOUNT_TYPE to target.type),
            batch = batch,
        )
        batch.commit()
        remove(from)
    }

    /** Removes the contacts at once, not only when the provider tidies up after the removed account. */
    fun remove(account: Account) {
        try {
            wipe(open(account))
        } catch (e: Exception) {
            // The account goes all the same, and then the provider removes them: signing out must not
            // fail here and leave the calendars and the app password behind
            logger.log(Level.WARNING, "Contacts are left to the provider (${e.javaClass.simpleName})")
        }
        accounts.remove(account)
    }

    /** How many contacts in the address book at [url] are only on the phone, because an app put them there. */
    fun countOnlyHere(url: String): Int = accounts.listFor(accountId).filter { it.url == url }.sumOf {
        open(it.account).countRawContacts("${RawContactColumns.FILENAME} IS NULL AND ${RawContacts.DELETED}=0", null)
    }

    private fun wipe(book: AndroidAddressBook) {
        book.syncState = null
        val batch = ContactsBatchOperation(storage)
        book.deleteRawContacts(batch = batch)
        book.deleteGroups(batch = batch)
        batch.commit()
    }

    private fun open(account: Account) = AndroidAddressBook(context, account, storage, GroupMethod.CATEGORIES)

    private fun accountOf(name: String) = Account(name, AddressBookAccounts.ACCOUNT_TYPE)

    companion object {
        /**
         * Removes address books of a Sanctum account from the device, all or the one at [url]; nothing
         * on the server. Works without access to the contacts too: the provider then removes the
         * contacts itself when it hears that their account is gone.
         */
        fun remove(context: Context, accountId: String, url: String? = null) {
            val entries = AddressBookAccounts(context).listFor(accountId).filter { url == null || it.url == url }
            remove(context, entries)
        }

        /** [countOnlyHere] for an address book that is about to be switched off; 0 without access to the contacts. */
        fun countOnlyHere(context: Context, accountId: String, url: String): Int {
            if (!ContactsAccess.isGranted(context)) return 0
            return ContactsAccess.client(context)?.use { LocalAddressBooks(context, accountId, it).countOnlyHere(url) } ?: 0
        }

        /** Removes the address books whose Sanctum account is gone, for example in the Android settings. */
        suspend fun removeOrphans(context: Context) {
            val accounts = AddressBookAccounts(context)
            remove(context, accounts.list().filter { it.accountId == null })
            for (accountId in accounts.list().mapNotNull { it.accountId }.distinct()) {
                AccountSync.withAccountLock(accountId) {
                    if (SyncAccounts(context).find(accountId) == null) remove(context, accountId)
                }
            }
        }

        private fun remove(context: Context, entries: List<AddressBookAccounts.Entry>) {
            if (entries.isEmpty()) return
            val client = if (ContactsAccess.isGranted(context)) ContactsAccess.client(context) else null
            try {
                for (entry in entries) {
                    if (client != null) {
                        LocalAddressBooks(context, entry.accountId.orEmpty(), client).remove(entry.account)
                    } else {
                        AddressBookAccounts(context).remove(entry.account)
                    }
                }
            } finally {
                client?.close()
            }
        }
    }
}

/** What has to change so that every address book that syncs has one Android account with its name. */
internal data class AccountPlan(
    /** Names of accounts to remove. */
    val delete: List<String>,
    /** URL to name. */
    val create: Map<String, String>,
    /** URL to the old and the new name. */
    val rename: Map<String, Pair<String, String>>,
) {
    companion object {
        /**
         * [local] holds name and URL of each account on the device, [wanted] the name for each URL. An
         * account whose new name another one still has is not renamed but made anew. Every new name is
         * free after the removals, and every name to create after the renames.
         */
        fun of(local: List<Pair<String, String?>>, wanted: Map<String, String>): AccountPlan {
            // One account per address book, the one with the right name if there are two
            val kept = local
                .filter { (_, url) -> url != null && url in wanted }
                .groupBy({ it.second!! }, { it.first })
                .mapValues { (url, names) -> names.firstOrNull { it == wanted[url] } ?: names.first() }
            val occupied = kept.values.toSet()
            val rename = kept
                .filter { (url, name) -> name != wanted[url] && wanted.getValue(url) !in occupied }
                .mapValues { (url, name) -> name to wanted.getValue(url) }
            val right = kept.filter { (url, name) -> name == wanted[url] }
            val staying = right.values + rename.values.map { it.first }
            return AccountPlan(
                delete = local.map { it.first }.filter { it !in staying },
                create = wanted.filterKeys { it !in right && it !in rename },
                rename = rename,
            )
        }
    }
}

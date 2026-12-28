// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import android.os.Bundle
import at.bitfire.synctools.util.setAndVerifyUserData

/**
 * The Android accounts of the address books, one per address book that syncs, because the Contacts
 * Provider knows no address books inside an account. They have an account type of their own, so
 * [SyncAccounts] does not see them. Each holds the id of its Sanctum account and the URL of its
 * address book, no password.
 */
internal class AddressBookAccounts(context: Context) {

    private val manager = AccountManager.get(context.applicationContext)

    /** [accountId] and [url] are null when the account lost its data; such an account is of no use. */
    data class Entry(val account: Account, val accountId: String?, val url: String?)

    fun list(): List<Entry> = manager.getAccountsByType(ACCOUNT_TYPE).map { account ->
        Entry(account, manager.getUserData(account, KEY_ACCOUNT_ID), manager.getUserData(account, KEY_URL))
    }

    fun listFor(accountId: String): List<Entry> = list().filter { it.accountId == accountId }

    fun find(account: Account): Entry? = list().firstOrNull { it.account == account }

    fun create(name: String, accountId: String, url: String): Account {
        val account = Account(name, ACCOUNT_TYPE)
        val data = Bundle().apply {
            putString(KEY_ACCOUNT_ID, accountId)
            putString(KEY_URL, url)
        }
        check(manager.addAccountExplicitly(account, null, data)) {
            "The Android account of an address book could not be created"
        }
        // User data given along with a new account does not always arrive (as DAVx5 found)
        manager.setAndVerifyUserData(account, KEY_ACCOUNT_ID, accountId)
        manager.setAndVerifyUserData(account, KEY_URL, url)
        return account
    }

    fun remove(account: Account): Boolean = manager.removeAccountExplicitly(account)

    companion object {
        /** Must match `@string/address_book_account_type` and the XML files that use it. */
        const val ACCOUNT_TYPE = "de.azentrius.sanctum.addressbook"
        const val KEY_ACCOUNT_ID = "sanctum_account_id"
        const val KEY_URL = "address_book_url"
    }
}

/** The names of the Android accounts: "Contacts (alice@cloud.example.com)". */
internal object AddressBookNames {

    /** The longest account name Android takes. */
    const val MAX_LENGTH = 200

    /**
     * A name for each address book, by URL, no two the same. [owner] is the name of the Sanctum
     * account in Android. Address books that share a name get their folder on the server added, all
     * of them, so none changes its name because another one was found first.
     */
    fun of(books: List<AddressBook>, owner: String): Map<String, String> {
        val plain = books.associate { it.url to join(clean(it.name).ifEmpty { clean(it.folder) }, owner) }
        val shared = plain.values.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        val taken = mutableSetOf<String>()
        return books.sortedBy { it.url }.associate { book ->
            val name = plain.getValue(book.url)
            val wanted = if (name in shared) join("${clean(book.name)}, ${clean(book.folder)}", owner) else name
            var unique = wanted
            var number = 2
            while (!taken.add(unique)) {
                val suffix = " ${number++}"
                unique = cut(wanted, MAX_LENGTH - suffix.length) + suffix
            }
            book.url to unique
        }
    }

    private fun join(name: String, owner: String): String {
        val suffix = " ($owner)"
        return cut(cut(name, (MAX_LENGTH - suffix.length).coerceAtLeast(1)) + suffix, MAX_LENGTH)
    }

    /** Without control characters and quotes, which DAVx5 found to break queries of contacts apps. */
    private fun clean(name: String): String =
        name.filterNot { it.isISOControl() || it in "`'\"" }.trim()

    private fun cut(text: String, length: Int): String =
        text.take(length).dropLastWhile { it.isHighSurrogate() }
}

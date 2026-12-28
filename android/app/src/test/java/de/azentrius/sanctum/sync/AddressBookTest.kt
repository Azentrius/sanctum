// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddressBookTest {

    private val values = mutableMapOf<String, String>()
    private val store = AddressBookStore(
        object : KeyValueStore {
            override fun get(key: String) = values[key]
            override fun put(key: String, value: String) {
                values[key] = value
            }
            override fun remove(key: String) {
                values.remove(key)
            }
        },
    )

    private val home = "https://cloud.example.com/remote.php/dav/addressbooks/users/alice"

    private fun remote(folder: String, name: String? = folder) = RemoteAddressBook("$home/$folder/", name, writable = true)

    private fun book(folder: String, name: String? = folder, enabled: Boolean = true) =
        AddressBook("$home/$folder/", name, writable = true, enabled = enabled)

    @Test
    fun `own and shared address books are on, the ones Nextcloud makes are off`() {
        val books = AddressBook.merge(
            known = emptyList(),
            remote = listOf(
                remote("contacts", "Contacts"),
                remote("team_shared_by_bob", "Team"),
                remote("z-server-generated--system", "Accounts"),
                remote("z-app-generated--contactsinteraction--recent", "Recently contacted"),
            ),
        )
        assertEquals(listOf("Contacts", "Team"), books.filter { it.enabled }.map { it.name })
        assertEquals(listOf("Accounts", "Recently contacted"), books.filterNot { it.enabled }.map { it.name })
    }

    @Test
    fun `keeps the switches, takes over names and rights, and forgets what is gone`() {
        val books = AddressBook.merge(
            known = listOf(
                book("contacts", enabled = false),
                book("z-server-generated--system", enabled = true),
                book("old"),
            ),
            remote = listOf(
                remote("contacts", "Family").copy(writable = false),
                remote("z-server-generated--system", "Accounts"),
            ),
        )
        assertEquals(
            listOf(
                AddressBook("$home/contacts/", "Family", writable = false, enabled = false),
                AddressBook("$home/z-server-generated--system/", "Accounts", writable = true, enabled = true),
            ),
            books,
        )
    }

    @Test
    fun `an address book without a name goes by its folder`() {
        assertEquals("contacts", book("contacts", name = null).name)
        assertEquals("contacts", book("contacts", name = "Contacts").folder)
    }

    @Test
    fun `stores any name and address`() {
        val books = listOf(
            book("contacts", "Family & friends, 100 %\nsecond line | \"quoted\""),
            AddressBook("$home/m%C3%BCller%20gmbh/", "Müller GmbH 🙂", writable = false, enabled = false),
            book("plain", name = null),
        )
        store.set("a", books)
        assertEquals(books, store.list("a"))
        assertEquals(emptyList<AddressBook>(), store.list("b"))
    }

    @Test
    fun `switches only an address book it knows`() {
        store.set("a", listOf(book("contacts"), book("work")))
        assertTrue(store.setEnabled("a", "$home/work/", false))
        assertEquals(listOf(true, false), store.list("a").map { it.enabled })
        assertFalse(store.setEnabled("a", "$home/other/", false))
        assertFalse(store.setEnabled("b", "$home/work/", false))
    }

    @Test
    fun `forgets an account, and reads no entry it does not understand`() {
        store.set("a", listOf(book("contacts")))
        store.forget("a")
        assertEquals(emptyList<AddressBook>(), store.list("a"))
        assertTrue(values.isEmpty())

        store.set("a", emptyList())
        assertEquals(emptyList<AddressBook>(), store.list("a"))
        values["books:a"] = "something else"
        assertEquals(emptyList<AddressBook>(), store.list("a"))
    }
}

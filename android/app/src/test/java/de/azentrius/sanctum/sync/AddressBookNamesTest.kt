// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddressBookNamesTest {

    private val home = "https://cloud.example.com/remote.php/dav/addressbooks/users/alice"
    private val owner = "alice@cloud.example.com"

    private fun book(folder: String, name: String? = folder) =
        AddressBook("$home/$folder/", name, writable = true, enabled = true)

    private fun names(vararg books: AddressBook): List<String> =
        AddressBookNames.of(books.toList(), owner).let { names -> books.map { names.getValue(it.url) } }

    @Test
    fun `names the address book and the account`() {
        assertEquals(
            listOf("Contacts (alice@cloud.example.com)", "work (alice@cloud.example.com)"),
            names(book("contacts", "Contacts"), book("work", name = null)),
        )
    }

    @Test
    fun `address books with the same name get their folder, in any order`() {
        val first = book("contacts", "Contacts")
        val second = book("contacts_shared_by_bob", "Contacts")
        val expected = listOf(
            "Contacts, contacts (alice@cloud.example.com)",
            "Contacts, contacts_shared_by_bob (alice@cloud.example.com)",
        )
        assertEquals(expected, names(first, second))
        assertEquals(expected.reversed(), names(second, first))
    }

    @Test
    fun `leaves out control characters and quotes`() {
        assertEquals(listOf("Moms friends (alice@cloud.example.com)"), names(book("x", "Mom's\n \"friends\"`")))
        assertEquals(listOf("x (alice@cloud.example.com)"), names(book("x", "'\"'")))
    }

    @Test
    fun `stays within the length Android takes, and unique`() {
        val long = "n".repeat(300)
        val result = names(book("a".repeat(300), long), book("a".repeat(300) + "b", long), book("c", long))
        assertTrue(result.all { it.length <= AddressBookNames.MAX_LENGTH })
        assertEquals(3, result.toSet().size)

        val smileys = names(book("s", "a" + "🙂".repeat(200))).single()
        assertTrue(smileys.length <= AddressBookNames.MAX_LENGTH)
        assertFalse("cut in the middle of a character", smileys.substringBefore(" (").last().isHighSurrogate())
        assertTrue(smileys.endsWith(" ($owner)"))
    }

    @Test
    fun `no two names are the same even if one looks like another with its folder`() {
        val result = names(book("a", "X"), book("b", "X"), book("c", "X, a"))
        assertEquals(3, result.toSet().size)
    }
}

class AccountPlanTest {

    @Test
    fun `creates, keeps, renames and removes`() {
        val plan = AccountPlan.of(
            local = listOf("Contacts" to "/contacts/", "Work" to "/work/", "Old" to "/old/", "Broken" to null),
            wanted = mapOf("/contacts/" to "Contacts", "/work/" to "Office", "/new/" to "New"),
        )
        assertEquals(listOf("Old", "Broken"), plan.delete)
        assertEquals(mapOf("/work/" to ("Work" to "Office")), plan.rename)
        assertEquals(mapOf("/new/" to "New"), plan.create)
    }

    @Test
    fun `makes an address book anew when another one still has its name`() {
        val plan = AccountPlan.of(
            local = listOf("One" to "/1/", "Two" to "/2/"),
            wanted = mapOf("/1/" to "Two", "/2/" to "Three"),
        )
        assertEquals(listOf("One"), plan.delete)
        assertEquals(mapOf("/2/" to ("Two" to "Three")), plan.rename)
        assertEquals(mapOf("/1/" to "Two"), plan.create)
    }

    @Test
    fun `two address books that swap their names are both made anew`() {
        val plan = AccountPlan.of(
            local = listOf("One" to "/1/", "Two" to "/2/"),
            wanted = mapOf("/1/" to "Two", "/2/" to "One"),
        )
        assertEquals(listOf("One", "Two"), plan.delete)
        assertEquals(emptyMap<String, Pair<String, String>>(), plan.rename)
        assertEquals(mapOf("/1/" to "Two", "/2/" to "One"), plan.create)
    }

    @Test
    fun `an interrupted rename leaves two accounts, and the one with the new name stays`() {
        val plan = AccountPlan.of(
            local = listOf("Work" to "/work/", "Office" to "/work/"),
            wanted = mapOf("/work/" to "Office"),
        )
        assertEquals(AccountPlan(delete = listOf("Work"), create = emptyMap(), rename = emptyMap()), plan)
    }

    @Test
    fun `nothing to do`() {
        val plan = AccountPlan.of(listOf("Contacts" to "/contacts/"), mapOf("/contacts/" to "Contacts"))
        assertEquals(AccountPlan(emptyList(), emptyMap(), emptyMap()), plan)
    }
}

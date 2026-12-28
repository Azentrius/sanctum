// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import org.junit.Assert.assertEquals
import org.junit.Test

class ContactMarksTest {

    private val marks = ContactMarks(starred = 1, pinned = 3, voicemail = 1, ringtone = "content://ringtone")

    @Test
    fun `takes over what the user set for the contact`() {
        assertEquals(marks, ContactMarks.wanted(marks, writable = false))
    }

    @Test
    fun `takes them away again`() {
        assertEquals(ContactMarks(), ContactMarks.wanted(null, writable = false))
        assertEquals(ContactMarks(), ContactMarks.wanted(null, writable = true))
    }

    @Test
    fun `leaves them to a raw contact of another account that can be changed`() {
        assertEquals(ContactMarks(voicemail = 1), ContactMarks.wanted(marks, writable = true))
    }
}

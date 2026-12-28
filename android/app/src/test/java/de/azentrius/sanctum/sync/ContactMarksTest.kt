// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import org.junit.Assert.assertEquals
import org.junit.Test

class ContactMarksTest {

    private val marks = ContactMarks(starred = 1, pinned = 3, voicemail = 1, ringtone = "content://ringtone")

    @Test
    fun `takes over what the user set for the contact`() {
        assertEquals(marks, ContactMarks.wanted(marks, others = emptyList()))
    }

    @Test
    fun `takes them away again`() {
        assertEquals(ContactMarks(), ContactMarks.wanted(null, others = emptyList()))
    }

    @Test
    fun `leaves a mark to a raw contact of another account that has it`() {
        assertEquals(ContactMarks(voicemail = 1), ContactMarks.wanted(marks, others = listOf(marks)))
        assertEquals(marks.copy(starred = 0), ContactMarks.wanted(marks, others = listOf(ContactMarks(starred = 1))))
    }

    @Test
    fun `keeps a mark that no other raw contact has`() {
        assertEquals(marks, ContactMarks.wanted(marks, others = listOf(ContactMarks(voicemail = 1))))
    }
}

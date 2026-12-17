package com.example

import com.example.model.ContactEntry
import com.example.model.PublicProfile
import com.example.model.StatusUpdate
import com.example.ui.screens.groupStatusesByAuthor
import com.example.ui.screens.resolveStatusViewers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusPrivacyAndViewersTest {

    @Test
    fun `groupStatusesByAuthor enforces WhatsApp style privacy audiences and blocks`() {
        val me = "uid_me"
        val statuses = listOf(
            StatusUpdate(id = "s1", authorUid = me, authorName = "Me", visibility = "CONTACTS"),
            StatusUpdate(id = "s2", authorUid = "uid_contact", authorName = "Ali", visibility = "CONTACTS", viewerUids = emptyList()),
            StatusUpdate(id = "s3", authorUid = "uid_excluded", authorName = "Sara", visibility = "CONTACTS_EXCEPT", excludedUids = listOf(me)),
            StatusUpdate(id = "s4", authorUid = "uid_only_me", authorName = "Zain", visibility = "ONLY_SHARE_WITH", allowedUids = listOf(me), viewerUids = listOf(me)),
            StatusUpdate(id = "s5", authorUid = "uid_stranger_contacts", authorName = "Stranger", visibility = "CONTACTS"),
            StatusUpdate(id = "s6", authorUid = "uid_blocked", authorName = "Blocked", visibility = "EVERYONE")
        )

        val groups = groupStatusesByAuthor(
            statuses = statuses,
            currentUserId = me,
            contactUids = setOf("uid_contact", "uid_excluded", "uid_only_me"),
            blockedUids = setOf("uid_blocked")
        )

        val authorIds = groups.map { it.authorUid }
        assertTrue(me in authorIds)
        assertTrue("uid_contact" in authorIds)
        assertTrue("uid_only_me" in authorIds)
        assertFalse("uid_excluded" in authorIds)
        assertFalse("uid_stranger_contacts" in authorIds)
        assertFalse("uid_blocked" in authorIds)

        val contactGroup = groups.first { it.authorUid == "uid_contact" }
        val viewedGroup = groups.first { it.authorUid == "uid_only_me" }
        assertTrue(contactGroup.hasUnviewed)
        assertFalse(viewedGroup.hasUnviewed)
    }

    @Test
    fun `resolveStatusViewers resolves entries and contact fallbacks`() {
        val status = StatusUpdate(
            id = "s_mine",
            authorUid = "uid_me",
            viewerUids = listOf("uid_1", "uid_2"),
            viewerEntries = listOf("uid_1|Ayesha Khan|1700000000000")
        )
        val contacts = listOf(
            ContactEntry(userId = "uid_me", contactUid = "uid_2", displayName = "Bilal Ahmed", username = "bilal")
        )
        val directory = listOf(
            PublicProfile(userId = "uid_1", displayName = "Ayesha Khan", username = "ayesha")
        )

        val viewers = resolveStatusViewers(status, contacts, directory)
        assertEquals(2, viewers.size)
        assertEquals("Ayesha Khan", viewers[0].displayName)
        assertTrue(viewers[0].subtitle.contains("@ayesha"))
        assertEquals("Bilal Ahmed", viewers[1].displayName)
        assertTrue(viewers[1].subtitle.contains("@bilal"))
    }
}

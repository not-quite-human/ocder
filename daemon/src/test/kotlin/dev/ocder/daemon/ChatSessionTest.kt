package dev.ocder.daemon

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChatSessionTest {
    @Test fun sameDirectoryResumes() {
        val v = ChatSession.encode("ses_1", "/home/.ocder/repos/a/b")
        assertEquals("ses_1", ChatSession.forDir(v, "/home/.ocder/repos/a/b"))
        assertEquals("ses_1", ChatSession.id(v))
    }

    @Test fun otherDirectoryStartsNew() {
        assertNull(ChatSession.forDir(ChatSession.encode("ses_1", "/home"), "/home/.ocder/repos/a/b"))
    }

    @Test fun legacyValueWithoutDirectoryStartsNew() {
        assertNull(ChatSession.forDir("ses_eski", "/home"))
        assertEquals("ses_eski", ChatSession.id("ses_eski"))
        assertNull(ChatSession.forDir(null, "/home"))
    }
}

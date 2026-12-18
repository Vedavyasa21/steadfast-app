package app.steadfast

import org.junit.Assert.*
import org.junit.Test

class FilterTest {
    private val blocked = setOf("youtube.com", "example.test")

    @Test fun matchesDomainAndSubdomains() {
        assertTrue(DomainMatcher.isBlocked("youtube.com", blocked))
        assertTrue(DomainMatcher.isBlocked("m.youtube.com", blocked))
        assertTrue(DomainMatcher.isBlocked("A.B.Example.Test.", blocked))
        assertFalse(DomainMatcher.isBlocked("notyoutube.com", blocked))
        assertFalse(DomainMatcher.isBlocked("youtube.com.evil.org", blocked))
        assertFalse(DomainMatcher.isBlocked("com", blocked))
    }

    @Test fun normalizesUserInput() {
        assertEquals("youtube.com", DomainMatcher.normalize(" https://www.YouTube.com/watch?v=1 "))
        assertEquals("x.com", DomainMatcher.normalize("x.com:443"))
        assertNull(DomainMatcher.normalize("hello"))
        assertNull(DomainMatcher.normalize("bad domain.com"))
    }

    @Test fun readsHostFromAddressBar() {
        assertEquals("m.youtube.com", DomainMatcher.normalize("m.youtube.com/watch?v=1"))
        assertEquals("youtube.com", DomainMatcher.normalize("https://www.youtube.com"))
        assertNull(DomainMatcher.normalize("funny cat videos"))
        assertNull(DomainMatcher.normalize(""))
    }
}

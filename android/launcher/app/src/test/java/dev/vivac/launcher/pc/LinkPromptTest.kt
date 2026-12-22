package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkPromptTest {
    @Test
    fun `plain web addresses are openable as written`() {
        for (url in listOf("https://example.org/a?b=1#c", "http://10.0.0.1:8080/x", "HTTPS://Example.org", "https://en.wikipedia.org/wiki/A_(b)"))
            assertEquals(url, safeLink(url))
    }

    @Test
    fun `everything else stays text`() {
        val bad = listOf(
            "javascript:alert(1)", "JavaScript:alert(1)", "file:///etc/passwd", "intent://x#Intent;end", "content://a/b",
            "https://bank.com@evil.net", "https://", "https:///path", "https://:80/x", "https:opaque", "www.example.org", "/tmp/a.png", "",
            "https://a b.com", "https://a.com/\u202Egnp.exe", "https://a.com/\u0007", "https://a.com/\u2066x", "https://a.com/\u200F",
            "https://a.com/" + "x".repeat(2048),
        )
        for (url in bad) assertNull(url, safeLink(url))
    }
}

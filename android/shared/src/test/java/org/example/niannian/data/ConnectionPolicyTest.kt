package org.example.niannian.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ConnectionPolicyTest {
    @Test fun usbShortcutUsesConfiguredLoopbackPortOnly() {
        val qa = "http://127.0.0.1:18193"
        assertEquals(qa, ConnectionPolicy.usbOrigin(qa))
        assertEquals("http://127.0.0.1:8000", ConnectionPolicy.usbOrigin("https://example.com"))
    }

    @Test fun releaseRequiresHttpsAndRejectsEmbeddedCredentials() {
        assertEquals("https://example.com", ConnectionPolicy.origin("https://example.com/", false))
        listOf("http://example.com", "http://10.0.2.2:8000", "https://user@example.com", "https://example.com?token=x",
            "https://example.com/path", "file:///data", "https://example.com#fragment").forEach {
            assertThrows(IllegalArgumentException::class.java) { ConnectionPolicy.origin(it, false) }
        }
    }
    @Test fun debugHttpAllowsPrivateLanButRejectsPublicAndAmbiguousAddresses() {
        assertEquals("http://10.0.2.2:8000", ConnectionPolicy.origin("http://10.0.2.2:8000", true))
        listOf("10.21.145.174", "192.168.1.20", "172.16.0.1", "172.31.255.254", "127.0.0.1", "localhost").forEach {
            assertEquals("http://$it:8000", ConnectionPolicy.origin("http://$it:8000/", true))
            assertThrows(IllegalArgumentException::class.java) { ConnectionPolicy.origin("http://$it:8000", false) }
        }
        listOf("example.com", "localhost.example.com", "172.15.0.1", "172.32.0.1", "192.169.1.1",
            "10.0.0.256", "10.01.1.1", "2130706433", "0.0.0.0", "169.254.1.1").forEach {
            assertThrows(IllegalArgumentException::class.java) { ConnectionPolicy.origin("http://$it", true) }
        }
    }
    @Test fun invitationCannotEscapeTheApiPath() {
        assertEquals("fictional_invite_value", ConnectionPolicy.invitation(" fictional_invite_value "))
        listOf("short", "../../other/path", "https://example.com/invite", "fictional?key=value").forEach {
            assertThrows(IllegalArgumentException::class.java) { ConnectionPolicy.invitation(it) }
        }
    }

    @Test fun pairingCodeCanBeReadOrPastedInGroups() {
        assertEquals("A3CD2345", ConnectionPolicy.displayPairingCode("A3CD2345"))
        assertEquals("A3CD2345", ConnectionPolicy.invitation("a3cd2345"))
        assertEquals("A3CD2345", ConnectionPolicy.invitation(" a3cd-2345 "))
        assertEquals("A3CD2345", ConnectionPolicy.invitation("A3CD 2345"))
        val code = "ABCD2345EFGH6723"
        assertEquals("ABCD-2345-EFGH-6723", ConnectionPolicy.displayPairingCode(code))
        assertEquals(code, ConnectionPolicy.invitation("abcd-2345-efgh-6723"))
        assertEquals(code, ConnectionPolicy.invitation("ABCD 2345 EFGH 6723"))
        assertEquals(code, ConnectionPolicy.invitation(code))
    }
}

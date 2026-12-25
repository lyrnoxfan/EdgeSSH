package com.lyrnox.edgessh.data

import com.lyrnox.edgessh.data.HostValidator.Field
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostValidatorTest {
    private fun errors(
        host: String = "example.org",
        auth: String = Host.AUTH_PASSWORD,
        password: String = "sample",
        key: String = "",
    ) = HostValidator.validate("示例", host, "22", "root", auth, password, key)

    @Test fun acceptsLocalAndInternationalNamesAndIpLiterals() {
        listOf("localhost", "node_1", " 示例.中国 ", "example.org.", "192.0.2.1", "::1",
            "[2001:db8::1]", "fe80::7%wlan0", "::ffff:192.0.2.1", "1:2:3:4:5:6:7:8",
        ).forEach { assertTrue(it, errors(it).isEmpty()) }
        assertEquals("::1", HostValidator.normalizeAddress(" [::1] "))
    }

    @Test fun rejectsMalformedAddressesAndCombinedConnectionStrings() {
        listOf("", " ", "ssh://example.org", "user@example.org", "sample:22", "[::1]:22",
            "host/path", "a b", "a..b", "[host]", "192.0.2.256", "1:2", ":::", "1::2::3",
            "1:2:3:4:5:6:7:8::", "::ffff:192.0.2.999", "[::1", "fe80::1%",
        ).forEach { assertTrue(it, Field.ADDRESS in errors(it)) }
    }

    @Test fun checksPortBoundsAndPreservesValidPastedValues() {
        assertEquals(1, HostValidator.parsePort("1"))
        assertEquals(22, HostValidator.parsePort(" 022 "))
        assertEquals(65535, HostValidator.parsePort("65535"))
        listOf("", "0", "65536", "-1", "+22", "2.2", "22x", "999999999999").forEach {
            assertNull(it, HostValidator.parsePort(it))
        }
    }

    @Test fun reportsAllMissingFieldsInFormOrder() {
        val result = HostValidator.validate(" ", "", "", "", Host.AUTH_PASSWORD, "", "")
        assertEquals(listOf(Field.NAME, Field.ADDRESS, Field.PORT, Field.USERNAME, Field.PASSWORD), result.keys.toList())
    }

    @Test fun checksOnlyTheSelectedCredential() {
        assertTrue(HostValidator.validate("主机", "localhost", "22", "ops", Host.AUTH_KEY, "", "", reuseCredential = true).isEmpty())
        assertEquals(setOf(Field.KEY), errors(auth = Host.AUTH_KEY, key = " ").keys)
        assertEquals(setOf(Field.KEY), errors(auth = Host.AUTH_KEY, key = "ssh-ed25519 sample").keys)
        assertTrue(errors(auth = Host.AUTH_KEY, password = "", key = "-----BEGIN OPENSSH PRIVATE KEY-----\nsample\n-----END OPENSSH PRIVATE KEY-----").isEmpty())
        assertTrue(errors(key = "ssh-ed25519 sample").isEmpty())
    }

    @Test fun searchIncludesGroupAndFormattedEndpoint() {
        val host = Host(name = "Build", hostname = "2001:db8::1", username = "Ops", group = "开发")
        assertEquals("Ops@[2001:db8::1]:22", host.endpoint)
        listOf("", " BUILD ", "开发", "ops", "db8", ":22").forEach { assertTrue(it, host.matches(it)) }
        assertFalse(host.matches("生产"))
    }
}

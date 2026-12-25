package com.lyrnox.edgessh.ssh

import java.math.BigInteger
import java.net.UnknownHostException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class HostIdentityTest {
    // Synthetic public fixture, with a high bit that requires an SSH mpint sign byte.
    private val modulus = ByteArray(256) { (255 - it).coerceAtLeast(1).toByte() }
    private val key = KeyFactory.getInstance("RSA").generatePublic(
        RSAPublicKeySpec(BigInteger(1, modulus), BigInteger.valueOf(65537)),
    )
    private val expected = "SHA256:GSUX5Mwb+kMFNIa9GigWKa4mhhEVwI8VrDHTSIc0kwk"

    @Test fun matchesOpenSshKeygen() {
        assertEquals(expected, hostFingerprint(key))
    }

    @Test fun pinsAreCaseSensitiveAndUnknownIsNotAChange() {
        assertEquals(KeyStatus.UNKNOWN, keyStatus(null, expected, key))
        assertEquals(KeyStatus.TRUSTED, keyStatus(expected, expected, key))
        assertEquals(KeyStatus.CHANGED, keyStatus(expected.replace("GSU", "gSU"), expected, key))
    }

    @Test fun onlyMatchingLegacyPinMigrates() {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.encoded)
        val old = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
        assertEquals(KeyStatus.MIGRATE, keyStatus(old, expected, key))
        assertEquals(KeyStatus.CHANGED, keyStatus(old.dropLast(1), expected, key))
    }

    @Test fun diagnosticsDoNotPrintSecrets() {
        assertFalse(SshCredentials("secret", "secret", "secret").toString().contains("secret"))
        val nested = RuntimeException("secret", UnknownHostException("secret"))
        assertEquals("找不到主机，请检查地址和网络连接", connectionErrorMessage(nested))
    }
}

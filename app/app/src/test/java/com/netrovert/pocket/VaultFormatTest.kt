package com.netrovert.pocket

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.KeyGenerator

/** The Keystore itself only exists on a phone; this checks our envelope format (iv + GCM tag) with a software key. */
class VaultFormatTest {
    private val k = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test fun roundTrip() { val t = "ps2_abcDEF-123_xyz"; val s = Vault.sealWith(k, t)!!; assertTrue(s.startsWith("v1:")); assertFalse(s.contains(t)); assertEquals(t, Vault.openWith(k, s)) }
    @Test fun eachSealIsDifferent() { assertNotEquals(Vault.sealWith(k, "same"), Vault.sealWith(k, "same")) }
    @Test fun wrongKeyFails() { assertNull(Vault.openWith(other, Vault.sealWith(k, "secret"))) }
    @Test fun tamperedFails() { val s = Vault.sealWith(k, "secret")!!; val bad = s.dropLast(4) + (if (s.takeLast(4) == "AAAA") "BBBB" else "AAAA"); assertNull(Vault.openWith(k, bad)) }
    @Test fun plaintextAndNullAreRejected() { assertNull(Vault.openWith(k, "ps2_plain")); assertNull(Vault.openWith(k, null)) }
    @Test fun bigPayload() { val big = "x".repeat(60_000); assertEquals(big, Vault.openWith(k, Vault.sealWith(k, big))) }
}

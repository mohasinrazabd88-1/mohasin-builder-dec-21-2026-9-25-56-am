package com.example

import com.example.core.FormatUtils
import com.example.core.KeystoreGenerator
import com.example.core.SodiumSealedBox
import org.bouncycastle.math.ec.rfc7748.X25519
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.KeyStore

class CryptoAndFormatTest {

    @Test
    fun sodiumSealedBoxRoundTripsAccurately() {
        val recipientSk = ByteArray(32) { (it + 1).toByte() }
        val recipientPk = ByteArray(32)
        X25519.scalarMultBase(recipientSk, 0, recipientPk, 0)

        val message = "mohasin-secret-value-123".toByteArray(Charsets.UTF_8)
        val sealed = SodiumSealedBox.seal(message, recipientPk)
        assertEquals(32 + 16 + message.size, sealed.size)

        // Independently open the sealed box as GitHub Actions (libsodium) does
        val epk = sealed.copyOfRange(0, 32)
        val mac = sealed.copyOfRange(32, 48)
        val ciphertext = sealed.copyOfRange(48, sealed.size)

        val blake = org.bouncycastle.crypto.digests.Blake2bDigest(192)
        blake.update(epk, 0, 32)
        blake.update(recipientPk, 0, 32)
        val nonce = ByteArray(24)
        blake.doFinal(nonce, 0)

        val shared = ByteArray(32)
        X25519.scalarMult(recipientSk, 0, epk, 0, shared, 0)

        val xsalsa = org.bouncycastle.crypto.engines.XSalsa20Engine()
        val zero16 = ByteArray(16)
        // Decrypt with BouncyCastle's independent XSalsa20Engine + Poly1305
        val boxKey = hsalsa20Independent(shared, zero16)
        xsalsa.init(false, org.bouncycastle.crypto.params.ParametersWithIV(
            org.bouncycastle.crypto.params.KeyParameter(boxKey), nonce
        ))
        val paddedIn = ByteArray(32 + ciphertext.size)
        System.arraycopy(ciphertext, 0, paddedIn, 32, ciphertext.size)
        val paddedOut = ByteArray(paddedIn.size)
        xsalsa.processBytes(paddedIn, 0, paddedIn.size, paddedOut, 0)

        val polyKey = paddedOut.copyOfRange(0, 32)
        val plaintext = paddedOut.copyOfRange(32, paddedOut.size)

        val poly = org.bouncycastle.crypto.macs.Poly1305()
        poly.init(org.bouncycastle.crypto.params.KeyParameter(polyKey))
        poly.update(ciphertext, 0, ciphertext.size)
        val computedMac = ByteArray(16)
        poly.doFinal(computedMac, 0)

        assertTrue("Poly1305 MAC mismatch", mac.contentEquals(computedMac))
        assertEquals(String(message, Charsets.UTF_8), String(plaintext, Charsets.UTF_8))
    }

    private fun le32(src: ByteArray, off: Int): Int =
        (src[off].toInt() and 0xff) or
            ((src[off + 1].toInt() and 0xff) shl 8) or
            ((src[off + 2].toInt() and 0xff) shl 16) or
            ((src[off + 3].toInt() and 0xff) shl 24)

    private fun hsalsa20Independent(key: ByteArray, nonce16: ByteArray): ByteArray {
        val inp = intArrayOf(
            0x61707865, le32(key, 0), le32(key, 4), le32(key, 8),
            le32(key, 12), 0x3320646e, le32(nonce16, 0), le32(nonce16, 4),
            le32(nonce16, 8), le32(nonce16, 12), 0x79622d32, le32(key, 16),
            le32(key, 20), le32(key, 24), le32(key, 28), 0x6b206574
        )
        val x = IntArray(16)
        org.bouncycastle.crypto.engines.Salsa20Engine.salsaCore(20, inp, x)
        val idx = intArrayOf(0, 5, 10, 15, 6, 7, 8, 9)
        val out = ByteArray(32)
        idx.forEachIndexed { i, k ->
            val v = x[k] - inp[k]
            out[i * 4] = (v and 0xff).toByte()
            out[i * 4 + 1] = ((v ushr 8) and 0xff).toByte()
            out[i * 4 + 2] = ((v ushr 16) and 0xff).toByte()
            out[i * 4 + 3] = ((v ushr 24) and 0xff).toByte()
        }
        return out
    }

    @Test
    fun keystoreGeneratorCreatesValidPkcs12Store() {
        val stored = KeystoreGenerator.generate("Mohasin Test App")
        assertTrue(stored.keystoreBytes.isNotEmpty())
        assertTrue(stored.storePassword.length >= 16)

        val ks = KeyStore.getInstance("PKCS12")
        ks.load(ByteArrayInputStream(stored.keystoreBytes), stored.storePassword.toCharArray())
        assertTrue(ks.containsAlias(stored.keyAlias))
        assertNotNull(ks.getCertificate(stored.keyAlias))
        assertNotNull(ks.getKey(stored.keyAlias, stored.keyPassword.toCharArray()))

        val fp = KeystoreGenerator.computeSha256Fingerprint(stored)
        assertTrue(fp.contains(":"))

        val custom = KeystoreGenerator.generate("Custom App", "my_alias", "SecretPass123")
        assertEquals("my_alias", custom.keyAlias)
        assertEquals("SecretPass123", custom.storePassword)
    }

    @Test
    fun formatUtilsWorkCorrectly() {
        assertEquals("my-android-app", FormatUtils.sanitizeRepoName("My Android App!!"))
        assertEquals("1.0 KB", FormatUtils.formatBytes(1024L))
        assertEquals("2m 5s", FormatUtils.formatDuration(125_000L))
    }
}

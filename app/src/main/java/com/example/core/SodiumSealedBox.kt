package com.example.core

import org.bouncycastle.crypto.digests.Blake2bDigest
import org.bouncycastle.crypto.macs.Poly1305
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.math.ec.rfc7748.X25519
import java.security.SecureRandom

/**
 * Pure Kotlin + BouncyCastle implementation of libsodium's `crypto_box_seal`
 * (X25519 + BLAKE2b-192 nonce + XSalsa20-Poly1305) used by GitHub Actions Secrets API.
 * Avoids native `.so` JNI dependencies for maximum device/emulator compatibility.
 */
object SodiumSealedBox {

    private val SIGMA = "expand 32-byte k".toByteArray(Charsets.US_ASCII)
    private val ZERO_NONCE_16 = ByteArray(16)
    private val random = SecureRandom()

    fun seal(message: ByteArray, recipientPublicKey: ByteArray): ByteArray {
        require(recipientPublicKey.size == 32) {
            "Recipient public key must be 32 bytes, got ${recipientPublicKey.size}"
        }

        // 1. Generate ephemeral X25519 keypair
        val ephemeralSecret = ByteArray(32)
        random.nextBytes(ephemeralSecret)
        val ephemeralPublic = ByteArray(32)
        X25519.scalarMultBase(ephemeralSecret, 0, ephemeralPublic, 0)

        return sealWithEphemeral(message, recipientPublicKey, ephemeralSecret, ephemeralPublic)
    }

    internal fun sealWithEphemeral(
        message: ByteArray,
        recipientPublicKey: ByteArray,
        ephemeralSecret: ByteArray,
        ephemeralPublic: ByteArray
    ): ByteArray {
        // 2. Compute 24-byte nonce = BLAKE2b-192(epk || recipient_pk)
        val nonce = blake2b192(ephemeralPublic, recipientPublicKey)

        // 3. Compute X25519 shared secret and derive NaCl box key via HSalsa20
        val sharedSecret = ByteArray(32)
        X25519.scalarMult(ephemeralSecret, 0, recipientPublicKey, 0, sharedSecret, 0)
        val boxKey = hsalsa20(sharedSecret, ZERO_NONCE_16)

        // 4. XSalsa20-Poly1305 encrypt (crypto_secretbox)
        val subkey = hsalsa20(boxKey, nonce.copyOfRange(0, 16))
        val salsaNonce8 = nonce.copyOfRange(16, 24)
        val padded = ByteArray(32 + message.size)
        System.arraycopy(message, 0, padded, 32, message.size)
        val streamOut = salsa20Xor(subkey, salsaNonce8, padded)

        val polyKey = streamOut.copyOfRange(0, 32)
        val ciphertext = streamOut.copyOfRange(32, streamOut.size)

        val poly = Poly1305()
        poly.init(KeyParameter(polyKey))
        poly.update(ciphertext, 0, ciphertext.size)
        val tag = ByteArray(16)
        poly.doFinal(tag, 0)

        // 5. Final sealed box: epk (32) || tag (16) || ciphertext (message.size)
        val result = ByteArray(32 + 16 + ciphertext.size)
        System.arraycopy(ephemeralPublic, 0, result, 0, 32)
        System.arraycopy(tag, 0, result, 32, 16)
        System.arraycopy(ciphertext, 0, result, 48, ciphertext.size)

        // Wipe ephemeral secrets from memory
        ephemeralSecret.fill(0)
        sharedSecret.fill(0)
        boxKey.fill(0)
        subkey.fill(0)
        polyKey.fill(0)

        return result
    }

    private fun blake2b192(a: ByteArray, b: ByteArray): ByteArray {
        val digest = Blake2bDigest(192) // 192 bits = 24 bytes
        digest.update(a, 0, a.size)
        digest.update(b, 0, b.size)
        val out = ByteArray(24)
        digest.doFinal(out, 0)
        return out
    }

    private fun loadLE32(src: ByteArray, off: Int): Int =
        (src[off].toInt() and 0xff) or
            ((src[off + 1].toInt() and 0xff) shl 8) or
            ((src[off + 2].toInt() and 0xff) shl 16) or
            ((src[off + 3].toInt() and 0xff) shl 24)

    private fun storeLE32(dst: ByteArray, off: Int, value: Int) {
        dst[off] = (value and 0xff).toByte()
        dst[off + 1] = ((value ushr 8) and 0xff).toByte()
        dst[off + 2] = ((value ushr 16) and 0xff).toByte()
        dst[off + 3] = ((value ushr 24) and 0xff).toByte()
    }

    private fun rotl(x: Int, n: Int): Int = (x shl n) or (x ushr (32 - n))

    private fun salsa20Core(state: IntArray, addInput: Boolean): IntArray {
        val x = state.clone()
        repeat(10) {
            // Column rounds
            x[4] = x[4] xor rotl(x[0] + x[12], 7)
            x[8] = x[8] xor rotl(x[4] + x[0], 9)
            x[12] = x[12] xor rotl(x[8] + x[4], 13)
            x[0] = x[0] xor rotl(x[12] + x[8], 18)

            x[9] = x[9] xor rotl(x[5] + x[1], 7)
            x[13] = x[13] xor rotl(x[9] + x[5], 9)
            x[1] = x[1] xor rotl(x[13] + x[9], 13)
            x[5] = x[5] xor rotl(x[1] + x[13], 18)

            x[14] = x[14] xor rotl(x[10] + x[6], 7)
            x[2] = x[2] xor rotl(x[14] + x[10], 9)
            x[6] = x[6] xor rotl(x[2] + x[14], 13)
            x[10] = x[10] xor rotl(x[6] + x[2], 18)

            x[3] = x[3] xor rotl(x[15] + x[11], 7)
            x[7] = x[7] xor rotl(x[3] + x[15], 9)
            x[11] = x[11] xor rotl(x[7] + x[3], 13)
            x[15] = x[15] xor rotl(x[11] + x[7], 18)

            // Row rounds
            x[1] = x[1] xor rotl(x[0] + x[3], 7)
            x[2] = x[2] xor rotl(x[1] + x[0], 9)
            x[3] = x[3] xor rotl(x[2] + x[1], 13)
            x[0] = x[0] xor rotl(x[3] + x[2], 18)

            x[6] = x[6] xor rotl(x[5] + x[4], 7)
            x[7] = x[7] xor rotl(x[6] + x[5], 9)
            x[4] = x[4] xor rotl(x[7] + x[6], 13)
            x[5] = x[5] xor rotl(x[4] + x[7], 18)

            x[11] = x[11] xor rotl(x[10] + x[9], 7)
            x[8] = x[8] xor rotl(x[11] + x[10], 9)
            x[9] = x[9] xor rotl(x[8] + x[11], 13)
            x[10] = x[10] xor rotl(x[9] + x[8], 18)

            x[12] = x[12] xor rotl(x[15] + x[14], 7)
            x[13] = x[13] xor rotl(x[12] + x[15], 9)
            x[14] = x[14] xor rotl(x[13] + x[12], 13)
            x[15] = x[15] xor rotl(x[14] + x[13], 18)
        }
        if (addInput) {
            for (i in 0..15) x[i] += state[i]
        }
        return x
    }

    private fun buildState(key: ByteArray, nonce16: ByteArray): IntArray = intArrayOf(
        loadLE32(SIGMA, 0),
        loadLE32(key, 0),
        loadLE32(key, 4),
        loadLE32(key, 8),
        loadLE32(key, 12),
        loadLE32(SIGMA, 4),
        loadLE32(nonce16, 0),
        loadLE32(nonce16, 4),
        loadLE32(nonce16, 8),
        loadLE32(nonce16, 12),
        loadLE32(SIGMA, 8),
        loadLE32(key, 16),
        loadLE32(key, 20),
        loadLE32(key, 24),
        loadLE32(key, 28),
        loadLE32(SIGMA, 12)
    )

    private fun hsalsa20(key: ByteArray, nonce16: ByteArray): ByteArray {
        val x = salsa20Core(buildState(key, nonce16), addInput = false)
        val out = ByteArray(32)
        storeLE32(out, 0, x[0])
        storeLE32(out, 4, x[5])
        storeLE32(out, 8, x[10])
        storeLE32(out, 12, x[15])
        storeLE32(out, 16, x[6])
        storeLE32(out, 20, x[7])
        storeLE32(out, 24, x[8])
        storeLE32(out, 28, x[9])
        return out
    }

    private fun salsa20Xor(key: ByteArray, nonce8: ByteArray, input: ByteArray): ByteArray {
        val out = ByteArray(input.size)
        val counterNonce = ByteArray(16)
        System.arraycopy(nonce8, 0, counterNonce, 0, 8)
        val blockBytes = ByteArray(64)

        var offset = 0
        var counter = 0L
        while (offset < input.size) {
            storeLE32(counterNonce, 8, (counter and 0xffffffffL).toInt())
            storeLE32(counterNonce, 12, (counter ushr 32).toInt())
            val block = salsa20Core(buildState(key, counterNonce), addInput = true)
            for (i in 0..15) storeLE32(blockBytes, i * 4, block[i])
            val chunk = minOf(64, input.size - offset)
            for (i in 0 until chunk) {
                out[offset + i] = (input[offset + i].toInt() xor blockBytes[i].toInt()).toByte()
            }
            offset += chunk
            counter++
        }
        return out
    }
}

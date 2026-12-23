package com.example.core

import com.example.data.local.StoredKeystore
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Date

/**
 * Generates unique RSA-2048 signing keystores (PKCS12 stored with .jks extension,
 * natively accepted by JDK 17/21 keytool, jarsigner, apksigner, and Gradle signingConfigs).
 */
object KeystoreGenerator {

    private const val PASSWORD_CHARS =
        "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"

    fun generate(
        appLabel: String,
        alias: String = "mohasin_release",
        customPassword: String? = null
    ): StoredKeystore {
        val provider = BouncyCastleProvider()
        val random = SecureRandom()
        val cleanedPassword = customPassword?.trim().orEmpty()
        val storePassword = if (cleanedPassword.length >= 6) {
            cleanedPassword
        } else {
            randomPassword(20, random)
        }
        val keyPassword = storePassword // PKCS12 standard uses matching store/key password
        val safeAlias = alias.trim().replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "mohasin_release" }

        val keyPairGen = KeyPairGenerator.getInstance("RSA")
        keyPairGen.initialize(2048, random)
        val keyPair = keyPairGen.generateKeyPair()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - 60_000L * 60L * 24L) // 1 day back for clock skew safety
        val notAfter = Date(now + 1000L * 60L * 60L * 24L * 365L * 25L) // 25 years validity

        val safeCn = appLabel.replace(Regex("[^A-Za-z0-9 ._-]"), "").trim().ifBlank { "MohasinApp" }
        val dn = X500Name("CN=$safeCn, OU=Mobile, O=Mohasin Developer, C=BD")
        val serial = BigInteger(128, random).abs().max(BigInteger.ONE)

        val certBuilder = JcaX509v3CertificateBuilder(
            dn,
            serial,
            notBefore,
            notAfter,
            dn,
            keyPair.public
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA")
            .setProvider(provider)
            .build(keyPair.private)
        val certificate = JcaX509CertificateConverter()
            .setProvider(provider)
            .getCertificate(certBuilder.build(signer))

        val keyStore = KeyStore.getInstance("PKCS12")
        keyStore.load(null, null)
        keyStore.setKeyEntry(
            safeAlias,
            keyPair.private,
            keyPassword.toCharArray(),
            arrayOf(certificate)
        )

        val out = ByteArrayOutputStream()
        keyStore.store(out, storePassword.toCharArray())

        return StoredKeystore(
            keystoreBytes = out.toByteArray(),
            storePassword = storePassword,
            keyAlias = safeAlias,
            keyPassword = keyPassword
        )
    }

    fun computeSha256Fingerprint(stored: StoredKeystore): String {
        return runCatching {
            val ks = KeyStore.getInstance("PKCS12")
            ks.load(ByteArrayInputStream(stored.keystoreBytes), stored.storePassword.toCharArray())
            val cert = ks.getCertificate(stored.keyAlias) as? X509Certificate ?: return@runCatching ""
            val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            digest.joinToString(":") { "%02X".format(it) }
        }.getOrDefault("")
    }

    private fun randomPassword(length: Int, random: SecureRandom): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(PASSWORD_CHARS[random.nextInt(PASSWORD_CHARS.length)])
        }
        return sb.toString()
    }
}

package com.study.zazatvremote.core.wifi.driver.androidtv

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec

/**
 * Sinh và lưu trữ cặp khóa RSA-2048 cùng chứng chỉ X.509 v3 tự ký chuẩn ASN.1 DER
 * dùng cho mTLS của Android TV / Google TV Remote v2 (:6467 / :6466) và khóa ADB của Fire TV (:5555).
 */
object AndroidTvSelfSignedCert {

    data class Identity(
        val privateKey: PrivateKey,
        val certificate: X509Certificate
    )

    private val OID_SHA256_WITH_RSA = byteArrayOf(
        0x06, 0x09, 0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B,
        0x05, 0x00
    )
    private val OID_COMMON_NAME = byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x03)

    fun loadOrCreate(certDir: File?, commonName: String = "ZazaTvRemote"): Identity {
        if (certDir != null) {
            val keyFile = File(certDir, "client_pkcs8.der")
            val certFile = File(certDir, "client_x509.der")
            if (keyFile.exists() && certFile.exists()) {
                val loaded = runCatching {
                    val priv = KeyFactory.getInstance("RSA")
                        .generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                    val cert = CertificateFactory.getInstance("X.509")
                        .generateCertificate(ByteArrayInputStream(certFile.readBytes())) as X509Certificate
                    Identity(priv, cert)
                }.getOrNull()
                if (loaded != null) return loaded
            }
        }

        val kp = KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048, SecureRandom())
        }.generateKeyPair()

        val certDer = generateSelfSignedDer(kp.private, kp.public.encoded, commonName)
        val x509 = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate

        if (certDir != null) {
            runCatching {
                certDir.mkdirs()
                File(certDir, "client_pkcs8.der").writeBytes(kp.private.encoded)
                File(certDir, "client_x509.der").writeBytes(certDer)
            }
        }
        return Identity(kp.private, x509)
    }

    private fun generateSelfSignedDer(
        privateKey: PrivateKey,
        subjectPublicKeyInfoDer: ByteArray,
        commonName: String
    ): ByteArray {
        val versionExplicit0 = derTag(0xA0, derInteger(BigInteger.valueOf(2)))
        val serialBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        serialBytes[0] = (serialBytes[0].toInt() and 0x7F).toByte()
        if (serialBytes[0] == 0.toByte()) serialBytes[0] = 1
        val serialInt = derInteger(BigInteger(1, serialBytes))
        val sigAlg = derTag(0x30, OID_SHA256_WITH_RSA)
        val dn = buildX500Name(commonName)
        val validity = derTag(
            0x30,
            derTag(0x17, "250101000000Z".toByteArray(Charsets.US_ASCII)) +
                derTag(0x17, "491231235959Z".toByteArray(Charsets.US_ASCII))
        )

        val tbsContent = concat(
            versionExplicit0,
            serialInt,
            sigAlg,
            dn,
            validity,
            dn,
            subjectPublicKeyInfoDer
        )
        val tbsDer = derTag(0x30, tbsContent)

        val signatureBytes = Signature.getInstance("SHA256withRSA").run {
            initSign(privateKey)
            update(tbsDer)
            sign()
        }
        val sigBitString = derTag(0x03, byteArrayOf(0x00) + signatureBytes)
        return derTag(0x30, concat(tbsDer, sigAlg, sigBitString))
    }

    private fun buildX500Name(commonName: String): ByteArray {
        val cnUtf8 = derTag(0x0C, commonName.toByteArray(Charsets.UTF_8))
        val attrTypeAndValue = derTag(0x30, OID_COMMON_NAME + cnUtf8)
        val rdnSet = derTag(0x31, attrTypeAndValue)
        return derTag(0x30, rdnSet)
    }

    private fun derInteger(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(content.size + 8)
        out.write(tag)
        val len = content.size
        when {
            len < 128 -> out.write(len)
            len < 256 -> {
                out.write(0x81)
                out.write(len)
            }
            else -> {
                out.write(0x82)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun concat(vararg arrays: ByteArray): ByteArray {
        val total = arrays.sumOf { it.size }
        val out = ByteArrayOutputStream(total)
        for (a in arrays) out.write(a)
        return out.toByteArray()
    }
}

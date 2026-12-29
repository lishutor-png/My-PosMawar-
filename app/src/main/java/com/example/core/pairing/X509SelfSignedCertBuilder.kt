package com.example.core.pairing

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pembentuk sertifikat X.509 v3 self-signed standar (RFC 5280) murni Kotlin menggunakan
 * encoding ASN.1 DER tanpa dependensi API internal JDK (`sun.security.x509`) maupun BouncyCastle.
 * Mendukung EC P-256 (`SHA256withECDSA`) serta fallback RSA-2048 (`SHA256withRSA`).
 */
object X509SelfSignedCertBuilder {

    private val random = SecureRandom()

    data class GeneratedIdentity(
        val keyStore: KeyStore,
        val certificate: X509Certificate,
        val keyAlias: String,
    )

    fun generatePkcs12Identity(
        commonName: String,
        organization: String,
        hostIpSan: String?,
        keyAlias: String,
        storePassword: CharArray,
        validityDays: Int = 3650,
    ): GeneratedIdentity {
        val (keyPair, sigAlgName, sigAlgOid, isEc) = generateSigningKeyPair()
        val cert = createSelfSignedX509Certificate(
            keyPair = keyPair,
            sigAlgName = sigAlgName,
            sigAlgOid = sigAlgOid,
            includeNullParam = !isEc,
            commonName = commonName,
            organization = organization,
            hostIpSan = hostIpSan,
            validityDays = validityDays,
        )
        val keyStore = KeyStore.getInstance("PKCS12").apply {
            load(null, storePassword)
            setKeyEntry(keyAlias, keyPair.private, storePassword, arrayOf(cert))
        }
        return GeneratedIdentity(
            keyStore = keyStore,
            certificate = cert,
            keyAlias = keyAlias,
        )
    }

    private data class KeyBundle(
        val keyPair: KeyPair,
        val sigAlgName: String,
        val sigAlgOid: IntArray,
        val isEc: Boolean,
    )

    private fun generateSigningKeyPair(): KeyBundle {
        val ecAttempt = runCatching {
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"), random)
            val pair = kpg.generateKeyPair()
            KeyBundle(
                keyPair = pair,
                sigAlgName = "SHA256withECDSA",
                sigAlgOid = intArrayOf(1, 2, 840, 10045, 4, 3, 2),
                isEc = true,
            )
        }
        if (ecAttempt.isSuccess) return ecAttempt.getOrThrow()

        val rsaKpg = KeyPairGenerator.getInstance("RSA")
        rsaKpg.initialize(2048, random)
        return KeyBundle(
            keyPair = rsaKpg.generateKeyPair(),
            sigAlgName = "SHA256withRSA",
            sigAlgOid = intArrayOf(1, 2, 840, 113549, 1, 1, 11),
            isEc = false,
        )
    }

    private fun createSelfSignedX509Certificate(
        keyPair: KeyPair,
        sigAlgName: String,
        sigAlgOid: IntArray,
        includeNullParam: Boolean,
        commonName: String,
        organization: String,
        hostIpSan: String?,
        validityDays: Int,
    ): X509Certificate {
        val nowMs = System.currentTimeMillis()
        // Mundurkan notBefore 7 hari untuk toleransi selisih jam perangkat offline di Posyandu
        val notBefore = Date(nowMs - 7L * 86_400_000L)
        val notAfter = Date(nowMs + validityDays.toLong() * 86_400_000L)

        val serialBytes = ByteArray(16).also { random.nextBytes(it) }
        serialBytes[0] = (serialBytes[0].toInt() and 0x7F).toByte()
        if (serialBytes[0].toInt() == 0) serialBytes[0] = 1
        val serial = BigInteger(1, serialBytes)

        val sigAlgDer = encodeAlgorithmIdentifier(sigAlgOid, includeNullParam)
        val nameDer = encodeX500Name(commonName = commonName, organization = organization)
        val validityDer = encodeValidity(notBefore, notAfter)
        val spkiDer = keyPair.public.encoded
        val extensionsDer = encodeExtensions(hostIpSan)

        val tbsCertificate = derSequence(
            derContextExplicit(0, derInteger(BigInteger.valueOf(2))), // v3
            derInteger(serial),
            sigAlgDer,
            nameDer, // issuer
            validityDer,
            nameDer, // subject
            spkiDer,
            derContextExplicit(3, extensionsDer),
        )

        val signatureBytes = Signature.getInstance(sigAlgName).run {
            initSign(keyPair.private, random)
            update(tbsCertificate)
            sign()
        }

        val fullCertDer = derSequence(
            tbsCertificate,
            sigAlgDer,
            derBitString(signatureBytes),
        )

        val certFactory = CertificateFactory.getInstance("X.509")
        val parsed = certFactory.generateCertificate(ByteArrayInputStream(fullCertDer)) as X509Certificate
        parsed.verify(keyPair.public)
        return parsed
    }

    private fun encodeAlgorithmIdentifier(oid: IntArray, includeNullParam: Boolean): ByteArray {
        return if (includeNullParam) {
            derSequence(derOid(oid), byteArrayOf(0x05, 0x00))
        } else {
            derSequence(derOid(oid))
        }
    }

    private fun encodeX500Name(commonName: String, organization: String): ByteArray {
        val cnAtv = derSet(
            derSequence(
                derOid(intArrayOf(2, 5, 4, 3)),
                derUtf8String(commonName),
            ),
        )
        val orgAtv = derSet(
            derSequence(
                derOid(intArrayOf(2, 5, 4, 10)),
                derUtf8String(organization),
            ),
        )
        return derSequence(cnAtv, orgAtv)
    }

    private fun encodeValidity(notBefore: Date, notAfter: Date): ByteArray {
        return derSequence(encodeAsn1Time(notBefore), encodeAsn1Time(notAfter))
    }

    private fun encodeAsn1Time(date: Date): ByteArray {
        val utcFmt = SimpleDateFormat("yyyy", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val year = utcFmt.format(date).toInt()
        return if (year in 1950..2049) {
            val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            derTag(0x17, fmt.format(date).toByteArray(StandardCharsets.US_ASCII))
        } else {
            val fmt = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            derTag(0x18, fmt.format(date).toByteArray(StandardCharsets.US_ASCII))
        }
    }

    private fun encodeExtensions(hostIpSan: String?): ByteArray {
        val extensions = mutableListOf<ByteArray>()

        // BasicConstraints (2.5.29.19): cA = FALSE (empty SEQUENCE)
        extensions += derSequence(
            derOid(intArrayOf(2, 5, 29, 19)),
            derBoolean(true),
            derOctetString(derSequence()),
        )

        // KeyUsage (2.5.29.15): digitalSignature (bit 0) + keyEncipherment (bit 2) = 0xA0 (unused bits = 5)
        extensions += derSequence(
            derOid(intArrayOf(2, 5, 29, 15)),
            derBoolean(true),
            derOctetString(byteArrayOf(0x03, 0x02, 0x05, 0xA0.toByte())),
        )

        // ExtendedKeyUsage (2.5.29.37): id-kp-serverAuth (1.3.6.1.5.5.7.3.1)
        extensions += derSequence(
            derOid(intArrayOf(2, 5, 29, 37)),
            derOctetString(derSequence(derOid(intArrayOf(1, 3, 6, 1, 5, 5, 7, 3, 1)))),
        )

        // SubjectAlternativeName (2.5.29.17): DNS posmawar.local + loopback + optional host IPv4
        val sanItems = mutableListOf<ByteArray>()
        sanItems += derTag(0x82, "posmawar.local".toByteArray(StandardCharsets.US_ASCII))
        parseIpv4Bytes("127.0.0.1")?.let { sanItems += derTag(0x87, it) }
        hostIpSan?.let { ip ->
            parseIpv4Bytes(ip)?.let { if (ip != "127.0.0.1") sanItems += derTag(0x87, it) }
        }
        extensions += derSequence(
            derOid(intArrayOf(2, 5, 29, 17)),
            derOctetString(derSequence(*sanItems.toTypedArray())),
        )

        return derSequence(*extensions.toTypedArray())
    }

    private fun parseIpv4Bytes(ip: String): ByteArray? {
        val parts = ip.trim().split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0 until 4) {
            val v = parts[i].toIntOrNull() ?: return null
            if (v !in 0..255) return null
            bytes[i] = v.toByte()
        }
        return bytes
    }

    private fun derSequence(vararg elements: ByteArray): ByteArray = derTag(0x30, concat(*elements))
    private fun derSet(vararg elements: ByteArray): ByteArray = derTag(0x31, concat(*elements))
    private fun derOctetString(value: ByteArray): ByteArray = derTag(0x04, value)
    private fun derBoolean(value: Boolean): ByteArray = derTag(0x01, byteArrayOf(if (value) 0xFF.toByte() else 0x00))
    private fun derInteger(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())
    private fun derUtf8String(text: String): ByteArray = derTag(0x0C, text.toByteArray(StandardCharsets.UTF_8))
    private fun derBitString(bytes: ByteArray): ByteArray = derTag(0x03, byteArrayOf(0x00) + bytes)
    private fun derContextExplicit(tagNum: Int, content: ByteArray): ByteArray = derTag(0xA0 or tagNum, content)

    private fun derOid(components: IntArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(components[0] * 40 + components[1])
        for (i in 2 until components.size) {
            writeBase128(out, components[i])
        }
        return derTag(0x06, out.toByteArray())
    }

    private fun writeBase128(out: ByteArrayOutputStream, value: Int) {
        if (value == 0) {
            out.write(0)
            return
        }
        val stack = IntArray(6)
        var count = 0
        var v = value
        while (v > 0) {
            stack[count++] = v and 0x7F
            v = v ushr 7
        }
        for (i in count - 1 downTo 0) {
            var b = stack[i]
            if (i > 0) b = b or 0x80
            out.write(b)
        }
    }

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = content.size
        when {
            len < 128 -> out.write(len)
            len <= 0xFF -> {
                out.write(0x81)
                out.write(len)
            }
            len <= 0xFFFF -> {
                out.write(0x82)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x83)
                out.write((len ushr 16) and 0xFF)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun concat(vararg chunks: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        chunks.forEach { out.write(it) }
        return out.toByteArray()
    }
}

package com.example.core.pairing

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.internal.closeQuietly
import java.io.IOException
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSession
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class PinnedHttpResponse(
    val statusCode: Int,
    val body: String,
)

class TlsPinningException(
    override val message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * Pabrik klien HTTPS dengan certificate pinning ketat terhadap SHA-256 fingerprint sertifikat Host.
 * - Tidak pernah mengaktifkan `trustAll` secara global.
 * - Menolak skema HTTP plaintext secara eksplisit sebelum membuka soket.
 * - Memverifikasi kesesuaian sertifikat leaf pada `X509TrustManager` dan `HostnameVerifier`.
 */
object PinnedHttpsClientFactory {

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    fun buildPinnedClient(expectedCertFingerprintSha256: String): OkHttpClient {
        val normalizedPin = HostCertificateManager.normalizeFingerprintHex(expectedCertFingerprintSha256)
            ?: throw TlsPinningException("Fingerprint sertifikat TLS yang dipasangkan tidak valid.")

        val pinnedTrustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull()
                    ?: throw CertificateException("Server tidak mengirimkan sertifikat TLS.")
                leaf.checkValidity()
                if (!HostCertificateManager.fingerprintsMatchConstantTime(leaf, normalizedPin)) {
                    throw CertificateException(
                        "Fingerprint sertifikat TLS Host tidak cocok dengan pin QR koneksi.",
                    )
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(pinnedTrustManager), SecureRandom())
        }

        val pinnedHostnameVerifier = HostnameVerifier { _, session: SSLSession? ->
            val peerCert = runCatching {
                session?.peerCertificates?.firstOrNull() as? X509Certificate
            }.getOrNull() ?: return@HostnameVerifier false
            HostCertificateManager.fingerprintsMatchConstantTime(peerCert, normalizedPin)
        }

        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, pinnedTrustManager)
            .hostnameVerifier(pinnedHostnameVerifier)
            .protocols(listOf(Protocol.HTTP_1_1))
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun executeGet(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): PinnedHttpResponse {
        requireHttpsUrl(url)
        val reqBuilder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        return executeInternal(client, reqBuilder.build())
    }

    fun executePostJson(
        client: OkHttpClient,
        url: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap(),
    ): PinnedHttpResponse {
        requireHttpsUrl(url)
        val reqBuilder = Request.Builder()
            .url(url)
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        return executeInternal(client, reqBuilder.build())
    }

    fun executePutJson(
        client: OkHttpClient,
        url: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap(),
    ): PinnedHttpResponse {
        requireHttpsUrl(url)
        val reqBuilder = Request.Builder()
            .url(url)
            .put(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        return executeInternal(client, reqBuilder.build())
    }

    fun executeDelete(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): PinnedHttpResponse {
        requireHttpsUrl(url)
        val reqBuilder = Request.Builder()
            .url(url)
            .delete()
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        return executeInternal(client, reqBuilder.build())
    }

    fun requireHttpsUrl(url: String) {
        if (!url.trim().startsWith("https://", ignoreCase = true)) {
            throw TlsPinningException(
                "Koneksi tidak terenkripsi (HTTP) ditolak. Pairing dan autentikasi hanya diizinkan melalui HTTPS.",
            )
        }
    }

    private fun executeInternal(client: OkHttpClient, request: Request): PinnedHttpResponse {
        try {
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                return PinnedHttpResponse(
                    statusCode = response.code,
                    body = bodyStr,
                )
            }
        } catch (ex: SSLPeerUnverifiedException) {
            throw TlsPinningException(
                "Verifikasi identitas sertifikat Host gagal: sertifikat server tidak cocok.",
                ex,
            )
        } catch (ex: javax.net.ssl.SSLException) {
            val validityError = findCertificateValidityError(ex)
            if (validityError != null) {
                throw TlsPinningException(
                    "Tanggal/jam HP Kader dan HP Host tidak cocok sehingga sertifikat TLS belum berlaku atau kedaluwarsa. Samakan waktu kedua perangkat lalu coba lagi.",
                    ex,
                )
            }
            throw TlsPinningException(
                "Koneksi TLS ke server Host gagal atau sertifikat tidak cocok: ${ex.message ?: "kesalahan SSL"}",
                ex,
            )
        }
    }

    private fun findCertificateValidityError(throwable: Throwable?): Throwable? {
        var current = throwable
        var depth = 0
        while (current != null && depth < 8) {
            if (current is CertificateNotYetValidException || current is CertificateExpiredException) {
                return current
            }
            current = current.cause
            depth++
        }
        return null
    }
}

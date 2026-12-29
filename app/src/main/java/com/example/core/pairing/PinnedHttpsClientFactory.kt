package com.example.core.pairing

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.example.core.hostserver.HostServerConstants
import com.example.core.hostserver.LocalHostAuthGuard
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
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

data class LocalNetworkDiagnostic(
    val hasWifiOrEthernet: Boolean,
    val hasCellularActive: Boolean,
    val localIpv4Addresses: List<String>,
    val sameSubnetWithTarget: Boolean,
    val matchedNetwork: Network?,
    val summary: String,
)

data class PairingDiagnosticReport(
    val ok: Boolean,
    val summaryTitle: String,
    val detailMessage: String,
    val stepNetworkOk: Boolean,
    val stepTcpOk: Boolean,
    val stepTlsHealthOk: Boolean,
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
 * - Untuk alamat IP privat LAN (`10.x`/`172.16-31.x`/`192.168.x`), otomatis mengikat soket
 *   ke jaringan Wi-Fi/Ethernet aktif agar tetap terkoneksi meski Wi-Fi tanpa internet & data seluler aktif.
 */
object PinnedHttpsClientFactory {

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private const val DIAGNOSTIC_TCP_TIMEOUT_MS = 5_000

    @Volatile
    private var appContextRef: Context? = null

    fun configureLocalNetworkContext(context: Context) {
        appContextRef = context.applicationContext
    }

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

    fun describeLocalNetworkForHost(targetIp: String): LocalNetworkDiagnostic {
        val ctx = appContextRef
        var hasWifi = false
        var hasCellular = false
        val ipv4s = LinkedHashSet<String>()
        var sameSubnetNetwork: Network? = null
        var anyWifiNetwork: Network? = null
        val targetPrefix = ipv4Prefix24(targetIp)

        if (ctx != null) {
            runCatching {
                val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                if (cm != null) {
                    @Suppress("DEPRECATION")
                    val networks = cm.allNetworks
                    for (net in networks) {
                        val caps = cm.getNetworkCapabilities(net) ?: continue
                        val isWifiOrEth = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                            hasCellular = true
                        }
                        if (!isWifiOrEth) continue
                        hasWifi = true
                        if (anyWifiNetwork == null) {
                            anyWifiNetwork = net
                        }
                        val linkProps = cm.getLinkProperties(net)
                        val netIpv4s = linkProps?.linkAddresses
                            ?.mapNotNull { it.address as? Inet4Address }
                            ?.filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                            ?.mapNotNull { it.hostAddress }
                            .orEmpty()
                        for (ip in netIpv4s) {
                            ipv4s.add(ip)
                            if (targetPrefix != null && ipv4Prefix24(ip) == targetPrefix) {
                                sameSubnetNetwork = net
                            }
                        }
                    }
                }
            }
        }

        // Fallback baca NetworkInterface untuk hotspot/tethering lokal atau pengujian JVM
        if (ipv4s.isEmpty()) {
            runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces()
                while (ifaces != null && ifaces.hasMoreElements()) {
                    val iface = ifaces.nextElement()
                    if (!iface.isUp || iface.isLoopback) continue
                    val addrs = iface.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement() as? Inet4Address ?: continue
                        if (addr.isLoopbackAddress || addr.isLinkLocalAddress) continue
                        val host = addr.hostAddress ?: continue
                        if (LocalHostAuthGuard.isPrivateSiteLocalIpv4(host)) {
                            ipv4s.add(host)
                        }
                    }
                }
            }
        }

        val sameSubnet = targetPrefix != null && ipv4s.any { ipv4Prefix24(it) == targetPrefix }
        val matched = sameSubnetNetwork ?: anyWifiNetwork
        val ipLabel = if (ipv4s.isEmpty()) "belum ada IP lokal" else ipv4s.joinToString(", ")
        val summary = buildString {
            append("Jaringan Kader: ")
            if (hasWifi) append("Wi-Fi/LAN aktif") else append("Wi-Fi tidak terdeteksi")
            append(" ($ipLabel)")
            if (sameSubnet) {
                append(" • satu subnet dengan Host")
            } else if (targetPrefix != null && ipv4s.isNotEmpty()) {
                append(" • BEDA subnet dari Host ($targetPrefix.x)")
            }
            if (hasCellular) {
                append(" • Data seluler aktif (rute LAN diprioritaskan ke Wi-Fi)")
            }
        }
        return LocalNetworkDiagnostic(
            hasWifiOrEthernet = hasWifi,
            hasCellularActive = hasCellular,
            localIpv4Addresses = ipv4s.toList(),
            sameSubnetWithTarget = sameSubnet,
            matchedNetwork = matched,
            summary = summary,
        )
    }

    fun diagnoseHostReachability(payload: HostPairingQrPayload): PairingDiagnosticReport {
        val targetIp = payload.ipAddress.trim()
        val targetPort = payload.port
        val netDiag = describeLocalNetworkForHost(targetIp)
        val lines = mutableListOf<String>()
        lines.add("1. ${netDiag.summary}")

        // Langkah 2: Uji jangkauan TCP ke IP:port Host
        val tcpResult = tryTcpConnect(targetIp, targetPort, netDiag.matchedNetwork?.socketFactory)
        if (!tcpResult.first) {
            val tcpReason = tcpResult.second
            lines.add("2. Koneksi TCP ke $targetIp:$targetPort GAGAL ($tcpReason).")
            val hint = buildNetworkTroubleshootingHint(
                targetIp = targetIp,
                targetPort = targetPort,
                error = tcpResult.third,
                netDiag = netDiag,
            )
            lines.add("3. Pemeriksaan HTTPS belum dijalankan karena port Host tidak terjangkau.")
            lines.add("Saran: $hint")
            return PairingDiagnosticReport(
                ok = false,
                summaryTitle = "Server Host belum terjangkau di $targetIp:$targetPort",
                detailMessage = lines.joinToString("\n"),
                stepNetworkOk = netDiag.hasWifiOrEthernet || netDiag.sameSubnetWithTarget,
                stepTcpOk = false,
                stepTlsHealthOk = false,
            )
        }
        lines.add("2. Koneksi TCP ke $targetIp:$targetPort BERHASIL (${tcpResult.second}).")

        // Langkah 3: Handshake HTTPS TLS + pin SHA-256 + GET /api/v1/health
        val pinnedClient = try {
            buildPinnedClient(payload.certFingerprintSha256)
        } catch (ex: TlsPinningException) {
            lines.add("3. Pin sertifikat pada QR tidak valid: ${ex.message}")
            return PairingDiagnosticReport(
                ok = false,
                summaryTitle = "Pin sertifikat QR tidak valid",
                detailMessage = lines.joinToString("\n"),
                stepNetworkOk = true,
                stepTcpOk = true,
                stepTlsHealthOk = false,
            )
        }

        val url = "${HostServerConstants.PROTOCOL_SCHEME}://$targetIp:$targetPort${HostServerConstants.API_BASE_PATH}/health"
        return try {
            val resp = executeGet(client = pinnedClient, url = url)
            val json = runCatching { JSONObject(resp.body) }.getOrNull()
            if (resp.statusCode in 200..299 && json != null) {
                val status = json.optString("status", "UNKNOWN")
                val dbStatus = json.optString("databaseStatus", "-")
                lines.add("3. HTTPS TLS & pin SHA-256 COCOK (HTTP ${resp.statusCode}, status=$status, db=$dbStatus).")
                PairingDiagnosticReport(
                    ok = status == "UP",
                    summaryTitle = if (status == "UP") {
                        "Host Siap Pairing ($targetIp:$targetPort)"
                    } else {
                        "Host merespons tetapi status: $status"
                    },
                    detailMessage = lines.joinToString("\n"),
                    stepNetworkOk = true,
                    stepTcpOk = true,
                    stepTlsHealthOk = status == "UP",
                )
            } else {
                val errCode = json?.optString("error", "HTTP_${resp.statusCode}") ?: "HTTP_${resp.statusCode}"
                val errMsg = json?.optString("message", resp.body.take(120)) ?: resp.body.take(120)
                lines.add("3. HTTPS terhubung, namun Host menolak ($errCode / HTTP ${resp.statusCode}): $errMsg")
                PairingDiagnosticReport(
                    ok = false,
                    summaryTitle = "Host menolak permintaan (HTTP ${resp.statusCode})",
                    detailMessage = lines.joinToString("\n"),
                    stepNetworkOk = true,
                    stepTcpOk = true,
                    stepTlsHealthOk = false,
                )
            }
        } catch (ex: TlsPinningException) {
            lines.add("3. Verifikasi HTTPS TLS GAGAL: ${ex.message}")
            PairingDiagnosticReport(
                ok = false,
                summaryTitle = "Verifikasi sertifikat TLS gagal",
                detailMessage = lines.joinToString("\n"),
                stepNetworkOk = true,
                stepTcpOk = true,
                stepTlsHealthOk = false,
            )
        } catch (ex: Exception) {
            val hint = formatConnectionFailureMessage(targetIp, targetPort, ex)
            lines.add("3. Pemeriksaan HTTPS GAGAL: $hint")
            PairingDiagnosticReport(
                ok = false,
                summaryTitle = "Gagal membaca status HTTPS Host",
                detailMessage = lines.joinToString("\n"),
                stepNetworkOk = true,
                stepTcpOk = true,
                stepTlsHealthOk = false,
            )
        }
    }

    fun formatConnectionFailureMessage(
        targetIp: String,
        targetPort: Int,
        ex: Throwable,
    ): String {
        val netDiag = describeLocalNetworkForHost(targetIp)
        val hint = buildNetworkTroubleshootingHint(targetIp, targetPort, ex, netDiag)
        return "Tidak dapat terhubung aman ke Host ($targetIp:$targetPort): $hint"
    }

    private fun buildNetworkTroubleshootingHint(
        targetIp: String,
        targetPort: Int,
        error: Throwable?,
        netDiag: LocalNetworkDiagnostic,
    ): String {
        val subnetWarning = if (netDiag.localIpv4Addresses.isNotEmpty() && !netDiag.sameSubnetWithTarget) {
            " IP Kader (${netDiag.localIpv4Addresses.joinToString(", ")}) berbeda subnet dari Host ($targetIp)."
        } else {
            ""
        }
        val cellularWarning = if (netDiag.hasCellularActive) {
            " Jika Wi-Fi tidak ada internet, matikan sementara data seluler lalu coba lagi."
        } else {
            ""
        }
        return when (error) {
            is SocketTimeoutException ->
                "waktu habis (timeout).$subnetWarning Pastikan HP Kader & Host di Wi-Fi/hotspot yang sama, matikan fitur AP/Client Isolation pada router, dan pastikan IP Host masih $targetIp.$cellularWarning"
            is ConnectException ->
                "koneksi ditolak oleh $targetIp:$targetPort.$subnetWarning Pastikan Server Host berstatus AKTIF/RUNNING dan port $targetPort sesuai dengan layar Host.$cellularWarning"
            is NoRouteToHostException ->
                "tidak ada rute jaringan ke $targetIp.$subnetWarning Pastikan kedua perangkat terhubung ke Wi-Fi/hotspot yang sama.$cellularWarning"
            is UnknownHostException ->
                "alamat Host '$targetIp' tidak dapat dikenali. Perbarui/pindai ulang QR terbaru dari HP Host."
            else -> {
                val detail = error?.message?.takeIf { it.isNotBlank() } ?: "jaringan tidak terjangkau"
                "$detail.$subnetWarning$cellularWarning"
            }
        }
    }

    private fun tryTcpConnect(
        host: String,
        port: Int,
        preferredSocketFactory: SocketFactory?,
    ): Triple<Boolean, String, Throwable?> {
        val firstAttempt = connectSocketOnce(host, port, preferredSocketFactory)
        if (firstAttempt.first || preferredSocketFactory == null) {
            return firstAttempt
        }
        // Coba ulang melalui rute default bila hotspot/tether tidak terdeteksi sebagai TRANSPORT_WIFI
        return connectSocketOnce(host, port, null)
    }

    private fun connectSocketOnce(
        host: String,
        port: Int,
        socketFactory: SocketFactory?,
    ): Triple<Boolean, String, Throwable?> {
        val socket = try {
            socketFactory?.createSocket() ?: Socket()
        } catch (ex: Exception) {
            return Triple(false, ex.message ?: "gagal membuat soket", ex)
        }
        return try {
            val startMs = System.currentTimeMillis()
            socket.connect(InetSocketAddress(host, port), DIAGNOSTIC_TCP_TIMEOUT_MS)
            val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            Triple(true, "${elapsedMs} ms", null)
        } catch (ex: Exception) {
            val label = when (ex) {
                is SocketTimeoutException -> "timeout ${DIAGNOSTIC_TCP_TIMEOUT_MS / 1000} detik"
                is ConnectException -> "koneksi ditolak (${ex.message ?: "refused"})"
                is NoRouteToHostException -> "tidak ada rute (${ex.message ?: "no route"})"
                else -> ex.message ?: ex.javaClass.simpleName
            }
            Triple(false, label, ex)
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun ipv4Prefix24(ip: String): String? {
        val parts = ip.trim().split('.')
        if (parts.size != 4) return null
        if (parts.any { it.toIntOrNull() !in 0..255 }) return null
        return "${parts[0]}.${parts[1]}.${parts[2]}"
    }

    private fun resolveWifiSocketFactoryForHost(host: String): SocketFactory? {
        if (!LocalHostAuthGuard.isPrivateSiteLocalIpv4(host)) return null
        return runCatching {
            describeLocalNetworkForHost(host).matchedNetwork?.socketFactory
        }.getOrNull()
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
        val wifiSocketFactory = resolveWifiSocketFactoryForHost(request.url.host)
        if (wifiSocketFactory != null) {
            val wifiBoundClient = client.newBuilder()
                .socketFactory(wifiSocketFactory)
                .build()
            try {
                return performCall(wifiBoundClient, request)
            } catch (ex: TlsPinningException) {
                throw ex
            } catch (_: IOException) {
                // Fallback sekali lewat rute default (tetap HTTPS + pin SHA-256) bila interface hotspot/tether khusus
                return performCall(client, request)
            }
        }
        return performCall(client, request)
    }

    private fun performCall(client: OkHttpClient, request: Request): PinnedHttpResponse {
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

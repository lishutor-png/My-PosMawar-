package com.example.core.hostserver

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.response.respondText
import org.json.JSONObject

sealed class HostAuthValidationResult {
    data class Allowed(val clientId: String, val role: String = "CLIENT") : HostAuthValidationResult()
    data class Denied(
        val reason: String,
        val errorCode: String = "UNAUTHORIZED",
        val httpStatus: Int = 401,
    ) : HostAuthValidationResult()
}

/**
 * Kontrak autentikasi untuk endpoint lanjutan Host–Client (Tahap 5B+).
 * Memvalidasi Bearer access token perangkat Client aktif terhadap penyimpanan terenkripsi & DB Host.
 */
fun interface HostAuthValidator {
    fun validate(authorizationHeader: String?, remoteHost: String): HostAuthValidationResult
}

class Stage5AFailClosedAuthValidator : HostAuthValidator {
    override fun validate(authorizationHeader: String?, remoteHost: String): HostAuthValidationResult {
        return HostAuthValidationResult.Denied(
            reason = "Autentikasi perangkat Client dan pairing QR belum diaktifkan.",
            errorCode = "UNAUTHORIZED",
            httpStatus = 401,
        )
    }
}

object LocalHostAuthGuard {

    fun isPrivateSiteLocalIpv4(ip: String): Boolean {
        val parts = ip.trim().split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false

        val first = octets[0]
        val second = octets[1]
        return first == 10 ||
            (first == 172 && second in 16..31) ||
            (first == 192 && second == 168)
    }

    internal fun normalizeHost(rawHost: String?): String {
        var host = rawHost?.trim()?.lowercase().orEmpty()
        if (host.startsWith("/")) {
            host = host.removePrefix("/")
        }
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length - 1)
        }
        host = host.substringBefore('%').trim()
        // Unwrap IPv4-mapped IPv6 (dotted: ::ffff:192.168.43.12 atau hex: ::ffff:c0a8:2b0c)
        val mappedSuffix = when {
            host.startsWith("::ffff:") -> host.removePrefix("::ffff:")
            host.startsWith("0:0:0:0:0:ffff:") -> host.removePrefix("0:0:0:0:0:ffff:")
            else -> null
        }
        if (mappedSuffix != null) {
            host = parseHexIpv4Pair(mappedSuffix) ?: mappedSuffix
        }
        return host
    }

    private fun parseHexIpv4Pair(value: String): String? {
        val parts = value.split(':')
        if (parts.size != 2) return null
        val high = parts[0].toIntOrNull(16) ?: return null
        val low = parts[1].toIntOrNull(16) ?: return null
        if (high !in 0..0xFFFF || low !in 0..0xFFFF) return null
        val b1 = (high ushr 8) and 0xFF
        val b2 = high and 0xFF
        val b3 = (low ushr 8) and 0xFF
        val b4 = low and 0xFF
        return "$b1.$b2.$b3.$b4"
    }

    fun isAllowedLocalIpv4OrLoopback(rawHost: String?): Boolean {
        val host = normalizeHost(rawHost)
        if (host.isEmpty()) return false
        if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "0:0:0:0:0:0:0:1") {
            return true
        }
        return isPrivateSiteLocalIpv4(host)
    }

    internal fun isAllowedLocalSocketAddress(rawHost: String?): Boolean {
        val host = normalizeHost(rawHost)
        if (host == "0.0.0.0" || host == "::" || host == "0:0:0:0:0:0:0:0") {
            return true
        }
        return isAllowedLocalIpv4OrLoopback(host)
    }

    /**
     * Mengambil IP numerik soket klien langsung dari `call.request.local.remoteAddress`
     * (Netty `InetSocketAddress.getHostString()`), TANPA reverse-DNS lookup ke router
     * yang sering mengembalikan hostname seperti "redmi-note-12" dan TANPA mempercayai
     * header `X-Forwarded-For` yang bisa dipalsukan.
     */
    internal fun resolveSocketRemoteIp(call: ApplicationCall): String {
        val rawAddr = call.request.local.remoteAddress
        return normalizeHost(rawAddr)
    }

    internal fun resolveSocketLocalIp(call: ApplicationCall): String {
        val rawAddr = call.request.local.localAddress
        return normalizeHost(rawAddr)
    }

    fun installSecurityMiddleware(
        application: Application,
        authValidator: HostAuthValidator,
        onAuthDenied: ((path: String, remoteHost: String, reason: String) -> Unit)? = null,
    ) {
        application.intercept(ApplicationCallPipeline.Plugins) {
            val remoteHost = resolveSocketRemoteIp(call)
            val localHost = resolveSocketLocalIp(call)

            if (!isAllowedLocalIpv4OrLoopback(remoteHost) || !isAllowedLocalSocketAddress(localHost)) {
                val path = call.request.local.uri.substringBefore('?')
                val normalizedRemote = remoteHost.ifEmpty { "unknown" }
                val normalizedLocal = localHost.ifEmpty { "unknown" }
                onAuthDenied?.invoke(
                    path,
                    normalizedRemote,
                    "FORBIDDEN_NON_LOCAL_NETWORK (remote=$normalizedRemote, local=$normalizedLocal)",
                )
                val payload = JSONObject().apply {
                    put("error", "FORBIDDEN_NON_LOCAL_NETWORK")
                    put("message", "Akses hanya diizinkan melalui jaringan lokal Host PosMawar (remote: $normalizedRemote).")
                    put("apiVersion", HostServerConstants.API_VERSION)
                }.toString()
                call.respondText(
                    text = payload,
                    contentType = ContentType.Application.Json,
                    status = HttpStatusCode.Forbidden,
                )
                finish()
                return@intercept
            }

            val path = call.request.local.uri.substringBefore('?')
            if (isAdminOnlyPath(path)) {
                // Endpoint administratif pairing hanya boleh dikelola langsung di HP Host; Client dilarang menyetujui/mencabut diri sendiri
                val authHeader = call.request.headers["Authorization"]
                val isKnownClient = authHeader != null &&
                    authValidator.validate(authHeader, remoteHost) is HostAuthValidationResult.Allowed
                val status = if (isKnownClient) HttpStatusCode.Forbidden else HttpStatusCode.Unauthorized
                val reason = if (isKnownClient) {
                    "Perangkat Client tidak memiliki izin mengakses endpoint administratif Host ($path)."
                } else {
                    "Otorisasi administratif Host hanya tersedia langsung pada perangkat Host ($path)."
                }
                onAuthDenied?.invoke(path, remoteHost, reason)
                val payload = JSONObject().apply {
                    put("error", if (isKnownClient) "FORBIDDEN_HOST_ADMIN_ONLY" else "UNAUTHORIZED_ADMIN")
                    put("message", reason)
                    put("apiVersion", HostServerConstants.API_VERSION)
                }.toString()
                call.respondText(
                    text = payload,
                    contentType = ContentType.Application.Json,
                    status = status,
                )
                finish()
                return@intercept
            }

            if (isClientAuthenticatedPath(path)) {
                val authHeader = call.request.headers["Authorization"]
                when (val result = authValidator.validate(authHeader, remoteHost)) {
                    is HostAuthValidationResult.Allowed -> Unit
                    is HostAuthValidationResult.Denied -> {
                        onAuthDenied?.invoke(path, remoteHost, "${result.errorCode}: ${result.reason}")
                        val payload = JSONObject().apply {
                            put("error", result.errorCode)
                            put("message", result.reason)
                            put("apiVersion", HostServerConstants.API_VERSION)
                        }.toString()
                        call.respondText(
                            text = payload,
                            contentType = ContentType.Application.Json,
                            status = HttpStatusCode.fromValue(result.httpStatus),
                        )
                        finish()
                        return@intercept
                    }
                }
            }
        }
    }

    private fun isAdminOnlyPath(path: String): Boolean {
        return path.startsWith("${HostServerConstants.API_BASE_PATH}/admin")
    }

    internal fun isClientAuthenticatedPath(path: String): Boolean {
        val base = HostServerConstants.API_BASE_PATH
        val measPrefix = "$base/measurements/"
        val examPrefix = "$base/examinations/"
        val partPrefix = "$base/participants/"
        return path.startsWith("$base/client") ||
            path.startsWith("$base/sync") ||
            path.startsWith("$base/user-auth") ||
            path.startsWith("$base/users") ||
            path.startsWith("$base/roles") ||
            path.startsWith("$base/audit") ||
            path.startsWith("$base/sessions") ||
            path.startsWith("$base/visits") ||
            path.startsWith("$base/services") ||
            path.startsWith("$base/followups") ||
            path.startsWith("$base/referrals") ||
            path == "$base/participants" ||
            path.startsWith("$base/families") ||
            (path.startsWith(measPrefix) && path.length > measPrefix.length) ||
            (path.startsWith(examPrefix) && path.length > examPrefix.length) ||
            (path.startsWith(partPrefix) && (
                path.endsWith("/measurements") ||
                    path.endsWith("/examinations") ||
                    path.endsWith("/services") ||
                    path.endsWith("/followups")
                ))
    }
}

package com.example.data.local.common

import java.util.Locale
import java.util.UUID

object IdGenerator {
    const val PARTICIPANT_QR_PREFIX = "POSMAWAR:PID:"

    fun newPermanentId(prefix: String? = null): String {
        val raw = UUID.randomUUID().toString()
        return if (prefix.isNullOrBlank()) raw else "${prefix}_$raw"
    }

    fun newParticipantQrToken(): String {
        val randomHex = UUID.randomUUID().toString().replace("-", "")
        return "$PARTICIPANT_QR_PREFIX$randomHex"
    }

    fun normalizeText(value: String): String {
        return value.trim()
            .replace(Regex("\\s+"), " ")
            .lowercase(Locale.ROOT)
    }

    fun normalizeNik(nik: String?): String? {
        val cleaned = nik?.trim()?.replace(Regex("[^0-9]"), "")
        return cleaned?.takeIf { it.isNotEmpty() }
    }

    fun normalizePhone(phone: String): String {
        val trimmed = phone.trim().replace(Regex("[\\s-]"), "")
        return when {
            trimmed.startsWith("+62") -> "0" + trimmed.removePrefix("+62")
            trimmed.startsWith("62") && trimmed.length >= 10 -> "0" + trimmed.removePrefix("62")
            else -> trimmed
        }
    }
}

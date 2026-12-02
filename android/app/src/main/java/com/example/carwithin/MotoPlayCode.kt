package com.example.carwithin

import com.google.zxing.BarcodeFormat
import com.google.zxing.Result
import com.google.zxing.client.result.WifiResultParser
import java.net.URI
import java.net.URLDecoder

internal sealed interface MotoPlayCode {
    enum class Security { OPEN, WPA2, WPA3 }

    class Hotspot(val ssid: String, val password: String, val security: Security, val hidden: Boolean) : MotoPlayCode
    data object Direct : MotoPlayCode
    data object PhoneHotspot : MotoPlayCode
    data object Unrecognized : MotoPlayCode

    companion object {
        fun parse(scanned: String): MotoPlayCode {
            val text = scanned.trim()
            if (text.length !in 1..4096) return Unrecognized
            if (text.startsWith("WIFI:")) {
                val result = WifiResultParser().parse(Result(text, null, null, BarcodeFormat.QR_CODE))
                    ?: return Unrecognized
                return hotspot(result.ssid, result.password.orEmpty(), result.networkEncryption, result.isHidden)
            }
            if (text.matches(Regex("(?i)CARBIT[0-9a-f]{12}"))) return PhoneHotspot
            val uri = runCatching { URI(text) }.getOrNull() ?: return Unrecognized
            if (uri.scheme?.lowercase() !in listOf("http", "https") || uri.host.isNullOrBlank()) return Unrecognized
            val parameters = runCatching {
                uri.rawQuery.orEmpty().split('&').mapNotNull { part ->
                    val key = part.substringBefore('=').lowercase()
                    if ('=' !in part || key !in setOf("ssid", "pwd", "auth", "action", "mac", "bm")) null
                    else key to URLDecoder.decode(part.substringAfter('='), Charsets.UTF_8.name())
                }.toMap()
            }.getOrElse { return Unrecognized }
            val mode = parameters["action"]?.toIntOrNull() ?: 0
            if (mode and 3 == 0) {
                if (mode and 8 != 0) return Direct
                if (mode and 128 != 0 || (parameters["ssid"].isNullOrEmpty() && "bm" in parameters)) return PhoneHotspot
            }
            val ssid = parameters["ssid"] ?: return Unrecognized
            val password = parameters["pwd"].orEmpty()
            val auth = parameters["auth"] ?: if (password.isEmpty()) "" else "WPA2"
            return hotspot(ssid, password, auth, false)
        }

        private fun hotspot(ssid: String, password: String, auth: String, hidden: Boolean): MotoPlayCode {
            if (ssid.isBlank() || ssid.toByteArray().size > 32 || ssid.any { it.isISOControl() }) return Unrecognized
            val security = when (auth.lowercase()) {
                "nopass", "open", "none" -> Security.OPEN
                "wpa", "wpa2", "wpa-psk", "wpa2-psk", "wpa/wpa2" -> Security.WPA2
                "wpa3", "wpa3-sae", "sae" -> Security.WPA3
                else -> return Unrecognized
            }
            if (security != Security.OPEN && (password.length !in 8..63 || password.any { it !in ' '..'~' })) return Unrecognized
            return Hotspot(ssid, if (security == Security.OPEN) "" else password, security, hidden)
        }
    }
}

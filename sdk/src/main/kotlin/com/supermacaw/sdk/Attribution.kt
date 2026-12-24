package com.supermacaw.sdk

import java.net.URI
import java.net.URLDecoder

internal val uuid = Regex("[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[1-8][a-fA-F0-9]{3}-[89abAB][a-fA-F0-9]{3}-[a-fA-F0-9]{12}")
private val reference = Regex("[a-zA-Z0-9_-]{2,128}")
private val host = Regex("(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}")

internal class Settings(val key: String, linkHost: String?, val test: Boolean) {
    val scope = (if (test) "test-" else "live-") + key
    val linkHost = linkHost?.lowercase()

    init {
        if (!Regex("smpk_[a-f0-9]{48}").matches(key) ||
            (this.linkHost != null && (this.linkHost.length > 253 || !host.matches(this.linkHost)))
        ) throw SuperMacawException(ErrorCode.CONFIGURATION)
    }
}

internal class Evidence(val field: String, val value: String)

internal fun redeemEvidence(input: String): Evidence {
    val value = input.trim()
    if (!reference.matches(value)) throw SuperMacawException(ErrorCode.INPUT)
    return Evidence(if (uuid.matches(value)) "clickId" else "ref", value)
}

internal fun fromLink(url: String?, settings: Settings): Evidence? {
    if (url == null || url.length > 4096) return null
    val uri = try { URI(url) } catch (_: java.net.URISyntaxException) { return null }
    if (!"https".equals(uri.scheme, true) || uri.host == null || uri.rawAuthority != uri.host) return null
    val key = settings.key
    val app = uri.host.lowercase() == settings.linkHost && uri.rawPath == "/sm/" + key
    val preview = settings.test && uri.host.equals("api.supermacaw.com", true) &&
        uri.rawPath == "/api/mobile/r/" + key
    return if (app || preview) parseQuery(uri.rawQuery ?: return null, true) else null
}

internal fun fromPlay(raw: String): Evidence? = if (raw.length <= 4096) parseQuery(raw, false) else null

private fun parseQuery(raw: String, allowRef: Boolean): Evidence? {
    var found: Evidence? = null
    try {
        for (part in raw.split('&')) {
            val field = URLDecoder.decode(part.substringBefore('='), "UTF-8")
            if (field != "ref" && field != "sm_click") continue
            if (found != null) return null
            val token = URLDecoder.decode(part.substringAfter('=', ""), "UTF-8")
            found = when {
                field == "sm_click" && uuid.matches(token) -> Evidence("clickId", token)
                field == "ref" && allowRef && reference.matches(token) -> Evidence("ref", token)
                else -> return null
            }
        }
    } catch (_: IllegalArgumentException) {
        return null
    }
    return found
}

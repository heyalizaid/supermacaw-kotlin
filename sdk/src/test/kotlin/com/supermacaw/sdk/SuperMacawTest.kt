package com.supermacaw.sdk

import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SuperMacawTest {
    @get:Rule val folder = TemporaryFolder()
    private val key = "smpk_" + "a".repeat(48)
    private val click = UUID.randomUUID().toString()
    private val host = "go.example.com"
    private val url = "https://$host/sm/$key?ref=partner"
    private val settings = Settings(key, host, false)
    private val sent = mutableListOf<String>()
    private var consent = true
    private var playCalls = 0
    private var referrer: String? = "sm_click=$click&unrelated=private"
    private val storage = InstallationStore { folder.root }

    private fun receipt(body: String): Response {
        val event = JSONObject(body)
        val attributed = event.has("clickId") || event.has("ref")
        return Response(200, JSONObject()
            .put("installId", event.getString("installId"))
            .put("clickId", if (attributed) click else JSONObject.NULL)
            .put("attributed", attributed)
            .put("firstOpen", true)
            .put("verified", false)
            .toString())
    }

    private fun client(
        config: Settings = settings,
        handler: (String) -> Response = ::receipt,
    ) = SuperMacaw(
        config, { consent }, storage,
        PlayReferrer { playCalls++; referrer },
        Transport { header, body ->
            assertEquals(config.key, header)
            sent.add(body)
            handler(body)
        }
    )

    private suspend fun fails(code: ErrorCode, call: suspend () -> Unit): SuperMacawException {
        try {
            call()
            error("Expected $code")
        } catch (err: SuperMacawException) {
            assertEquals(code, err.code)
            return err
        }
    }

    @Test fun exactHttpsLinksAndPlayTokens() {
        assertEquals("partner", fromLink(url + "&source=other#private", settings)?.value)
        assertEquals(click, fromPlay("sm_click=$click")?.value)
        assertNull(fromPlay("ref=partner"))
        assertNull(fromPlay("sm_click=$click&sm_click=$click"))
        assertNull(fromPlay("sm_click=abc"))
        for (invalid in listOf(
            url.replace("https:", "http:"), url.replace(host, "other.$host"),
            url.replace(host, "$host:443"), url.replace(host, "name@$host"),
            url.replace("/sm/", "/sm/../sm/"), url.replace(key, "other"),
            url + "&ref=second", url + "&%72ef=second", url + "&sm_click=$click",
            url + "%2F", url + "%", url + "x".repeat(4097),
        )) assertNull(fromLink(invalid, settings))
        val preview = "https://api.supermacaw.com/api/mobile/r/$key?ref=test"
        assertNull(fromLink(preview, settings))
        assertEquals("test", fromLink(preview, Settings(key, null, true))?.value)
    }

    @Test fun inputAndConsentFailuresHaveNoSideEffects() = runBlocking<Unit> {
        fails(ErrorCode.CONFIGURATION) { Settings("private", host, false) }
        fails(ErrorCode.CONFIGURATION) { Settings(key, "https://$host", false) }
        val sdk = client()
        fails(ErrorCode.INPUT) { sdk.identify("name@example.com") }
        fails(ErrorCode.INPUT) { sdk.track("not valid") }
        fails(ErrorCode.INPUT) { sdk.redeem("a") }
        consent = false
        fails(ErrorCode.CONSENT) { sdk.installId() }
        fails(ErrorCode.CONSENT) { sdk.start() }
        fails(ErrorCode.CONSENT) { sdk.signup("user") }
        assertTrue(folder.root.listFiles()!!.isEmpty())
        assertEquals(0, playCalls)
        assertTrue(sent.isEmpty())
    }

    @Test fun coldLaunchPrecedesWarmLinkAndAccountEvents() = runBlocking<Unit> {
        val sdk = client()
        val first = sdk.startUrl(url + "&payload=private")
        assertTrue(first.attributed)
        assertEquals(0, playCalls)
        assertNull(sdk.handleURL("https://example.com/other"))
        sdk.handleURL(url)
        sdk.identify("app_1:user")
        sdk.signup("app_1:user")
        sdk.track("completed_tutorial")
        sdk.redeem(click)
        sdk.redeem(" manual_code ")
        val events = sent.map { JSONObject(it) }
        assertEquals(listOf("open","open","identify","signup","event","open","open"), events.map { it.getString("type") })
        assertEquals("partner", events[0].getString("ref"))
        assertEquals("app_1:user", events[2].getString("customerId"))
        assertEquals("completed_tutorial", events[4].getString("name"))
        assertEquals(click, events[5].getString("clickId"))
        assertEquals("manual_code", events[6].getString("ref"))
        assertTrue(events.all { it.getString("platform") == "android" && !it.getBoolean("test") })
        assertTrue(events.all { it.getString("installId") == first.installId })
        assertEquals(sent.size, events.map { it.getString("eventId") }.toSet().size)
        assertTrue(sent.none { it.contains("private") || it.contains(key) })
        assertTrue(folder.root.walk().filter { it.isFile }.none { it.readText().contains("user") })
    }

    @Test fun concurrentStartsConsumePlayOnlyAfterSuccessAndScopesAreIndependent() = runBlocking<Unit> {
        val sdk = client()
        val ids = List(12) { async { sdk.start().installId } }.awaitAll()
        assertEquals(1, ids.distinct().size)
        assertEquals(1, sent.size)
        assertEquals(1, playCalls)
        assertEquals(click, JSONObject(sent.single()).getString("clickId"))
        assertFalse(sent.single().contains("private"))
        assertEquals(ids[0], client().start().installId)
        assertEquals(1, playCalls)
        assertFalse(JSONObject(sent.last()).has("clickId"))
        assertNotEquals(ids[0], client(Settings(key, host, true)).start().installId)
        assertTrue(JSONObject(sent.last()).getBoolean("test"))
        assertNotEquals(ids[0], client(Settings(key.replace('a','b'), host, false)).installId())
    }

    @Test fun missingPlayEvidenceLeavesInstallUnmatchedAndCanRecoverNextLaunch() = runBlocking<Unit> {
        referrer = null
        assertFalse(client().start().attributed)
        referrer = "sm_click=$click"
        val sdk = client()
        sdk.identify("opaque")
        assertEquals(2, playCalls)
        assertEquals("open", JSONObject(sent[1]).getString("type"))
        assertEquals(click, JSONObject(sent[1]).getString("clickId"))
        assertEquals("identify", JSONObject(sent[2]).getString("type"))
    }

    @Test fun transientFailuresPreserveExactBodyAndEventIdentity() = runBlocking<Unit> {
        val sdk = client { body ->
            when (sent.size) {
                1 -> throw IOException("private")
                2 -> Response(429, retryAfter = "0")
                else -> receipt(body)
            }
        }
        sdk.start()
        assertEquals(3, sent.size)
        assertEquals(1, sent.distinct().size)
        assertEquals(1, playCalls)
    }

    @Test fun terminalFailuresDoNotConsumePlayOrLeakResponseBodies() = runBlocking<Unit> {
        val failure = fails(ErrorCode.REJECTED) { client { Response(404, "private") }.start() }
        assertEquals(404, failure.status)
        assertFalse(failure.message!!.contains("private"))
        fails(ErrorCode.REJECTED) { client { Response(429, retryAfter = "60") }.start() }
        fails(ErrorCode.RESPONSE) { client { Response(200, "{}") }.start() }
        assertEquals(3, sent.size)
        assertTrue(client().start().attributed)
        assertEquals(4, playCalls)
    }

    @Test fun consentWithdrawalStopsRetries() = runBlocking<Unit> {
        val sdk = client { consent = false; Response(503) }
        fails(ErrorCode.CONSENT) { sdk.start() }
        assertEquals(1, sent.size)
    }

    @Test fun corruptIdDoesNotCreateAnotherInstall() = runBlocking<Unit> {
        val sdk = client()
        sdk.installId()
        folder.root.resolve("supermacaw").resolve(settings.scope).writeText("corrupt")
        fails(ErrorCode.STORAGE) { sdk.start() }
        assertTrue(sent.isEmpty())
    }
}

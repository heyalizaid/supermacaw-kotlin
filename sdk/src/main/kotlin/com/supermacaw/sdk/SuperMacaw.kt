package com.supermacaw.sdk

import android.content.Context
import android.content.Intent
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Observed server state. [verified] confirms identity, not a payable install or sale. */
public class Receipt internal constructor(
    public val installId: String,
    public val attributed: Boolean,
    public val clickId: String?,
    public val firstOpen: Boolean,
    public val verified: Boolean,
)

/** Stable failure categories suitable for handling without exposing user data. */
public enum class ErrorCode {
    CONFIGURATION, CONSENT, INPUT, STORAGE, NETWORK, REJECTED, RESPONSE
}

/** A sanitized failure. [status] is available for HTTP rejections. */
public class SuperMacawException internal constructor(
    public val code: ErrorCode,
    public val status: Int? = null,
) : Exception(when (code) {
    ErrorCode.CONFIGURATION -> "Check the publishable key and bare link host."
    ErrorCode.CONSENT -> "Attribution consent is required."
    ErrorCode.INPUT -> "Check the referral, opaque account ID or event name."
    ErrorCode.STORAGE -> "Could not access the private installation record."
    ErrorCode.NETWORK -> "Tracking is temporarily unavailable."
    ErrorCode.REJECTED -> "The service rejected the event. Check the key, mode and attribution evidence."
    ErrorCode.RESPONSE -> "Unexpected tracking receipt."
})

/**
 * A consent-aware Android attribution client. Share one instance per app and mode.
 * Calls are serialized and move disk, Google Play and network work off the main thread.
 * Only your merchant backend can verify installs, customers, signups and orders.
 */
public class SuperMacaw internal constructor(
    private val settings: Settings,
    private val hasConsent: () -> Boolean,
    private val store: InstallationStore,
    private val play: PlayReferrer,
    private val transport: Transport,
) {
    /**
     * Construction is passive. Supply a fast thread-safe [hasConsent] callback that reflects
     * the current consent decision. Use only the app's public key for [publishableKey].
     * [linkHost] is your exact verified domain, without a scheme or path.
     */
    public constructor(
        context: Context,
        publishableKey: String,
        linkHost: String? = null,
        test: Boolean = false,
        hasConsent: () -> Boolean,
    ) : this(
        Settings(publishableKey, linkHost, test),
        hasConsent,
        storage(context.applicationContext),
        GooglePlay(context.applicationContext),
        HttpsTransport,
    )

    private val lock = Mutex()
    private var opened: Receipt? = null

    private fun requireConsent() {
        if (!hasConsent()) throw SuperMacawException(ErrorCode.CONSENT)
    }

    private suspend fun <T> serialized(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            requireConsent()
            block()
        }
    }

    /** The install UUID for the authenticated handoff to your own backend. */
    public suspend fun installId(): String = serialized { store.read(settings.scope).id }

    /**
     * Record a cold open. A matching direct link takes priority over the Google Play referrer.
     * Concurrent callers without a new link share the successful open. Failures may be retried.
     */
    public suspend fun start(intent: Intent? = null): Receipt = startUrl(intent?.viewUrl())

    internal suspend fun startUrl(url: String?): Receipt = serialized {
        val link = fromLink(url, settings)
        if (link == null) opened ?: open(null) else open(link)
    }

    /** Forward onNewIntent here. Unrelated routes return null. */
    public suspend fun handleIntent(intent: Intent): Receipt? = intent.viewUrl()?.let { handleURL(it) }

    /** For apps with a custom router. Only exact HTTPS host and application paths are accepted. */
    public suspend fun handleURL(url: String): Receipt? {
        val link = fromLink(url, settings) ?: return null
        return serialized { open(link) }
    }

    /** Redeem a user-entered partner reference or an explicit click UUID. */
    public suspend fun redeem(code: String): Receipt = serialized { open(redeemEvidence(code)) }

    /** Observe a sign-in. Pass an opaque, app-specific customer ID, never an email. */
    public suspend fun identify(customerId: String): Receipt = account("identify", customerId)

    /** Call once after successful registration of a new customer. */
    public suspend fun signup(customerId: String): Receipt = account("signup", customerId)

    /** Record a named observation without arbitrary properties or customer data. */
    public suspend fun track(name: String): Receipt = serialized {
        if (!Regex("[a-zA-Z][a-zA-Z0-9_.-]{0,63}").matches(name)) throw SuperMacawException(ErrorCode.INPUT)
        if (opened == null) open(null)
        send("event", "name", name)
    }

    private suspend fun account(type: String, customerId: String): Receipt = serialized {
        if (!Regex("[a-zA-Z0-9_.:-]{1,128}").matches(customerId)) throw SuperMacawException(ErrorCode.INPUT)
        if (opened == null) open(null)
        send(type, "customerId", customerId)
    }

    private suspend fun open(link: Evidence?): Receipt {
        val saved = store.read(settings.scope)
        val raw = if (link == null && !saved.consumedPlay) play.read() else null
        val evidence = link ?: raw?.let(::fromPlay)
        val receipt = send("open", evidence?.field, evidence?.value)
        if (!saved.consumedPlay && (link != null || raw != null)) {
            requireConsent()
            store.read(settings.scope, markConsumed = true)
        }
        opened = receipt
        return receipt
    }

    private suspend fun send(type: String, field: String?, value: String?): Receipt {
        requireConsent()
        val installId = store.read(settings.scope).id
        val event = JSONObject()
            .put("type", type)
            .put("platform", "android")
            .put("test", settings.test)
            .put("eventId", UUID.randomUUID().toString())
            .put("installId", installId)
        if (field != null) event.put(field, value)
        return deliver(transport, settings.key, event.toString(), installId, ::requireConsent)
    }
}

private fun Intent.viewUrl(): String? = if (action == Intent.ACTION_VIEW) dataString else null
private fun storage(context: Context) = InstallationStore { context.noBackupFilesDir }

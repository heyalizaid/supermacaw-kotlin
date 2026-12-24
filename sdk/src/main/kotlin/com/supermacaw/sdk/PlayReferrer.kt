package com.supermacaw.sdk

import android.content.Context
import com.android.installreferrer.api.InstallReferrerClient
import com.android.installreferrer.api.InstallReferrerStateListener
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

internal fun interface PlayReferrer {
    suspend fun read(): String?
}

internal class GooglePlay(private val context: Context) : PlayReferrer {
    override suspend fun read(): String? = try {
        withTimeoutOrNull(3_000L) {
            val client = InstallReferrerClient.newBuilder(context).build()
            try {
                val ready = suspendCancellableCoroutine<Boolean> { continuation ->
                    val delivered = AtomicBoolean()
                    fun finish(value: Boolean) {
                        if (delivered.compareAndSet(false, true)) continuation.resume(value)
                    }
                    client.startConnection(object : InstallReferrerStateListener {
                        override fun onInstallReferrerSetupFinished(code: Int) {
                            finish(code == InstallReferrerClient.InstallReferrerResponse.OK)
                        }

                        override fun onInstallReferrerServiceDisconnected() = finish(false)
                    })
                }
                // Return to the caller's IO dispatcher before the synchronous binder call.
                if (ready) client.installReferrer.installReferrer else null
            } finally {
                client.endConnection()
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // No Play Store, unavailable binder or temporary failure. Retry on next launch.
        null
    }
}

# SuperMacaw for Android

[SuperMacaw](https://supermacaw.com) · [Mobile tracking](https://supermacaw.com/mobile-apps) · [API guide](https://supermacaw.com/docs/mobile-api) · [AI setup](AI_SETUP.md) · [Help](https://supermacaw.com/help/mobile-apps)

## What is SuperMacaw?

[SuperMacaw](https://supermacaw.com) lets founders run partner programs for web and mobile apps. Partners share a link. You can trace a visit to a signup, a purchase and recurring commissions in one dashboard.

This Kotlin SDK handles Android App Links, Google Play Install Referrer and app events. Your server authenticates each customer and confirms attribution. Your billing provider reports payments. An app event alone can never authorize a purchase or commission.

**Beta · Android 6.0 (API 23) or newer · Kotlin 2.1+ · JDK 17**

Authorized SuperMacaw accounts can test with a valid app key. Live tracking requires active paid coverage, a live program and valid credentials. This repository is licensed under the [SuperMacaw SDK License](LICENSE). The Android SDK is available on Maven Central. Hosted mobile tracking still requires the SuperMacaw API rollout. You can build the example and run local tests before hosted tracking is enabled.

## Install with an AI coding agent

Open the app repository and paste the [Android setup prompt](AI_SETUP.md) into your coding agent. It checks the framework, adds the dependency, connects your existing sign-in and billing flow and starts in test mode. Keep signing keys, customer data and private links out of chat.

## Install with Gradle

Install [SuperMacaw for Android 0.1.1](https://central.sonatype.com/artifact/io.github.heyalizaid/supermacaw-android/0.1.1) from Maven Central. For help, email [support@supermacaw.com](mailto:support@supermacaw.com) with the SDK version and a sanitized error code. Omit credentials, personal data and referral links.

Include `google()` and `mavenCentral()` in the repositories inside `dependencyResolutionManagement` in `settings.gradle.kts`. Add this dependency to the app module’s `build.gradle.kts`.

```kotlin
dependencies {
    implementation("io.github.heyalizaid:supermacaw-android:0.1.1")
}
```

Check the resolved version with `./gradlew :app:dependencyInsight --dependency supermacaw-android --configuration debugRuntimeClasspath`. Remove an existing source substitution before testing the registry release.

## Install from source

Check out [this repository](https://github.com/heyalizaid/supermacaw-kotlin) under `vendor/supermacaw-kotlin` in your Android project. Check out the `0.1.1` tag. Pin the version in your dependency declaration to the same tag. Add this to the host project's `settings.gradle.kts`. Keep `google()` and `mavenCentral()` in your dependency repositories.

```kotlin
includeBuild("vendor/supermacaw-kotlin") {
    dependencySubstitution {
        substitute(module("io.github.heyalizaid:supermacaw-android")).using(project(":sdk"))
    }
}
```

Use the Gradle dependency above with the matching source version. The composite build resolves your local copy. Keep the SDK license with the distributed app.

The SDK uses Kotlin coroutines and [Google Play Install Referrer 2.2](https://developer.android.com/google/play/installreferrer/library). Android merges internet access and Play's install referrer service permission into the app. The SDK requests no runtime permissions. Review the final manifest, consent rules, privacy disclosures and [Play Data safety form](https://developer.android.com/privacy-and-security/declare-data-use) for your app.

## Record a first open

Open **Settings → General → Applications** in SuperMacaw and add your Google Play listing. In **Integrations → Mobile app tracking**, copy the public key and test link. Create a single shared instance in your application or dependency container. Connect the consent check to your own consent system. Use a fast, thread-safe callback that starts in the denied state.

```kotlin
import com.supermacaw.sdk.SuperMacaw
import java.util.concurrent.atomic.AtomicBoolean

val attributionAllowed = AtomicBoolean(false)
val tracking = SuperMacaw(
    context = applicationContext,
    publishableKey = "REPLACE_WITH_PUBLIC_APP_KEY",
    linkHost = "go.example.com", // Omit for store redirects only.
    test = true,
    hasConsent = { attributionAllowed.get() }
)
```

Construction is passive. After receiving the user's decision, update the flag and call `start(intent)` from a coroutine. The example uses AndroidX `lifecycleScope`. Keep the rest of the app usable when attribution is unavailable. Replace `onConsentResolved` with your own consent callback.

```kotlin
import android.content.Intent
import androidx.lifecycle.lifecycleScope
import com.supermacaw.sdk.Receipt
import com.supermacaw.sdk.SuperMacawException
import kotlinx.coroutines.launch

private fun observe(request: suspend () -> Receipt?) {
    lifecycleScope.launch {
        try {
            val receipt = request() ?: return@launch
            // After authentication, pass receipt.installId to your own backend.
        } catch (error: SuperMacawException) {
            // Display a retry option using error.code and error.status.
            // Never log user identifiers, links or request bodies.
        }
    }
}

fun onConsentResolved(granted: Boolean) {
    attributionAllowed.set(granted)
    if (granted) observe { tracking.start(intent) }
}

override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    if (attributionAllowed.get()) observe { tracking.handleIntent(intent) }
}
```

Call `start(intent)` on each fresh launch after consent. With an existing router, pass the matching URL to `handleURL(url)`. For a new activity instance, forward the new launch intent. Supply each incoming link once. The SDK ignores unrelated routes. Consent withdrawal blocks subsequent access and retries. Cancel your attribution coroutines on withdrawal. A request already sent cannot be recalled.

## Open the installed app

Add an intent filter to the activity that owns your route. Substitute the actual host and key. The project [example](example/src/main/AndroidManifest.xml) shows a single-top activity.

```xml
<intent-filter android:autoVerify="true">
    <action android:name="android.intent.action.VIEW" />
    <category android:name="android.intent.category.DEFAULT" />
    <category android:name="android.intent.category.BROWSABLE" />
    <data android:scheme="https" android:host="go.example.com"
        android:path="/sm/REPLACE_WITH_PUBLIC_APP_KEY" />
</intent-filter>
```

Serve [assetlinks.json](https://developer.android.com/training/app-links/configure-assetlinks) directly at `https://go.example.com/.well-known/assetlinks.json` with the package name and the SHA-256 fingerprint of the app signing certificate. For Play App Signing use the Play signing certificate. Test domain verification on a real phone.

If Android opens the browser, have that exact route redirect to `https://api.supermacaw.com/api/mobile/r/REPLACE_WITH_PUBLIC_APP_KEY?ref=PARTNER_REFERENCE`. Use a fixed destination, encode the reference and restrict paths to known keys. Never accept visitor-supplied redirect destinations. A direct matching link wins over a deferred referrer.

Google Play can pass a click ID to the app through Install Referrer. The SDK reads the referrer only after consent and accepts a single `sm_click` UUID. A successful read is marked complete after a successful open. If Play is temporarily unavailable, the app records an unmatched open and can ask again on a later launch. An unattributed install can also redeem an explicitly entered code **before** server verification.

## Link a customer

Run the following from a coroutine after consent, with the same error handling as above. Use an opaque account ID unique to this app across the entire program. Keep it stable across sign-ins, RevenueCat, Superwall and server events.

```kotlin
val open = tracking.start(intent)
if (!open.attributed && enteredCode != null) tracking.redeem(enteredCode)
tracking.identify(customerId)
if (newlyRegistered) tracking.signup(customerId)
tracking.track("completed_tutorial")
val installation = tracking.installId()
```

Forward the installation ID to your own authenticated backend. Derive the account there. Have the server [sign the verification request](https://supermacaw.com/docs/mobile-api) and report signup only after creating a new account. For install rewards, independently validate a fresh installation and supply a stable, single-use proof reference. A client event, installation UUID or click ID alone never earns commission.

Connect [RevenueCat](https://supermacaw.com/docs/revenuecat), [Superwall](https://supermacaw.com/docs/superwall) or a [verified server integration](https://supermacaw.com/docs/custom-orders). Use the original store transaction ID for each charge across providers. Configure credentials in the dashboard or server secret manager. Never place private keys, bearer tokens for merchant services or signing secrets in the app.

## What the SDK retains

- A random installation UUID and a Play completion marker live under the app's no-backup directory. They are scoped to the public app key and mode. Use one client per key in the main process.
- The SDK sends only the event type, random event ID, installation ID, platform, mode and applicable referral, account ID or event name. It does not collect advertising IDs, device fingerprints or clipboard text.
- Each successful event returns `Receipt(installId, attributed, clickId, firstOpen, verified)`. The server controls attribution. A verified identity is separate from a verified fresh install.
- Network failures, HTTP 429 and server errors get up to two automatic retries with backoff and the same event ID. Longer retry windows return control to your app. There is no disk queue. Handle temporary failures without blocking login or checkout.

## Verify the integration

Start with the [test app](example/README.md). Run the app with `test = true` and follow the test link from the dashboard. Check cold and warm opens, consent denial, an unmatched install, explicit redemption, signup and server confirmation. Verify a fresh Play install using an internal testing release. Sideloading cannot validate the Play flow.

Check a sandbox purchase and refund in your provider's event log. Test events stay separate from real sales and commissions. Set `test = false` for live tracking only after checking the production app, server and provider settings together. The SDK defaults to live mode. Test and live modes use different installation IDs.

| Failure | First check |
| --- | --- |
| `CONFIGURATION` or `INPUT` | Public app key format, bare ASCII host, event name and opaque customer ID |
| `CONSENT` | The current permission decision in the host app |
| `STORAGE` | Private storage availability. Preserve the existing record to avoid duplicate installs |
| `NETWORK` or `RESPONSE` | Connectivity and service status. Retry later |
| `REJECTED`, 404 | Key, mode, program eligibility, expired referral and app listing |
| `REJECTED`, 409 or 422 | Original installation, evidence and payload. Correct the cause before resending |
| `REJECTED`, 429 or 5xx | Rate limit or temporary service interruption. Back off before retrying |

## Build and test

Use JDK 17, Gradle 8.10.2 and Android SDK 35. Run at the repository root.

```sh
gradle :sdk:testDebugUnitTest :sdk:lintRelease :sdk:assembleRelease :example:assembleDebug
gradle :sdk:publishReleasePublicationToStagingRepository
```

The staging task writes an unsigned local Maven repository. It makes no publication request. See [release checks](RELEASING.md), [the changelog](CHANGELOG.md) and [the security guide](SECURITY.md).

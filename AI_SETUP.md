# Set up Android with a coding agent

Open the Android repository in your coding agent. Use **Set up with AI** in SuperMacaw for a personalized prompt, or paste the following after filling in the public fields. Omit the host if you only use store redirects.

```text
Integrate SuperMacaw partner tracking in this Android app and its trusted backend.
Public app key = REPLACE_WITH_PUBLIC_APP_KEY
Verified link host = REPLACE_WITH_OWN_HOST
Start in isolated test mode.

Read https://supermacaw.com/docs/markdown/mobile-apps.md and
https://supermacaw.com/docs/markdown/mobile-api.md. Review the SDK at
https://github.com/heyalizaid/supermacaw-kotlin and its example before editing.

Inspect the framework, Android app ID, variants, authentication, consent manager,
existing link router, billing provider and server. Preserve existing routes, login,
billing and web tracking. Confirm the project matches the intended app.

Check the Maven Central POM for io.github.heyalizaid:supermacaw-android:0.1.1.
Keep google() and mavenCentral() and use the exact Gradle dependency
implementation("io.github.heyalizaid:supermacaw-android:0.1.1"). If Maven is unavailable and the owner approves a source build, use
the README composite build with the matching 0.1.1 tag.
Match the declared version to the checked-out tag. Do not use unpinned branches,
dynamic versions, private repositories, or both installation methods together.
Check the resolved artifact with dependencyInsight and report which source won.
Create one shared SuperMacaw instance with test = true and a thread-safe, current
hasConsent callback. Do not enable by default. Await start(intent) after consent.
Route warm opens through handleIntent or handleURL. Use Google Play Install Referrer
through the SDK. Never fingerprint, infer a match or read clipboard contents.
Configure the exact HTTPS path and assetlinks.json. Explain any domain and Play
certificate steps that need the owner. Leave unsupported installs unmatched.

Use one opaque app-specific customer ID across backend, SDK and billing. Observe
identify after authentication and signup only after account creation. Hand the
installation UUID to the authenticated backend. Derive identity and test mode on
the server. Sign verification there. Install rewards require independently proven
fresh installs. Configure RevenueCat or Superwall in private settings. Deduplicate
verified purchases and renewals by original store charge ID and process refunds.
Private keys, test links, raw receipts and customer records must stay out of prompts,
logs, mobile builds and source control.

Run unit tests, lint and the sample build. Test consent denial and withdrawal,
cold and warm links, retries, organic installs, new and returning users, sandbox
payment, renewal and refund. Report what passed, what needs a Play device or the
owner's provider account, and which live checks remain. Never publish or make a
real purchase as part of setup.
```

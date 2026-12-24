# Run the test app

This Android example is permanently configured for test mode. It has no payment provider, real authentication or server secrets. Running without an app key shows instructions and sends nothing.

To verify the published package instead of the local SDK, run `gradle :example:assembleDebug -PusePublishedSuperMacaw=true`. This needs no account or API key. The default build uses the local library so changes can be tested before publication.

1. Install JDK 17, Gradle 8.10.2 and Android SDK 35. Open the repository root in Android Studio.
2. Add a test app in SuperMacaw, then copy its publishable key from **Integrations → Mobile app tracking**. Use a test domain you own. Set `sampleAppKey` and `sampleLinkHost` in your user Gradle properties or supply them locally.

```sh
gradle :example:installDebug -PsampleAppKey=REPLACE_WITH_PUBLIC_APP_KEY -PsampleLinkHost=go.example.com
```

3. Launch without enabling attribution. No ID, Play request or network event should be created by the SDK. Turn on test attribution and verify an unmatched open unless a valid link or referrer exists.
4. Enter the test referral from your dashboard. Confirm that an attributed test open appears. Try the sign-in, signup and tutorial buttons. These observations cannot generate a financial reward.
5. Use a verified App Link for a cold launch and an already-open activity. Confirm that unrelated links stay with their existing routes.
6. For deferred attribution, use an app and package you control on Play's internal testing track. Match the app ID and signing certificate to the test domain, install through the Play test link, then open after consent. A debug install alone cannot test a Play handoff.

For real account verification and sandbox payments, use your own authenticated backend and follow the [mobile guide](https://supermacaw.com/docs/mobile-apps).

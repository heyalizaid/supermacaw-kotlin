# Security

Report suspected issues privately through [SuperMacaw support](https://supermacaw.com/help). Include the SDK version, Android version, app mode and sanitized reproduction steps. Remove customer identifiers, keys, webhook secrets, test URLs, receipts and raw network logs.

The only credential intended for a mobile build is an app's publishable key. A trusted backend authenticates customers and verifies attribution evidence. Private SuperMacaw credentials and payment provider secrets belong in your server secret manager or the platform's integration settings.

Keep the host app's Android App Link association limited to its own verified domain and public app key. Obtain the required consent, keep the callback current, and allow users to continue using the app when tracking is disabled.

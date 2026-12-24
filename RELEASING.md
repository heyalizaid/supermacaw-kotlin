# Releasing SuperMacaw for Android

The SDK uses numeric semantic versions. Version 0.1.0 remains an immutable source release. The first Maven Central release is `io.github.heyalizaid:supermacaw-android:0.1.1`. A tag or a successful build alone does not publish anything.

## Owner setup

1. Confirm the [SDK license](LICENSE) and [Central publishing requirements](https://central.sonatype.org/publish/requirements/). Sonatype [allows proprietary artifacts](https://central.sonatype.org/faq/closed-source/). The public source JAR contains only this SDK’s client code.
2. Sign in to the [Central Portal](https://central.sonatype.com/) and verify [namespace ownership](https://central.sonatype.org/register/namespace/) for `io.github.heyalizaid`. Confirm the account can publish and accept the applicable publisher terms.
3. Prepare a passphrase-protected release signing key held in a secret manager. [Publish the public key](https://central.sonatype.org/publish/requirements/gpg/) to a supported keyserver and independently check its fingerprint. Keep the private key out of the checkout.
4. [Create a Portal user token](https://central.sonatype.org/publish/generate-portal-token/). The token has its own username and password. Keep both private.
5. In the public SDK repository, [create a protected GitHub environment](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments) called `maven-central`. Restrict deployments to the `main` branch. Require review and disable bypass. If a second authorized reviewer is available, prevent self-review. Protect main and release tags against unreviewed updates.

Add four **environment secrets** through the GitHub UI. Keep them out of repository-wide variables, chat, shell history, Gradle properties, files and logs.

| Environment secret | Value |
| --- | --- |
| `SIGNING_KEY` | ASCII-armored, passphrase-protected private release key, with line breaks |
| `SIGNING_PASSWORD` | Key passphrase |
| `CENTRAL_TOKEN_USERNAME` | Portal token username |
| `CENTRAL_TOKEN_PASSWORD` | Portal token password |

## Review a candidate

- Update the SDK, example, changelog, human and agent guides, CI checks and release test version together. Never replace a tag or a released coordinate.
- From the repository root run `python3 -B -m unittest discover -s scripts`. The tests use in-memory fixture archives and mocked HTTP. No signing key, Git tag or registry account is needed.
- Require the [Android workflow](.github/workflows/android.yml) to pass for the exact commit. Inspect its unsigned AAR, POM, source JAR and Dokka JAR. Check for machine paths, private credentials, real user data and backend code. Test an App Link and Google Play referral on a device. Review the privacy and consent flow.
- Confirm the reviewed commit is the current tip of `main`. Create the matching immutable numeric Git tag, for example `0.1.1`. Set the **environment variable** `CENTRAL_RELEASE_SHA` to the approved full 40-character commit SHA. Clear it after the release.

## Publish once

Only the repository owner can manually dispatch [Publish Android SDK to Maven Central](.github/workflows/central.yml) from `main`. For this candidate, enter version `0.1.1` and confirmation `PUBLISH io.github.heyalizaid:supermacaw-android:0.1.1`. Review the exact SHA and tag again at the environment gate. Approval authorizes a public, immutable release.

The job checks that the coordinate is unused, reruns tests and builds with no credentials. [Gradle signs in memory](https://docs.gradle.org/current/userguide/signing_plugin.html) during a separate offline step. The next step checks the ZIP layout, coordinates, license, artifact contents, checksum files and presence of detached signatures. Only the upload step receives the Portal token. It uses the [Central Publisher API](https://central.sonatype.org/publish/publish-portal-api/) with automatic publication after Sonatype validation. The job waits for `PUBLISHED`. Central verifies the public signing identity.

On failure or timeout, inspect the original deployment privately before retrying. A disconnected upload can still succeed. Never paste the provider response or signing output into an issue. Rotate exposed credentials immediately.

## Verify distribution

Resolve the exact version from Maven Central in a clean Android consumer without a composite build. Inspect the dependency tree, verify the released files and rerun a smoke test. Update the registry status in the README, changelog, AI instructions and product directory only after resolution succeeds. Hosted API rollout and customer tracking remain separate release decisions.

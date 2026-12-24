# Android release checklist

This SDK is proprietary. Registry publication is pending. The CI workflow uploads unsigned verification artifacts to the workflow run. It cannot sign or publish a release.

1. Confirm release authorization, the [SDK license](LICENSE), the approved commit, version and changelog. Use matching semantic versions in the Android library, sample, README and workflow checks.
2. Verify the `io.github.heyalizaid` namespace and signing identity in [Central Portal](https://central.sonatype.org/publish/requirements/). Review the POM including the SCM and license URLs. Check that the corresponding public key is discoverable.
3. Run the tests, lint, sample build and local unsigned publication with JDK 17, Gradle 8.10.2 and Android SDK 35. Inspect every archive. Confirm there are no machine paths, app keys, private credentials, real user data or backend source. Test an actual App Link and deferred install on a Play device.
4. In an isolated release environment, provide `SIGNING_KEY` as an ASCII-armored private signing key and `SIGNING_PASSWORD` through a secret manager. Never commit them or pass them on the command line.

```sh
gradle --no-daemon clean
gradle --no-daemon -PsignRelease=true :sdk:centralBundle
```

5. Use the reviewed packaging revision that excludes Dokka build configuration. Inspect `sdk/build/distributions/supermacaw-android-0.1.0-central.zip`. Verify the POM, AAR, sources, Dokka HTML documentation, checksums and detached signatures. The bundle task creates a local archive only.
6. An authorized release owner can [upload the bundle](https://central.sonatype.org/publish/publish-portal-upload/) for validation. Review the staged release before publishing. Check the resulting coordinate in a clean Android consumer with no composite build and archive the verification results.

If signing is unavailable, stop after step 3. Never share signing keys or publishing tokens with a coding agent.

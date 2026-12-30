# Releasing to Maven Central

Published as `io.github.khubaibkhan4:weft-core`, `weft-compose`, `weft-server`, `weft-postgres`, `weft-dashboard`, `weft-portal`, `weft-builder` (the dashboard's editor), `weft-ktor`, `weft-coil`, `weft-lottie`, `weft-play-billing`, `weft-revenuecat`, `weft-schedule` and `weft-test`. The samples are not
published. **A released version can never be changed or deleted.**

## From your computer

You need a Mac, because of the iOS artifacts, and these entries in `~/.gradle/gradle.properties`, never in this repository:

```properties
mavenCentralUsername=<token name from central.sonatype.com>
mavenCentralPassword=<token password>
signing.gnupg.keyName=<your GPG key id>
```

1. Set `VERSION_NAME` in `gradle.properties` and add the version to `CHANGELOG.md`.
2. Run the tests, listed in [CONTRIBUTING.md](../CONTRIBUTING.md).
3. Upload. GPG asks for your passphrase.
   ```bash
   ./gradlew publishToMavenCentral
   ```
4. Open [Deployments](https://central.sonatype.com/publishing/deployments), check the files, and press **Publish** or **Drop**.
   Nothing is public before this step.
5. Commit, tag the commit `v<version>`, and set the next version.

If GPG does not ask, run `export GPG_TTY=$(tty)` first.

## From GitHub

Pushing a `v*` tag runs the Release workflow, which does the upload. You still press **Publish** yourself. Add these repository secrets
first: `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD`, `SIGNING_KEY` (the output of `gpg --armor --export-secret-keys <key id>`) and
`SIGNING_KEY_PASSWORD`. Use one route per version: a second upload of the same version is refused.

## Try it without uploading

```bash
./gradlew publishToMavenLocal
```

Without a signing key this skips signing, so anyone can run it.

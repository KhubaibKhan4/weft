# Contributing

You need JDK 21, and the Android SDK path in `local.properties` (`sdk.dir=...`). iOS needs a Mac with Xcode, and the web tests need Chrome.

## Tests

```bash
./gradlew jvmTest :sample-server:test :weft-core:testAndroidHostTest jsTest wasmJsTest iosSimulatorArm64Test
```

With an Android device or emulator connected:

```bash
./gradlew :weft-compose:connectedAndroidDeviceTest :weft-test:connectedAndroidDeviceTest
```

That uses every connected device. Set `ANDROID_SERIAL` to pick one.

## When you change something

- **A component, action or function:** list new actions and functions in `docs/protocol.md`, and regenerate the component list with
  `WEFT_UPDATE_DOCS=1 ./gradlew :weft-core:jvmTest`. A test fails until both are current.
- **A sample screen:** run `./gradlew :sample:screenshots` to refresh the pictures in the README.
- **The playground:** `./gradlew :playground:wasmJsBrowserDevelopmentRun` opens it. The editor is `app.js`; checking, drawing and the builder's edits (`Build.kt`) are Kotlin.
- **A web dependency:** run `./gradlew kotlinUpgradeYarnLock kotlinWasmUpgradeYarnLock` and commit the lock files.

Values in a document come from a server, so no value may crash or freeze the app. New components are covered by the
`hostilePropsNeverCrash` tests automatically.

Releases are described in [docs/releasing.md](docs/releasing.md).

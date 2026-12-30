# Contributing

You need JDK 21, and the Android SDK path in `local.properties` (`sdk.dir=...`). iOS needs a Mac with Xcode, and the web tests need Chrome.

## Tests

```bash
./gradlew checkKotlinAbi jvmTest :weft-postgres:test :weft-dashboard:test :weft-portal:test :sample-server:test :weft-core:testAndroidHostTest jsTest wasmJsTest iosSimulatorArm64Test
```

With an Android device or emulator connected:

```bash
./gradlew :weft-compose:connectedAndroidDeviceTest :weft-test:connectedAndroidDeviceTest :weft-schedule:connectedAndroidDeviceTest
```

That uses every connected device. Set `ANDROID_SERIAL` to pick one.

## When you change something

- **A component, action or function:** list new actions and functions in `docs/protocol.md`, and regenerate the component list with
  `WEFT_UPDATE_DOCS=1 ./gradlew :weft-core:jvmTest`. A test fails until both are current.
- **Anything public:** `./gradlew checkKotlinAbi` fails when the API differs from the files in each module's `api` folder. Run
  `./gradlew updateKotlinAbi` and look at the difference: a removed or changed line breaks apps that use the last release.
- **A sample screen:** run `./gradlew :sample:screenshots` to refresh the pictures in the README.
- **The playground:** `./gradlew :playground:wasmJsBrowserDevelopmentRun` opens it. The editor is `app.js`; checking, drawing and the builder's edits (`Build.kt`) are Kotlin.
- **The portal:** `./gradlew :weft-portal:demo` runs it with made-up apps and visitors; the account to sign in with is in `Demo.kt`.
- **The dashboard:** `./gradlew :weft-dashboard:demo` runs it with made-up screens. Its editor is the playground's page in a frame, packed by `weft-builder`.
- **The builder's pickers:** start `PORT=8798 ./gradlew :weft-portal:demo`, then `PORT=8798 node weft-portal/src/test/browser/pickers.cjs`.
- **The page for design systems:** `node --test weft-portal/src/test/browser/design.cjs`.
- **Generated tests:** after a change to `ToTests.kt`, run `WEFT_UPDATE_DOCS=1 ./gradlew :weft-test:jvmTest --tests '*GeneratorTest*'` once.
- **The Figma plugin:** `node --test figma-plugin/test.js`. After a change to its output, run it once with `WEFT_UPDATE_DOCS=1`: the dashboard's tests import that file.
- **A web dependency:** run `./gradlew kotlinUpgradeYarnLock kotlinWasmUpgradeYarnLock` and commit the lock files.

Values in a document come from a server, so no value may crash or freeze the app. New components are covered by the
`hostilePropsNeverCrash` tests automatically.

Releases are described in [docs/releasing.md](docs/releasing.md).

## Pictures on the portal's website

Weft draws the pictures of the components itself. After adding or changing a component, add an example to
`playground/src/jvmMain/kotlin/playground/ComponentPictures.kt` and draw it again. This needs `ffmpeg`:

```bash
./gradlew :playground:componentPictures -Ponly=chart,toggle
```

Without `-Ponly` it draws all of them. The pictures of the features page come from `weft-portal/src/test/browser/features.cjs`, which
records running demos.

The templates have pictures too. After changing one in `weft-portal/src/main/resources/weft-portal/templates.js`, draw it again:

```bash
./gradlew :playground:templatePictures -Ponly=plans,order
```

This needs `node` as well. The recordings on the platforms page show the sample on an Android emulator, an iPhone simulator, desktop and the web
at the same time. `weft-portal/src/test/browser/platforms.cjs` makes them, and its first lines say how.

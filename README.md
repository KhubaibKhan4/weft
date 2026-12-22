# Weft

Server-driven UI for Kotlin Multiplatform: Android, iOS, desktop and web (JS and Wasm).

Your server sends a document. Weft renders it as native Compose UI, runs its logic safely, and keeps working when the
network, the payload or the app version lets you down.

> **Status: 0.1.0, early.** The API and the wire format may change before 1.0, and nobody runs it in production yet.
> 0.1.0 may not be on Maven Central yet; until it is, run `./gradlew publishToMavenLocal` and add `mavenLocal()`.

```kotlin
// Server
val screen = document("shop", revision = 7) {
    state("likes", 128)
    content {
        column(spacing = 12) {
            text("{{likes |> compact}} likes", style = "titleLarge")
            button("Like") {
                onClick {
                    optimistic(
                        apply = { increment("likes") },
                        commit = { request("/like", "POST", queueOffline = true) },
                        catch = { toast("Could not save that") },
                    )
                }
            }
        }
    }
}
call.respondText(screen.encode())
```

```kotlin
// Client
val config = WeftConfig(transport = KtorTransport(client), baseUrl = "https://api.example.com")
WeftView(rememberWeftSession(Document.decode(json), config))
```

## Install

```kotlin
// build.gradle.kts, in commonMain
implementation("io.github.khubaibkhan4:weft-compose:0.1.0")
implementation("io.github.khubaibkhan4:weft-ktor:0.1.0")
implementation("io.github.khubaibkhan4:weft-coil:0.1.0") // optional

// on your server
implementation("io.github.khubaibkhan4:weft-server:0.1.0")
```

Needs Kotlin 2.4 and Compose Multiplatform 1.12.

## Modules

| Module | Use it for |
|---|---|
| `weft-core` | Documents, expressions, state, actions, diffs, signing, linting. No UI. |
| `weft-compose` | The Compose Multiplatform renderer and the inspector. |
| `weft-server` | The Kotlin DSL, live documents and the HTML renderer. |
| `weft-ktor` | HTTP, document loading, live updates over server-sent events. |
| `weft-coil` | Image loading with Coil 3. Optional. |

## Features

**Trust**
- `DocumentVerifier` checks Ed25519 signatures on every target, and rejects expired, swapped and rolled-back documents. Live patches are signed too.
- `Policy` limits hosts, link schemes and actions. Expressions have a step budget and no access to your code.
- `sensitive` paths are masked in logs, analytics, the inspector and the offline queue, and are never persisted.
- Limits on size, depth, nodes and repeats. A bad node shows its `fallback` or disappears; the rest of the screen stays.

**Resilience**
- Optimistic updates with precise rollback, even if a live update lands in between.
- Offline mutations persist, replay in order, carry an `Idempotency-Key`, and send themselves when the network returns.
- Stale-while-revalidate cache with a bundled copy for first launch. A broken payload never replaces a working one.
- `Capabilities` lets the server see what each app version can render.

**Logic without releases**
- 78 expression functions, pipes and lambdas: `items |> filter(it.price > 10) |> sum(it.price)`.
- State machines with guards and timeouts, computed values, watchers, timers, data sources, validation rules.
- 53 actions with `then`, `catch` and `finally`, plus your own.
- Undo and redo, persisted state, plural-aware translations, deterministic experiments.

**UI**
- [107 components](docs/components.md), including charts, calendar, QR codes, drag to reorder, chat, tables and markdown.
- Templates with slots, per-width overrides, enter, exit and loop animation, document theming with dark mode, RTL.
- Visibility tracking with a threshold and dwell time. Accessibility fields on every node.
- System back and iOS swipe back, deep links, and a back stack that survives process death.
- Fine-grained updates: changing one row recomposes one row.

**Live and AI**
- `LiveDocuments` sends each client the difference from the version it has, including after an outage or a server restart.
- `Diff.between(old, new)` computes a patch; `session.apply(patch)` keeps what the user typed.
- `WeftStream` renders a model's reply as it arrives. `Catalog.prompt()` and `jsonSchema()` tell the model what it may use.
- `A2uiAdapter` and `A2uiSurface` run the full A2UI 1.0 basic catalog and send the user's actions back to the agent.
- `WeftBinary` is a compact binary form of the same document.

**Tooling**
- `Linter` finds broken expressions, unknown components, dead machine states, duplicate ids, low contrast, missing labels and
  missing translations. Run it in CI or in your CMS.
- `WeftInspector` shows the timeline, state and lint results, and can jump back to any earlier state.
- `HtmlRenderer` turns a document into static, script-free HTML for search and link previews.

## Run the sample

Each sample starts on a pretend server inside the app. Switch it offline and like something to see the queue work.

```bash
./gradlew :sample:run
```
```bash
./gradlew :sample:wasmJsBrowserDevelopmentRun
```
```bash
./gradlew :sample-android:installDebug
```

For iOS, open `sample-ios/Weft.xcodeproj`. You need JDK 21, and the Android SDK path in `local.properties`.
Android apps that use `weft-compose` need `compileSdk` 37, because Compose 1.12 does.

### With a real server

Start [sample-server](sample-server/src/main/kotlin/sample/server/Main.kt), then press **Local server** in any of the apps:
```bash
./gradlew :sample-server:run
```
Open the shop in two apps, then start a sale while you watch:
```bash
curl -X POST http://127.0.0.1:8787/admin/sale/20
```
It listens on this computer only, and signs with a public demo key unless you set `WEFT_SIGNING_KEY`. Android emulators reach it;
for a physical phone, run `adb reverse tcp:8787 tcp:8787` and point the app at `localhost`. Data is kept in memory.

## Run the tests

```bash
./gradlew jvmTest :sample-server:test :weft-core:testAndroidHostTest jsTest wasmJsTest iosSimulatorArm64Test
```
With an Android device or emulator connected:
```bash
./gradlew :weft-compose:connectedAndroidDeviceTest
```
That uses every connected device. Set `ANDROID_SERIAL` to pick one.

The web UI tests need Chrome. If a dependency change alters the npm lock files, run
`./gradlew kotlinUpgradeYarnLock kotlinWasmUpgradeYarnLock` and commit the result.

## Recipes

**Your own component**
```kotlin
val registry = RendererRegistry.Default.with("map") {
    MapView(props.number("lat", 0.0, -90.0..90.0), props.number("lng", 0.0, -180.0..180.0), modifier)
}
WeftView(session, registry = registry)
```

**Storage and network.** Persistence, the cache and the offline queue need a `Storage`; the default keeps everything in memory.

| | Storage | Connectivity |
|---|---|---|
| Android | `androidStorage(context)` | `AndroidConnectivity(context)` |
| iOS | `AppleStorage()` | `AppleConnectivity()` |
| Desktop | `desktopStorage("MyApp")` | `desktopConnectivity()` |
| Web | `LocalStorage()` | `BrowserConnectivity()` |

```kotlin
val config = WeftConfig(transport = transport, storage = androidStorage(context), host = rememberPlatformHost())
LaunchedEffect(Unit) { config.queue.autoFlush(this, AndroidConnectivity(context)) }
```
`rememberPlatformHost` opens links, copies, shares and vibrates. On desktop, sharing copies the text.

**Images.** `weft-coil` loads `https` images. Pass `allow` to narrow or widen that.
```kotlin
WeftView(session, images = coilImages())
```

**Video and audio.** Weft has no player. Pass one, or the component opens the link instead:
```kotlin
WeftView(session, media = { url, kind, title, poster, modifier -> MyPlayer(url, modifier) })
```

**Signed documents.** Sign the exact bytes on the server, for example with the JDK:
```kotlin
val payload = screen.encode()
val signature = Signature.getInstance("Ed25519").run { initSign(privateKey); update(payload.toByteArray()); sign() }
val body = SignedEnvelope(payload, "2026-key", Base64.getEncoder().encodeToString(signature)).encode()
```
```kotlin
DocumentRepository(loader, storage, verifier = DocumentVerifier(mapOf("2026-key" to publicKeyBytes), storage))
```

**Live updates.** On the server, publish a screen whenever its data changes. `push` lists the values the server owns; other state
only reaches users who have not changed it.
```kotlin
val live = LiveDocuments()
live.publish(shopScreen(items), push = setOf("items"))

get("/ui/{id}") { call.respondText(signer.sign(live.current(id)!!.encode())) }
sse("/live/{id}") { live.changes(id, revision).collect { send(data = signer.sign(it.encode())) } }
```
In the app, give the router a `LiveSource`. It follows the top screen and catches up after a lost connection.
```kotlin
Router(repository, "home", scope, config, live = KtorLiveSource(client, "https://api.example.com/live", verifier))
```
Send a comment line at least once a minute, or the client treats the connection as dead and opens another.

**Navigation.** `WeftHost` shows the top screen and handles system back.
```kotlin
val router = rememberRouter { scope, saved -> Router(repository, "home", scope, config, restored = saved) }
WeftHost(router)
router.openLink(url, DeepLinks(mapOf("https://shop.example/item/{id}" to "item")))
```

**Agents.** You provide the transport.
```kotlin
val adapter = A2uiAdapter({ message, dataModel -> socket.send(message.toString()) })
adapter.accept(messageFromAgent)
A2uiSurface(adapter, "trip")
```

## Good to know

- Revisions must keep rising, also across server restarts, or signed clients refuse the screen. `LiveDocuments` uses the clock.
- Queued actions run later, against newer data. Your server should check that a price or stock level still holds.
- Numbers are doubles. Send 64-bit ids as strings.
- Built-in storage is not encrypted. Mark private paths as `sensitive`, which are never stored, or pass your own `Storage`.
- `desktopConnectivity()` sees whether a network is up, not whether the internet is reachable.
- Weft catches errors while resolving a node. An exception thrown inside your own custom renderer is still yours.
- Apple allows server-driven layout, but review guideline 2.5.2 before you ship behaviour that changes what the app is.

See [docs/research.md](docs/research.md) for how Weft compares with other libraries, and
[docs/protocol.md](docs/protocol.md) for the document format.

To publish a version, see [docs/releasing.md](docs/releasing.md).

Apache License 2.0. The icon shapes come from Material Icons (Apache 2.0), and the signature check follows TweetNaCl (public domain).

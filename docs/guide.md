# Guide

[README](../README.md) · [Document format](protocol.md) · [Components](components.md)

## Your own component

```kotlin
val registry = RendererRegistry.Default.with("map") {
    MapView(props.number("lat", 0.0, -90.0..90.0), props.number("lng", 0.0, -180.0..180.0), modifier)
}
WeftView(session, registry = registry)
```

## Storage and network

Persistence, the cache and the offline queue need a `Storage`; the default keeps everything in memory.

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

## Images

`weft-coil` loads `https` images. Pass `allow` to narrow or widen that.
```kotlin
WeftView(session, images = coilImages())
```

## Video and audio

Weft has no player. Pass one, or the component opens the link instead:
```kotlin
WeftView(session, media = { url, kind, title, poster, modifier -> MyPlayer(url, modifier) })
```

## Signed documents

Sign the exact bytes on the server, for example with the JDK:
```kotlin
val payload = screen.encode()
val signature = Signature.getInstance("Ed25519").run { initSign(privateKey); update(payload.toByteArray()); sign() }
val body = SignedEnvelope(payload, "2026-key", Base64.getEncoder().encodeToString(signature)).encode()
```
```kotlin
DocumentRepository(loader, storage, verifier = DocumentVerifier(mapOf("2026-key" to publicKeyBytes), storage))
```

## Live updates

On the server, publish a screen whenever its data changes. `push` lists the values the server owns; other state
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

## Old app versions

People keep old builds for months, so one day your server will send a component that some of them do not have.

**By default, only that component is skipped.** The rest of the screen works, and `onProblem` is told unless there is a fallback. Send a
`fallback` with anything new:
```kotlin
node("map", "lat" to 36.3, "lng" to 74.6) {
    fallback { text("Karimabad, Hunza Valley") }
}
```

**Skipping is not always safe.** A checkout without its pay button is worse than yesterday's checkout. Pass `capabilities`, and a screen
that needs something this build lacks is refused as a whole:
```kotlin
val capabilities = RendererRegistry.Default.capabilities(config) // Or your own registry.
val loader = KtorDocumentLoader(client, "https://api.example.com/ui", capabilities)
val repository = DocumentRepository(loader, config.storage, capabilities = capabilities)
```

| | Default | With `capabilities` |
|---|---|---|
| Unknown component with a `fallback` | Shows the fallback | Shows the fallback |
| Unknown component without one | Leaves it out | Refuses the screen |
| Unknown action or function | Fails when it is used | Refuses the screen |
| Live update with something unknown | Applies it, and skips that part | Refuses it and keeps the current screen |

After a refusal the user keeps the last version that worked. If there is none, they see an error with a **Try again** button, so ship a
first copy of important screens in `bundled`. To refuse a screen even though it has a fallback, list the component in the document's
`requires`.

**The server can send something else instead.** The loader sends `capabilities` in the `Weft-Capabilities` header:
```kotlin
get("/ui/shop") {
    val client = call.request.headers["Weft-Capabilities"]?.let { runCatching { Capabilities.decode(it) }.getOrNull() }
    val screen = if (client != null && client.missing(newShop).isEmpty()) newShop else oldShop
    call.respondText(screen.encode())
}
```
Weft does not make the older layout for you. With live updates, pass the same header to `KtorLiveSource` through `headers`, and make the
same choice for the stream. If screens are signed, give the newer layout the higher revision, or an updated app refuses it as out of date.

`Linter` reports an unknown component without a fallback as an error, so a test can catch it before your users do.

**Check every release before you ship a screen.** `Releases` keeps one file per app version, and a test fails when a screen needs
something one of them lacks. It runs on the JVM and in Android host tests. In the app, add a test that saves what the build can show:
```kotlin
@Test fun recordRelease() = Releases(File("../server/src/test/resources/releases"))
    .record(RendererRegistry.Default.capabilities(config)) // The registry and config your app uses.
```
It does nothing until you name a version. Run it for each release, and commit the file it writes:
```bash
WEFT_RELEASE=2.4.0 ./gradlew :app:jvmTest --rerun
```
On the server, check your screens against all of them:
```kotlin
@Test fun screensWorkOnReleasedApps() =
    Releases(File("src/test/resources/releases")).assertCompatible(listOf(home(), shop(items)))
```
```
Some screens do not work on released apps:
  shop on 2.3.0 needs component map
```
If the server picks a layout per client, pass that choice instead: `assertCompatible { client -> screensFor(client) }`. Delete a file when
you stop supporting its version. Keep the files in the test resources, or Gradle may skip the test after one is added. The check covers
components, actions, functions and the protocol version, not a new prop on a component the old app already has.

## Navigation

`WeftHost` shows the top screen and handles system back.
```kotlin
val router = rememberRouter { scope, saved -> Router(repository, "home", scope, config, restored = saved) }
WeftHost(router)
router.openLink(url, DeepLinks(mapOf("https://shop.example/item/{id}" to "item")))
```

## Agents

You provide the transport.
```kotlin
val adapter = A2uiAdapter({ message, dataModel -> socket.send(message.toString()) })
adapter.accept(messageFromAgent)
A2uiSurface(adapter, "trip")
```

## Testing

```kotlin
commonTest.dependencies { implementation("io.github.khubaibkhan4:weft-test:0.2.0") }
```

`weftTest` takes a `Document`, built with the DSL or read with `Document.decode(json)`, or a list of screens to move between. Return its
result from the test function; on the web the test is not finished before that.

| | |
|---|---|
| `tap`, `longPress`, `type`, `fill`, `scrollTo` | Use the screen. Name a target by its text, its screen reader label, or `#id`. |
| `see`, `dontSee` | Check what is shown. A failure lists what was on the screen instead. |
| `this["cart.tea"]`, `session` | Read the state. |
| `network.on("POST /orders", json)` | Set a reply. `network.requests` has what was sent. |
| `goOffline()`, `goOnline()` | Lose the connection, then reconnect and send the queue. |
| `advance(1_000)` | Let time pass. Timers and retries wait for this. |
| `effects`, `events`, `problems` | What the screen asked the app to do, tracked and reported. |
| `publish(document)` | Send a new version of the open screen. |
| `ui` | The Compose test underneath. |

Every test also fails on a linter error, a reported problem or an unexpected request. Call `clearProblems()` after a step that is meant to
go wrong, or pass `strict = false`.

On the desktop, `assertImage("shop")` compares the screen with `src/jvmTest/images/shop.png`. Run the test once with `WEFT_RECORD=1` to
create the picture. Text is drawn differently on each operating system, so record and compare on the same one.

The web tests need `binaries.executable()` on the `js` and `wasmJs` targets, and Android device tests need
`androidx.compose.ui:ui-test-manifest`.

## Good to know

- Revisions must keep rising, also across server restarts, or signed clients refuse the screen. `LiveDocuments` uses the clock.
- Queued actions run later, against newer data. Your server should check that a price or stock level still holds.
- Numbers are doubles. Send 64-bit ids as strings.
- Built-in storage is not encrypted. Mark private paths as `sensitive`, which are never stored, or pass your own `Storage`.
- `desktopConnectivity()` sees whether a network is up, not whether the internet is reachable.
- Weft catches errors while resolving a node. An exception thrown inside your own custom renderer is still yours.
- Apple allows server-driven layout, but review guideline 2.5.2 before you ship behaviour that changes what the app is.


## Everything it does

**Trust**
- `DocumentVerifier` checks Ed25519 signatures on every target, and rejects expired, swapped and rolled-back documents. Live patches are signed too.
- `Policy` limits hosts, link schemes and actions. Expressions have a step budget and no access to your code.
- `sensitive` paths are masked in logs, analytics, the inspector and the offline queue, and are never persisted.
- Limits on size, depth, nodes and repeats. A bad node shows its `fallback` or disappears; the rest of the screen stays.

**Resilience**
- Optimistic updates with precise rollback, even if a live update lands in between.
- Offline mutations persist, replay in order, carry an `Idempotency-Key`, and send themselves when the network returns.
- Stale-while-revalidate cache with a bundled copy for first launch. A broken payload never replaces a working one.
- `Capabilities` lets the server see what each app version can render. See [Old app versions](#old-app-versions).

**Logic without releases**
- 78 expression functions, pipes and lambdas: `items |> filter(it.price > 10) |> sum(it.price)`.
- State machines with guards and timeouts, computed values, watchers, timers, data sources, validation rules.
- 53 actions with `then`, `catch` and `finally`, plus your own.
- Undo and redo, persisted state, plural-aware translations, deterministic experiments.

**UI**
- [107 components](components.md), including charts, calendar, QR codes, drag to reorder, chat, tables and markdown.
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
- `Releases` fails a test when a screen would not work on an app version you have released.
- `Linter` finds broken expressions, unknown components, dead machine states, duplicate ids, low contrast, missing labels and
  missing translations. Run it in CI or in your CMS.
- `WeftInspector` shows the timeline, state and lint results, and can jump back to any earlier state.
- `HtmlRenderer` turns a document into static, script-free HTML for search and link previews.

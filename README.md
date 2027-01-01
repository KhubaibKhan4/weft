<p align="center">
  <img src="docs/images/hero.png" alt="Weft: server-driven UI for Kotlin Multiplatform, on Android, iOS, desktop and web" width="100%">
</p>

<p align="center">
  <a href="https://github.com/KhubaibKhan4/weft/actions/workflows/ci.yml"><img src="https://github.com/KhubaibKhan4/weft/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI status"></a>
  <img src="https://img.shields.io/badge/version-0.2.0-0B6E4F" alt="Version 0.2.0">
  <img src="https://img.shields.io/badge/Kotlin-2.5-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.5">
  <img src="https://img.shields.io/badge/Compose%20Multiplatform-1.13-4285F4" alt="Compose Multiplatform 1.13">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache%202.0-blue" alt="Apache 2.0 license"></a>
</p>

<p align="center">
  <a href="#quick-start">Quick start</a> ·
  <a href="#from-figma-to-a-working-screen">From Figma</a> ·
  <a href="docs/tutorial.md">Tutorial</a> ·
  <a href="docs/guide.md">Guide</a> ·
  <a href="docs/workflows.md">Starter kits, previews and operations</a> ·
  <a href="docs/components.md">Components</a> ·
  <a href="docs/protocol.md">Document format</a> ·
  <a href="docs/research.md">Comparison</a> ·
  <a href="CHANGELOG.md">Changelog</a>
</p>

Weft lets your server decide what your app shows. The server sends a screen as JSON, and Weft draws it with Compose on Android, iOS,
desktop and web, runs its logic safely, and keeps it working when the network or the payload lets you down.

<p align="center">
  <img src="docs/images/live.gif" alt="A command on the server starts a sale, and the open shop screen shows a banner and new prices at once" width="820">
</p>

> [!NOTE]
> Weft is new. The API and the wire format may change before 1.0, and nobody runs it in production yet.

## Why Weft

- **Safe to receive.** Screens and live updates can be signed, so a changed, expired or rolled-back one is refused. Private fields are
  masked in logs.
- **Works offline.** Actions show their result at once, wait in a queue, and are sent when the network returns. A broken payload never
  replaces a working screen.
- **Live.** Each client receives only the difference from the version it has, and keeps what the user typed.
- **Logic without a release.** Expressions, state machines, validation, timers, experiments and undo, all in the document.
- **Careful releases.** Show a new screen to 5% of users first. It is taken back by itself when too many of them have a problem.
- **Checked before it ships.** The linter finds broken expressions, low contrast, missing labels and missing translations.
- **Starts from your design.** Import frames from Figma, and get screens with real fields, buttons and links between them.
- **Ready for AI agents.** Runs the A2UI 1.0 basic catalog, and draws a screen while a model is still writing it.

## Screens

Each of these is drawn from JSON, using the sample in this repository.

| Shop | Inputs | Display |
|:---:|:---:|:---:|
| <img src="docs/images/shop.png" alt="Shop with quantities, likes and an order button" width="250"> | <img src="docs/images/inputs.png" alt="Calendar, drag to reorder and a poll" width="250"> | <img src="docs/images/display.png" alt="QR code, chat bubbles, flip card and quote" width="250"> |
| **Charts, dark theme** | **Forms** | **AI agent form (A2UI)** |
| <img src="docs/images/charts.png" alt="Heatmap, radar, candlestick and scatter charts" width="250"> | <img src="docs/images/signup.png" alt="Sign-up form with steps and validation" width="250"> | <img src="docs/images/agent.png" alt="Trip booking form sent by an agent" width="250"> |

There are [127 components](docs/components.md), 60 actions and 78 expression functions. You can add your own.

## From Figma to a working screen

Weft turns a Figma design into a screen that people can use. You do not have to build it again in code.

<p align="center">
  <img src="docs/images/figma.gif" alt="A sign-up design in Figma becomes a Weft screen, where someone types an email and a password. A tea shop design follows." width="820">
</p>

1. **Copy it.** Select your frames in the Figma desktop app, run the [Weft plugin](docs/guide.md#start-from-a-figma-design), and press
   **Copy for Weft**.
2. **Import it.** In the dashboard, press **Import** and paste. Each frame becomes a draft that users do not see yet.
3. **Connect it.** The dashboard lists what a design cannot say, such as where a form is sent or where a list comes from. Fill that in
   without writing JSON, then release the screen.

| In Figma | In Weft |
|---|---|
| Auto layout | Rows and columns that adapt to the phone |
| Layers named `Button`, `Text field`, `Checkbox`, `Switch` and similar | The real component |
| Color variables, with their dark mode | The screen's theme |
| Prototype links | Navigation between screens |
| Icons and pictures | Drawings, and pictures that [your server keeps](docs/guide.md#start-from-a-figma-design) |

Font families, animations and overlays are left out. No Figma account? The [tutorial](docs/tutorial.md) includes a design, and takes you
from there to a running app in about 20 minutes.

## Quick start

> [!IMPORTANT]
> 0.2.0 may not be on Maven Central yet. Until it is, clone this repository, run `./gradlew publishToMavenLocal`, and add
> `mavenLocal()` to your repositories.

The quickest way in is the [starter](starter/README.md): an app for Android and iOS, and a portal on your own computer to change its
screens in. To add Weft to an app you have:

```kotlin
// App, in commonMain
implementation("io.github.khubaibkhan4:weft-compose:0.2.0")
implementation("io.github.khubaibkhan4:weft-ktor:0.2.0")

// Server
implementation("io.github.khubaibkhan4:weft-server:0.2.0")
```

**1. Describe a screen on the server**

```kotlin
val home = document("home") {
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

get("/ui/home") { call.respondText(home.encode()) }
```

**2. Show it in the app**

```kotlin
@Composable
fun App(client: HttpClient) {
    val config = remember { WeftConfig(transport = KtorTransport(client), baseUrl = "https://api.example.com") }
    val router = rememberRouter { scope, saved ->
        val screens = KtorDocumentLoader(client, "https://api.example.com/ui")
        Router(DocumentRepository(screens, config.storage), "home", scope, config, restored = saved)
    }
    WeftHost(router)
}
```

`WeftHost` handles loading, errors and the back button. To start from a design instead, follow the tutorial
[from Figma to a running app](docs/tutorial.md). The [guide](docs/guide.md) adds disk storage, signing, live updates, images and
your own components, and explains what [old app versions](docs/guide.md#old-app-versions) do with a component they do not know.

## How it works

```mermaid
flowchart TB
    subgraph Server
        DSL["Kotlin DSL or any JSON"] --> Live["LiveDocuments: versions and differences"] --> Sign["Sign"]
    end
    subgraph App
        Verify["Verify, and check what this app supports"] --> Session["Session: state, logic, undo"]
        Session --> UI["Compose UI"]
        Verify <-->|"last good copy"| Cache[("Cache")]
        UI -->|"actions"| Queue["Offline queue"]
    end
    Sign -->|"HTTP and event stream"| Verify
    Queue -->|"when online"| Server
```

| Module | What it does |
|---|---|
| `weft-core` | Documents, expressions, state, actions, patches, signature checks and the linter. No UI. |
| `weft-compose` | Draws screens with Compose. Includes an inspector with time travel. |
| `weft-server` | The Kotlin DSL, `LiveDocuments`, and HTML output for search engines. |
| `weft-postgres` | Keeps screens and rollouts in PostgreSQL, for several servers. |
| `weft-dashboard` | A page on your Ktor server to edit screens, translate them, compare versions, and release them step by step or at a set time. It also [imports designs from Figma](docs/guide.md#start-from-a-figma-design). |
| `weft-portal` | A website for a whole team: accounts, several apps, a map of how screens connect, A/B tests, analytics, crash reports and app settings. [Run it](docs/guide.md#run-a-portal-for-several-apps) in your Ktor server, or [with Docker](docs/guide.md#host-the-portal-with-docker). |
| `weft-ktor` | HTTP, screen loading and live updates. |
| `weft-coil` | Optional image loading with Coil 3. |
| `weft-lottie` | Optional [Lottie animations](docs/guide.md#animations) on every platform. |
| `weft-play-billing` | Optional purchases with Google Play. |
| `weft-revenuecat` | Optional purchases with RevenueCat, on Android and iOS. |
| `weft-schedule` | Optional reminders and background work: WorkManager and AlarmManager on Android, notifications on iOS. |
| `weft-test` | Tests for your screens: tap, type, fake the server, compare pictures. |

## Test your screens

`weft-test` opens a screen as an app would and lets a test use it. It runs on every platform, and the network and the clock are yours.

```kotlin
@Test fun likeWorksOffline() = weftTest(shop) {
    network.on("POST /like/{id}", """{"ok":true}""")
    goOffline()
    tap("128 likes")
    see("129 likes")
    goOnline()
    assertEquals(1, network.requestsTo("POST /like/{id}").size)
}
```

A test also fails when the linter finds an error, the screen reports a problem, or a request was not expected. The
[guide](docs/guide.md#testing) has the rest.

## Dashboard

[Manage screens and releases](docs/dashboard.md) or [run the connected Android demo](docs/app-services.md) to explore live analytics, build comparisons, issue triage, experiments, remote settings, messages and update policies.

## Playground

**[Open the playground](https://khubaibkhan4.github.io/weft/)**, with nothing to install.

Press **Build** to drag components onto the screen, click one to change it, and take the result with you through **Copy as Kotlin**. Or
edit the screen as JSON and see it drawn as you type, with problems marked on their line. Change its colors, try it on a phone, tablet or
desktop, and press **Watch it live** to see a server update arrive. A share link holds the whole screen, so nothing is
stored on a server.

<p align="center">
  <img src="docs/images/playground.jpg" alt="The playground during a live update: samples on the left, the JSON with changed lines marked, and the shop on a phone" width="820">
</p>

To run it yourself:

```bash
./gradlew :playground:wasmJsBrowserDevelopmentRun
```

## Platforms

| | Android | iOS | Desktop | Web (JS) | Web (Wasm) |
|---|:---:|:---:|:---:|:---:|:---:|
| Rendering | ✅ | ✅ | ✅ | ✅ | ✅ |
| Disk storage | ✅ | ✅ | ✅ | ✅ | ✅ |
| Network monitoring | ✅ | ✅ | Local network only | ✅ | ✅ |
| Choosing a file to upload | ✅ | ✅ | ✅ | ✅ | ✅ |
| Share sheet | ✅ | ✅ | Copies the text | Where the browser has one | Where the browser has one |

Android needs `minSdk` 24 and, because of Compose 1.13, `compileSdk` 37.1. iOS builds cover arm64 devices and Apple silicon simulators.
Weft has no video or audio player of its own; you can plug one in.

## Try the sample

The sample works on its own, with a pretend server inside the app.

| | |
|---|---|
| Desktop | `./gradlew :sample:run` |
| Web | `./gradlew :sample:wasmJsBrowserDevelopmentRun` |
| Android | `./gradlew :sample-android:installDebug` |
| iOS | Open `sample-ios/Weft.xcodeproj` |

To use a real server, start [sample-server](sample-server/src/main/kotlin/sample/server/Main.kt) and press **Local server** in the app:

```bash
./gradlew :sample-server:run
```

Open the shop, then start a sale and watch the screen change:

```bash
curl -X POST http://127.0.0.1:8787/admin/sale/20
```

The server listens on your computer only and signs with a public demo key. On a physical Android phone, run
`adb reverse tcp:8787 tcp:8787` and point the app at `localhost`.

## Contributing

Issues and pull requests are welcome. [CONTRIBUTING.md](CONTRIBUTING.md) explains how to build and test.

## License

[Apache License 2.0](LICENSE). The icon shapes come from Material Icons (Apache 2.0), and the signature check follows TweetNaCl (public
domain).

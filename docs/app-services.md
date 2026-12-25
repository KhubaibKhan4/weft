# App services and dashboard operations

The dashboard includes a live analytics view, issue triage, A/B tests, release recovery, typed remote settings, build policies and in-app announcements. This guide covers the connection between the app and the server. See [Dashboard workspaces](dashboard.md) for team access, screen generation, Slack and email.

## Try the complete demo locally

From the repository root, use a JDK compatible with the Gradle project and configure the Android SDK for the sample app. Run the dashboard and the Android build in separate terminals.

```sh
WEFT_DEMO_PORT=8792 ./gradlew :weft-dashboard:demo
```

```sh
./gradlew :sample-android:assembleDebug -PweftDemoPort=8792
```

Open [Development](http://127.0.0.1:8792/weft/) or [view-only mode](http://127.0.0.1:8792/look/). Install the debug APK on the Android emulator. The emulator uses `10.0.2.2` to reach this computer. A normal build without the port skips this integration. The demo has no production login. Keep it on loopback.

- **Published screens** — With the connected debug APK, tap **Server** or **Local server**. Home loads from this dashboard. Tap **Order** to open the offer. The offer button records the ordered goal for consenting installations. Use the dashboard to publish or roll back a screen and watch the app receive signed updates. The demo uses the public sample signing fixture. Never trust that key in a production app. The normal sample build still targets the separate sample server.
- **Device events** — Android asks before sharing diagnostics. Choose Allow in a test instance, then select **Analytics → Emulator** in the acquisition source filter. Choosing Skip still lets the app fetch update policies. If you want to test the prompt again, use a fresh emulator profile.
- **Optional update** — The demo APK uses build 110. The Android policy recommends 112 and requires at least 108. Dismiss the optional prompt to see the sample announcement.
- **Required update** — In **In-app updates**, preview an installed build below 108. To exercise the gate on the emulator, temporarily set the minimum to 111 and foreground the sample. Change the minimum back to 108 and foreground it again. The demo store link is a placeholder. Set the URL to your actual store listing before deployment.
- **Live analytics** — The dashboard labels sample traffic. Demo data includes generated device, campaign, purchase and issue events. None of these figures describe a real release.
- **Compare or reverse a release** — Open `account` and use History. The demo starts with two revisions. The `home` screen has a rollout and `offer` has an experiment. `rewards` has a scheduled change.
- **Device-only traffic** — Launch with `WEFT_DEMO_TRAFFIC=off WEFT_DEMO_PORT=8792 ./gradlew :weft-dashboard:demo` to disable both event and experiment traffic generators. The demo still starts with sample screens and settings. No synthetic reports are added.
- **External integrations** — The local demo ignores provider credentials by default. For trusted local tests only, set `WEFT_DEMO_INTEGRATIONS=on` and supply the [provider variables](dashboard.md). Prompts and release actions can then contact external services. Keep the unauthenticated demo on loopback.
- **Other environments** — Staging and Production in this demo have isolated in-memory stores. Restarting the process resets the demo.

## Connect a server

Keep the app endpoint separate from operator access. Supply independent authentication callbacks. The app identity must be a stable opaque audience identifier, and should never be an email, phone number or advertising ID. Use HTTPS in deployment.

```kotlin
val space = DashboardWorkspace("Production")
// Opt in only when permitted to keep device and activity data on this server.
space.persistAnalytics(java.nio.file.Path.of("/srv/weft/production-events.jsonl"))
space.persistOperations(java.nio.file.Path.of("/srv/weft/production-operations.json"))
space.persistConfiguration(java.nio.file.Path.of("/srv/weft/production-settings.json"))
val releases = SavedRollouts(store, onRollback = { screen, _ ->
    space.notifyRelease(screen, "Automatic rollback")
})
// Call releases.sync() before serving traffic. Start releases.follow in the application scope.
routing {
    route("/operations") {
        weftDashboard(space, releases, store, goals = listOf("purchase", "registered")) { call ->
            staffFromSession(call)
        }
    }
    route("/mobile/weft") {
        weftAppServices(space) { call -> opaqueSubjectFromAppSession(call) }
    }
}
```

`store`, `staffFromSession` and `opaqueSubjectFromAppSession` come from the host application. Never accept the demo header in production. Restrict cross-origin access and enforce rate limits per account and service at your ingress. Event uploads are limited to 8 KiB and 30 per session per second. The per-session check alone does not limit callers who rotate session keys.

**Persistence boundary.** The configured settings file is replaced atomically by one writer and retains up to 20 published versions including the current one. Use one owner process and a dedicated writable directory. It is not a shared database. Without this file the settings reset on restart. Screen releases and history use the supplied ScreenStore. For multiple replicas, route app telemetry, configuration management and the corresponding dashboard to the same owner, or provide a shared service before scaling out.

## Send events and load settings

Use `weft-ktor` with a host-authenticated client. Give it trusted service URLs, timeouts and a redirect policy. Keep a single instance for the session.

```kotlin
val app = WeftAppClient(
    client, "https://api.example.com/mobile/weft", "Android", 110,
    device = "Pixel 9", os = "Android 16", source = "Search",
    campaign = "Spring", country = "DE", network = "Wi-Fi"
)
val settings = app.configuration()
val values = settings["values"]?.toValue().asMap()
val config = WeftConfig(env = mapOf("remote" to values))

// Only after consent, in a coroutine owned by the app.
app.track("screen_view", screen = "shop", revision = 42, durationMs = 180)
app.track("tap", screen = "shop", revision = 42)
app.track("purchase", screen = "shop", revenueCents = 1200, token = eventToken)
```

Use a unique event token for each purchase. Reuse the same token if retrying delivery in the same session. The client retries 429, 502, 503 and 504 responses twice using the same payload. A duplicate returns false. Network exceptions still propagate. Handle them without blocking the UI, respect cancellation, and use a host queue if durable delivery is needed. The service suppresses duplicates within the retained session window. This is not a payments ledger.

- Fill in only the dimensions your app may collect. Unknown values stay unknown. The SDK does not look up IP location, collect advertising identifiers or contact Adjust. Acquisition labels are supplied by the host.
- The app sends a short event name and optional fields. Use `install`, `screen_view`, `tap`, `purchase`, `crash`, `error` and `bug` for the built-in views. Other named actions can also form funnel steps. Use USD cents consistently for revenue. Durations are milliseconds.
- Use `app.report(error, fatal = false, screen = "checkout")` to submit an exception category. For a manually identified defect, use `app.track("bug", "cart", code = "ClippedTitle")`. Use short stable codes. Avoid personal details in all fields. The event API does not take free-form stack traces or exception messages.
- A fatal crash may terminate the process before a request completes. Report a sanitized diagnostic on the next launch or use a crash SDK. A fatal signal sent to Weft is separate from a Firebase report.

## Read the analytics correctly

The live view receives server-sent invalidations, then fetches fresh authenticated aggregates. It also polls after two seconds of inactivity. A slower refresh setting uses polling only. Hidden dashboards stop watching and manual pause freezes live reporting. A reverse proxy should allow streaming on `api/insights/live`. Sessions are never listed individually.

The in-process telemetry buffer contains at most 20,000 events. Queries cover up to 24 hours and results are based on server arrival time. Busy apps may retain much less than a day. A restart clears the buffer unless analytics storage is enabled. Issue decisions reset unless operations storage is enabled. Group breakdowns return up to 25 labels per dimension, with seven visible in the charts. CSV exports contain the returned groups for the selected filters. Settings, messages and telemetry are not appropriate places for secrets.

| Metric | Definition |
| --- | --- |
| Active now | Distinct matching sessions seen in the last minute |
| Sessions | Separate client sessions with at least one matching event |
| Installs | Matching sessions containing an install event |
| Purchase rate | Sessions reporting a purchase divided by matching sessions |
| Funnel | Each session counts once per step when events arrive in the selected order |
| Crash-free sessions | Matching sessions with no reported fatal event divided by all matching sessions |
| P95 duration | Nearest-rank 95th percentile of reported durations |
| Relative lift | Candidate conversion rate divided by control rate, minus one. Unavailable when the baseline rate is zero |

The **Crash reports** tab groups by event type and code. Inspect the latest device, build, network, screen revision and up to five preceding events in the same filtered session. Editors and release managers can investigate, resolve or reopen groups. A new matching report reopens a resolved group. Build and revision summaries are observational. They do not automatically count toward the rollout guard.

## Experiments and recovery

Use the same stable subject when serving a rollout and recording a conversion. Serve the document through `releases.current(screen, subject)` and call `releases.reached("purchase", subject)` only after a confirmed goal. Client analytics alone do not establish a trusted conversion. The dashboard offers two variants, a fixed audience split and a single goal per screen. Results come from Weft's rollout counts, independent of analytics filters. Firebase A/B Testing and Firebase Remote Config are not required.

For a problem attributable to a served candidate, submit a validated `ProblemReport` to `releases.problem` with the same subject. The existing guard requires both an affected-user count and a failure rate. Stop a running rollout with **Take back**. Use **Restore release** on an eligible published revision when there is no pending plan or rollout. Restore checks the current version, expiration, lint errors and release permission, saves a new revision and leaves drafts intact.

## Remote configuration and update policy

Publish flags, numbers, text or announcements by audience percentage and platform. Use a stable subject for consistent assignment. At zero percent an item is paused and omitted. Define safe local defaults. App configuration is visible to recipients and is never an authorization system. Inspect a prior version before reverting. A rollback restores all parameters, updates and announcements in that version.

In SDUI expressions use `env.remote` with the parameter key. For existing sessions call `session.setEnv("remote", values)` when new settings arrive. The Android example updates every screen in the navigation stack.

Wrap the app's navigation root in `WeftAppGate(settings, openStore = { url -> openVerifiedStore(url) }) { AppContent() }`. Accept only the correct official store host for the platform. Below the minimum build, content is not composed. Between minimum and latest the app can dismiss the prompt. At the latest build or above there is no prompt. These prompts link to the store and do not install software silently. The update card in the component library is informational and does not impose a gate.

The Android example caches the last successful configuration and refreshes on foreground. A first offline launch uses local defaults. A remote prompt cannot guarantee enforcement for offline or modified clients. Enforce critical version requirements on the application server too. Dismissed announcements are remembered for the current composition only. They are in-app messages, not OS push notifications.

## Firebase Crashlytics for Android

The optional sample integration follows the [Firebase Android setup guide](https://firebase.google.com/docs/crashlytics/android/get-started) and [collection controls](https://firebase.google.com/docs/crashlytics/customize-crash-reports?platform=android). Normal builds exclude both the Gradle plugins and Firebase SDK.

1. Register the actual application ID in your Firebase project. The sample ID is `dev.weft.sample`.
2. Put the project's `google-services.json` under `sample-android/`. Git ignores this file.
3. Build with `./gradlew :sample-android:assembleDebug -PweftCrashlytics=true`. Add `-PweftDemoPort=8792` only for local demo testing.
4. On a test device, verify the consent prompt and use a test project to validate delivery. The sample sets screen and revision keys and reports sanitized nonfatal Weft problems after opt-in. Firebase's own crash reports live in its console. This dashboard does not import the Firebase console's history.

## Release health and team triage

Open Crash reports with the Build filter cleared. Compare a baseline and candidate from the same filtered time window. Purchase rate counts sessions with a purchase. Crash-free rate counts sessions without a fatal report. P95 is the 95th percentile of supplied durations. A dash indicates missing timing data. Differences describe observed traffic and do not establish a causal effect.

Editors and release managers can claim issues, set P1 through P3, investigate and resolve. Fresh reports reopen resolved issues. Refresh before retrying a stale edit. Tracked issues outside the current report remain available below the matching groups.

Call `persistOperations` before accepting requests to retain up to 200 activity entries and 500 issue decisions across restarts. Use a separate file per workspace with one writer and restricted permissions. This file includes names, notes, issue codes, ownership and timestamps. It excludes telemetry sessions and device details. Keep personal information out of notes and codes. If writing fails, check filesystem permissions and space. The next successful activity write saves the current state.

## Optional analytics storage

Call `persistAnalytics` at startup before accepting events. Deduplication and session grouping survive a restart. The single-writer file includes normalized dimensions, timing, purchase amounts, issue codes and salted hashes of session keys and retry tokens. Hashes are pseudonymous. Protect the file and directory and apply your consent, deletion and backup policies. Raw session keys, retry tokens and extra payload fields are excluded.

The server retains up to 20,000 events from the last 24 hours in reports. The disk log compacts at startup and after each batch of 2,000 writes. Older records can remain on disk until compaction, especially on idle servers. A corrupt log or a workspace mismatch prevents startup. Keep a backup and restore a valid file before restarting. The settings page indicates whether storage is enabled. On a write failure, the event endpoint returns HTTP 503. Retry the same event token after recovery. This is local storage for one owner process.

To test the connection independently of the Android emulator, start a fresh demo with `WEFT_DEMO_TRAFFIC=off WEFT_DEMO_PORT=8794 ./gradlew :weft-dashboard:demo`. In another terminal, run `node weft-dashboard/src/test/browser/delivery.cjs`. The test records a sample conversion twice and verifies it counts once, then restores an earlier sample account screen and reads the signed patch stream.

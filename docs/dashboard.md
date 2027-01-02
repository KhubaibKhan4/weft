# Dashboard workspaces

Run `./gradlew :weft-dashboard:demo` and open [Development](http://127.0.0.1:8790/weft/).
The environment menu opens isolated Development, Staging and Production stores on the same machine.
All three are sample environments. Restarting the demo clears them.
Try [view-only access](http://127.0.0.1:8790/look/) to the development screens.

## Review a change

1. Select **New screen** and choose a starting layout or a screen to copy. **Duplicate** inside the editor also starts a copy. Weft prefers the latest saved draft, removes preview replies, and assigns a new ID. Check copied actions, links, and data sources before publishing.
2. Open a published screen with a draft or an active rollout. **Compare versions** renders the live version alongside the draft, or the candidate when there is no draft. Phones stack on narrow displays.
3. **Review** holds the comments and approvals of a draft. Your screen store keeps them. **Activity** shows the last 200 events: releases come from the store, while drafts, comments and settings changes start over with the server unless you turn on [operations storage](app-services.md). Each screen also has its own History.
4. **Analytics** shows sampled candidate reach, reported problems, and A/B goal completion for active rollouts. Your app must report problems and your server must call `reached` for conversion data. These are current counts, without a historical time series.
5. **Settings** shows your effective permissions, notification configuration, generation availability and rollback thresholds. Configure them on the server.

## Configure one environment

The existing `weftDashboard(rollouts, store, ...)` route still works. For multiple environments use a distinct store, rollout manager, workspace and authenticated route per environment. Never share production credentials with a demo. Restrict production access in your login callback. The switcher navigates between local routes and does not copy or release data.

```kotlin
val env = System.getenv()
val workspace = DashboardWorkspace(
    name = "Staging",
    environments = mapOf(
        "Development" to "/dev/",
        "Staging" to "/staging/",
        "Production" to "/production/",
    ),
    slackWebhook = env["WEFT_SLACK_WEBHOOK"],
    resendKey = env["WEFT_RESEND_KEY"],
    emailFrom = env["WEFT_EMAIL_FROM"],
    emailTo = env["WEFT_EMAIL_TO"],
    generate = env["WEFT_AI_KEY"]?.let { key ->
        screenGenerator(env.getValue("WEFT_AI_ENDPOINT"), env.getValue("WEFT_AI_MODEL"), key)
    },
)
val releases = SavedRollouts(
    store,
    guard = RolloutGuard(maxFailing = 0.05, minFailing = 5),
    onRollback = { id, _ -> workspace.notifyRelease(id, "Automatic rollback") },
)
// Use the same releases instance for your app traffic and problem reports.
routing {
    route("/staging") {
        weftDashboard(workspace, releases, store) { call ->
            authenticatedDashboardUser(call) // Your login function returns DashboardUser or null.
        }
    }
}
```

Use the normal SavedRollouts sync and follow lifecycle. A report triggers automatic rollback only when both thresholds are met. Set `guard = null` to disable it. The dashboard displays the actual server rule.

## Optional services

- **Slack** uses an incoming webhook from hooks.slack.com. **Email** uses Resend. Supply all three mail settings with a verified sender or omit all three. Keep secrets in server configuration. The adapters send environment, screen name and operation for successful dashboard release actions, including scheduling. Actual execution of scheduled jobs outside the dashboard needs a separate hook. Delivery is asynchronous and best effort. Failures appear in Activity without secret URLs. There is no durable retry queue.
- **Create with AI** appears under **Screens** for editors after a generator is configured. Use a trusted HTTPS chat completions endpoint with a model supporting text responses. Only the prompt and layout instructions go to the provider. Apply your own rate and spend limits. The server rebuilds a layout from basic column, row, text and button nodes and lints it. Connect actions in the builder and review the draft before releasing. You can also supply a custom suspend function that takes a prompt and returns a Weft JSON document.
- The demo never uses external credentials. Test integrations in an authenticated staging environment.

## Organize screens

- Select the star beside a screen to add it to **Favorites**. **My drafts** uses the latest draft author. **Recently opened** lists the last 20 distinct screens you opened.
- Select a collection, choose a status, then search by screen name or draft author. The counts and colored bars represent the current collection before text search. Status counts can overlap.
- Switch between **Grid view** and **List view** or choose System, Light or Dark. The browser stores these preferences and screen IDs locally by route and dashboard username. Clearing site data removes them.
- Press **Ctrl K** or **⌘ K** in the dashboard to open a screen or command. Use arrows and Enter to select it or Escape to cancel. Press **/** to focus library search. The embedded editor has its own keyboard controls.
- **Releases** shows what is running and for how many people, what is planned in local time, every live screen, and the latest releases with who made them. **Activity** filters the current feed by type and text.
- **Export CSV** saves only the current results from the library or activity feed. Library exports include rollout and conversion counts. Treat exports as private workspace data.

## Compare and share

Choose **Compare versions** on a screen with two or more available versions. Select a pair of live, candidate, draft or retained revisions. **Show changes** compares JSON fields by path, including array indices, and shows up to 300 differences. **Show phones** returns to the interactive previews. The dialog uses a snapshot from when it opened.

**Copy link** opens the same screen for a colleague who already has permission. **Save JSON** downloads the latest draft, including edits in progress, or the current screen when no draft exists. Review it for sensitive preview data before sharing.

## Browser regression test

Run the in-memory demo on port 8790 with the default sample screens. With Node.js, Chrome and the Node module `playwright-core` available, run this command from the repository root.

```sh
node weft-dashboard/src/test/browser/dashboard.cjs
```

The test uses an isolated Chrome profile and adds a note to the demo home screen. It checks preferences, keyboard shortcuts, navigation, filtered exports, comparison, mobile width and read-only access.

## App services

Read [App services and dashboard operations](app-services.md) for the emulator, device analytics, experiments, issue reports, Firebase Crashlytics, remote configuration and required or optional updates.

The Figma importer accepts pasted JSON or a dropped file from the Weft plugin. Review frame names, draft conflicts and notes, then select only the frames to import. Already drafted frames start unchecked. The UI filters images to those referenced by the selected documents. Check the resulting draft and missing connections before publishing.

For AI generation, use **Create with AI** with a server-configured provider. Try the example prompts, look at the screen on a phone and create a draft. With `DashboardWorkspace.writer`, editors can also copy a screenshot, plan a flow, and change, repair or translate a screen. A browser never receives the provider key.

For build comparisons, assignment and priority changes, run `WEFT_DEMO_PORT=8793 node weft-dashboard/src/test/browser/triage.cjs` against a separate demo on port 8793. This test changes issue metadata.

## Phone and tablet controls

Use the bottom bar for Screens, Analytics and Releases. **More** opens the full menu, account details and theme. Tap **Filters** to narrow telemetry by device, network, OS, build, screen revision or acquisition information. The count on the button includes active filters even when the panel is collapsed.

Open a screen and use **Builder** to jump between the preview, parts, properties and JSON. Tap **Release** for comparisons, publication, review and history. Switching panels keeps the loaded draft in place.

Run `WEFT_DEMO_PORT=8790 node weft-dashboard/src/test/browser/mobile.cjs` against a fresh demo with Chrome and playwright-core installed. The smoke test checks phone and tablet sizes, landscape layout, dialogs, component search and release navigation.

### Advanced editor components

The component picker includes built-in renderer types and editable blocks composed from those types. Use the Layout, Navigation, Media, Maps, Commerce, Finance, Forms, Social, AI and Native categories to find the corresponding parts. Blocks insert independent state fields into the draft. Replace sample data with project bindings before releasing.

Parts labeled **host required** emit an SDK event. Handle only the events your app supports and validate the payload before launching a platform UI or contacting a backend.

| Event | Payload and integration |
| --- | --- |
| `weft.cart.add` | `sku` and `quantity`. Validate inventory and pricing in the commerce backend. |
| `weft.checkout` | `orderId`. Look up the order in the authenticated backend before opening checkout. |
| `weft.comment`, `weft.prompt` | `text` from the composer. For streaming chat, register a host channel with `StudioTransport` and configure a live feed to update the inserted reply field with the accumulated Markdown. |

The document-upload block uses the standard SDK file picker. Set its upload path to your app's authorized endpoint and enforce file size and content rules on the server.

#### Maps, PDFs and device controls

- **Embedded map**, **Location picker** and **Route tracking** support an app-provided raster image. Use a north-up equirectangular image and set its north, south, west and east bounds in degrees. Route points and the live position use objects with `latitude` and `longitude`. Bind a feed to the marker to track it. Location selection writes coordinates to the configured state field. The separate **Tiled map and GPS** part supports XYZ tiles and foreground location tracking. The browser preview defaults to OpenStreetMap tiles. Native apps supply an HTTPS `tiles` template containing `{z}`, `{x}` and `{y}`, plus the provider attribution, and use their existing SDK image loader. Use a provider licensed for your app and configure its cache and identification requirements. [OpenStreetMap tile policy](https://operations.osmfoundation.org/policies/tiles/). GPS starts when the user taps **Start location tracking** and stops on request or when the component leaves the screen. Centering on your position requests tiles for that area.
- **PDF viewer** opens a file selected by the user, up to 20 MiB, and renders it locally on Android and iOS. In the browser, **Open PDF preview** uses the browser's PDF reader in a dialog. The browser needs inline PDF support for that preview.
- **Camera** opens system capture and displays the captured image in the current view. **Barcode scanner** reads supported codes from the live camera or a selected photo on Android and iOS and writes the decoded string to state. Camera previews and selected photos are not sent to a backend.
- **Biometric verification** surfaces a local success event. Use the SDK event for local UI updates and keep backend authentication and authorization in the host application. **Share sheet** opens the system chooser where supported.
- iOS host apps need `NSCameraUsageDescription`, `NSFaceIDUsageDescription` and `NSLocationWhenInUseUsageDescription` in their Info.plist. The sample and starter include these keys. Device-dependent parts show an unavailable state on unsupported hosts.

# Starter kits, live previews and operating Weft

## Start a project

Sign in and open **Templates → App starter kits**. Explore a kit and create a project. Each installation writes four linked drafts to a new project and opens Flows. It includes sample state, light and dark colors and animated cards. Changes to sample controls stay on the current screen. No money moves, messages leave the app or reservations are made.

| Kit | Routes in order | Replace before launch |
|---|---|---|
| Fieldwork · E-commerce | home → product → bag → order | Load your catalog and maintain cart quantities across routes. Confirm orders on the server. |
| Ledger · Fintech | home → recipient → review → receipt | Supply authorized balances and recipients. Replace the sample transfer with an authenticated operation. |
| Saffron · Food delivery | home → dish → basket → tracking | Bind the menu, selected options, pricing, availability and order status. |
| Stride · Fitness | home → routine → workout → summary | Load routines, save progress and calculate completed activity. |
| Circle · Social | home → group → conversation → replies | Bind membership, messages and moderation controls. |
| Harbour · Travel | home → stay → booking → itinerary | Load dates, availability, pricing and a confirmed reservation. |

In **Flows**, select a node, choose **Add or replace a rule**, choose the trigger and destinations and save the draft. Existing actions require replacement confirmation. Use Undo to restore the earlier draft. The last lane identifies screens with no static path from the selected start. Dynamic routes and external app links are outside that analysis.

- A condition reads a boolean state path such as `eligible`. Authentication reads a host-supplied boolean in `env.params`, defaulting to `signedIn`. The guard applies to this navigation action. Protect every private resource independently on the server.
- API rules perform GET through the SDK network policy. Leave the response field empty for HTTP success or specify a boolean such as `data.allowed`. Errors use the alternative route.
- Validation runs the screen's existing input rules. HTTPS deep links use the host URL handler. Register Universal Links or Android App Links in the host for native routing.

## Connect a Kotlin Multiplatform host

Use **Settings → Connect your app** for the selected project's URL and app key. Add the matching versions of weft-ktor and weft-compose. The shared module needs an HTTP client, application scope, per-install ID, platform storage and a host. Start each kit at home. For example, given your existing WeftConfig and storage, use the same registry for the capability declaration and the renderer.

```kotlin
val registry = RendererRegistry.Default
val supported = registry.capabilities(config)
val portal = PortalClient(client, portalUrl, projectId, appKey, scope,
    capabilities = supported, user = { installationId })
val repository = DocumentRepository(portal.screens, storage, capabilities = supported)
val router = Router(repository, "home", scope, config, live = portal.live)
```

Use [persistent platform storage and native components](guide.md) and bundle an initial screen for the very first offline launch. The server returns HTTP 406 for an incompatible screen when a client declares capabilities. An incompatible live patch ends that stream. Clients omitting the header retain the legacy behavior. Test your oldest supported registry before releasing destinations, then release home.

## QR preview without rebuilds

1. Use an HTTPS portal reachable by the phone. For local demos run `PHONES=yes PORT=8798 ./gradlew :weft-portal:demo` on a trusted network. The separate preview listener is on the next port. A phone cannot reach the development machine at localhost.
2. Open a screen and choose **On a phone**. Scan the QR with the phone camera. The browser renders the draft. For the native renderer install the [Android sample](../sample-android) or [SwiftUI sample](../sample-ios/Weft/WeftApp.swift) once, open the preview in the app and verify the host.
3. Close the desktop code dialog and edit a button, image or entrance motion. Saves wake local listeners. Other instances recheck about once a second. An invalid edit retains the last usable draft. Choose **End all links** when finished. Treat QR links as secrets, valid for up to a day.
4. Custom native components must already exist in the preview build. Use the same renderer registry as the app. **Settings → Lottie animations** accepts self-contained public JSON under 199 KB. Use the returned immutable URL with the weft-lottie registry extension. Never upload private data.

## CLI and GitHub

Use Python 3 and a project token from API access. Pass WEFT_URL, WEFT_APP and WEFT_TOKEN through your environment. Use a viewer for exports and an editor for draft imports.

```sh
tools/weft list
tools/weft pull > screens.json
tools/weft push screens.json
tools/weft openapi api.json > bindings.json
```

Push imports drafts only and stops on existing drafts unless you explicitly use --replace-drafts. Review the export first. The OpenAPI 3 JSON command generates sources and initial state for GET operations, local references and simple path parameters. Supply path values through env.params. Merge the generated maps into a screen, configure the base URL and authorization in the host and trigger load when ready. Sources default to auto disabled. Review unsupported parameter and response shapes manually.

To propose snapshots in a private repository, enable WEFT_SCREEN_SYNC with the value enabled, set WEFT_URL and WEFT_APP as repository variables and put WEFT_READ_TOKEN in the screen-export environment. Permit Actions to create PRs. Run **Snapshot Weft screens** on the default branch. This exposes draft contents to repository readers. Keep credentials and private sample data out of screens.

## Production configuration

- Set PORTAL_PRODUCTION=true, PORTAL_URL to the public HTTPS origin, PORTAL_SECRET to a stable secret of at least 32 characters, and DATABASE_URL to a Neon PostgreSQL connection URI with TLS. Store credentials in server secrets. Never commit environment files. The production flag prevents the development memory fallback. The bundled Compose deployment otherwise defaults to its local database. For Neon use the standalone server or container with its environment set directly.
- Configure GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET for Google. For GitHub set GITHUB_CLIENT_ID and GITHUB_CLIENT_SECRET and register the portal origin plus /auth/github/callback in the [GitHub OAuth app](https://docs.github.com/en/apps/oauth-apps/building-oauth-apps/authorizing-oauth-apps). Sign in first and link GitHub under **Account → Password and sign-in**. No automatic matching by email. Protect credentials and restrict allowed deployment branches.
- The SDK routes allow up to 1,000 authenticated requests per project per second per process. Use gateway limits for distributed traffic and abuse control. Configure RELEASE_WEBHOOK_URL and RELEASE_WEBHOOK_TOKEN on the server for a trusted HTTPS receiver. It receives bearer-authenticated project, screen, action and timestamp fields for all projects. Delivery is best effort. Failures appear in activity.
- Check /healthz for liveness and /readyz for database connectivity. Set METRICS_TOKEN to expose bearer-protected /metrics with request and server error counters. Scrape across instances. Configure external alerting separately. The supplied Caddyfile compresses static assets.
- For nightly backups set WEFT_BACKUPS to enabled, WEFT_BACKUP_RECIPIENT to an age public recipient and WEFT_BACKUP_DATABASE_URL in the backup environment to a direct PostgreSQL connection for a dedicated database. Keep the identity and PORTAL_SECRET separately. Encrypted Actions artifacts are retained up to 30 days. Run the workflow manually and rehearse recovery before relying on it.
- To recover, isolate an empty recovery database from live clients. Set PGSERVICEFILE to a private libpq service file with a weft_recovery section pointing there. Set WEFT_AGE_IDENTITY to the age key file. Run `tools/restore-weft weft.dump.age` using PostgreSQL 18 tools. Check account and picture counts, preview screens on an isolated server and verify stored secrets with the original PORTAL_SECRET before switching traffic. The script does not redirect traffic.
- The portal image workflow builds on version tags. For deployment set WEFT_DEPLOY to enabled, WEFT_URL to the HTTPS origin and WEFT_DEPLOY_HOOK in the protected production environment. Configure the host to pull the published image when POSTed. Verify the deployed digest separately. Readiness alone does not identify a revision.

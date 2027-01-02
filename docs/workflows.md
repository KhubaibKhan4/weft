# Starter kits, live previews and operating Weft

## Start a project

Sign in and open **Templates → App starter kits**. Explore a kit to preview the four screens in the browser renderer. Use the screen selector to skip ahead, or use the controls in the preview to follow the sample flow. Switch between light and dark themes, review the required bindings and SDK setup, then choose **Create starter project**. Use **Link to this kit** to share the preview. Each installation writes four linked drafts to a new project and opens Flows. It includes sample state, light and dark colors and animated cards. Changes to sample controls stay on the current screen. No money moves, messages leave the app or reservations are made.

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
- API rules perform a GET or copy a saved data source through the SDK network policy. Leave the response field empty for HTTP success or specify a boolean such as `data.allowed`. Errors use the alternative route.
- Validation runs the screen's existing input rules. Enter a form ID to validate only that form. Select **Stay on this screen** to keep the user on the current page when a condition or request fails. HTTPS deep links use the host URL handler. Register Universal Links or Android App Links in the host for native routing.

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
2. Open a screen and choose **On a phone**. Scan the QR with the phone camera. The browser renders the draft. Native preview loads portal image assets from the approved preview address. For the native renderer tap **Open in app** on the QR page after installing the [Android sample](../sample-android) or [SwiftUI sample](../sample-ios/Weft/WeftApp.swift) once, open the preview in the app and verify the host.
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

Add `--include-writes` to the OpenAPI command to generate POST, PUT, PATCH and DELETE sources alongside GET. These sources remain disabled on screen open. Review the generated JSON bodies and configure authentication in the host transport.

For a CI compatibility check, save the target app build's `registry.capabilities(config).encode()` output to `screens/capabilities.json`. Run `tools/weft check screens/capabilities.json` with a project Viewer token. The report lists unsupported requirements per screen, prefers current drafts and exits with status 1 on an incompatible or invalid document. The optional GitHub snapshot workflow runs this check when that file exists.

To propose snapshots in a private repository, enable WEFT_SCREEN_SYNC with the value enabled, set WEFT_URL and WEFT_APP as repository variables and put WEFT_READ_TOKEN in the screen-export environment. Permit Actions to create PRs. Run **Snapshot Weft screens** on the default branch. This exposes draft contents to repository readers. Keep credentials and private sample data out of screens.

## Production configuration

- Set PORTAL_PRODUCTION=true, PORTAL_URL to the public HTTPS origin, PORTAL_SECRET to a stable secret of at least 32 characters, and DATABASE_URL to a Neon PostgreSQL connection URI with TLS. Store credentials in server secrets. Never commit environment files. The production flag prevents the development memory fallback. The bundled Compose deployment otherwise defaults to its local database. For Neon use the standalone server or container with its environment set directly.
- Configure GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET for Google. For GitHub set GITHUB_CLIENT_ID and GITHUB_CLIENT_SECRET and register the portal origin plus /auth/github/callback in the [GitHub OAuth app](https://docs.github.com/en/apps/oauth-apps/building-oauth-apps/authorizing-oauth-apps). Sign in first and link GitHub under **Account → Password and sign-in**. No automatic matching by email. Protect credentials and restrict allowed deployment branches.
- The SDK routes allow up to 1,000 authenticated requests per project per second per process. Use gateway limits for distributed traffic and abuse control. Configure RELEASE_WEBHOOK_URL and RELEASE_WEBHOOK_TOKEN on the server for a trusted HTTPS receiver. It receives bearer-authenticated project, screen, action and timestamp fields for all projects. Delivery is best effort. Failures appear in activity.
- Check /healthz for liveness and /readyz for database connectivity. Set METRICS_TOKEN to expose bearer-protected /metrics with request and server error counters. Scrape across instances. Configure external alerting separately. The supplied Caddyfile compresses static assets.
- For nightly backups set WEFT_BACKUPS to enabled, WEFT_BACKUP_RECIPIENT to an age public recipient and WEFT_BACKUP_DATABASE_URL in the backup environment to a direct PostgreSQL connection for a dedicated database. Keep the identity and PORTAL_SECRET separately. Encrypted Actions artifacts are retained up to 30 days. Run the workflow manually and rehearse recovery before relying on it.
- To recover, isolate an empty recovery database from live clients. Set PGSERVICEFILE to a private libpq service file with a weft_recovery section pointing there. Set WEFT_AGE_IDENTITY to the age key file. Run `tools/restore-weft weft.dump.age` using PostgreSQL 18 tools. Check account and picture counts, preview screens on an isolated server and verify stored secrets with the original PORTAL_SECRET before switching traffic. The script does not redirect traffic.
- The portal image workflow builds on version tags. For deployment set WEFT_DEPLOY to enabled, WEFT_URL to the HTTPS origin and WEFT_DEPLOY_HOOK in the protected production environment. Configure the host to pull the published image when POSTed. Verify the deployed digest separately. Published images report their commit in the `Weft-Build-Revision` readiness header. Deployment verification waits for both a successful readiness response and the exact commit. The configured host must pull the new image and preserve that header through its proxy.

## Weft account subscriptions

Pricing lives at `#/pricing`. Signed-in users can open **Your account → Billing** to see the current plan and usage. Monthly prices are in USD. Free allows 1 open project, Pro allows 10 for $19 and Team allows 50 for $100. Each co-owner uses a slot. Other roles do not. Closing frees a slot. New projects, copies, ownership changes and reopening enforce the quota. A downgrade preserves existing projects. These are account plans, separate from app purchase providers under Payments.

A project unlocks advanced features when at least one owner has Pro or Team. Free projects retain browser device previews, standard collaborator roles, and releases to everyone. Live QR preview creation, staged and scheduled releases, custom role creation, and write methods in the portal API tester require a paid owner. The Events page shows up to 7 days for Free projects and up to 90 days for paid projects. Existing app bindings and rollout recovery actions stay available after a downgrade.

### Enable checkout

1. In Stripe test mode create two active monthly, licensed USD recurring prices for 1900 and 10000 cents. Set `WEFT_STRIPE_PRO_PRICE` and `WEFT_STRIPE_TEAM_PRICE` to the two price IDs and `WEFT_STRIPE_SECRET_KEY` to a server-only test secret. Supply a persistent database and set `PORTAL_URL` to the public portal origin. Restart the portal. Missing billing configuration disables purchases. For an existing Team subscription, migrate it explicitly in Stripe before changing the configured Team Price ID. Deploying the portal does not change current Stripe charges.
2. Configure the [Stripe customer portal](https://docs.stripe.com/customer-management) for the same two prices. Enable plan changes, payment methods, invoices and cancellation. Review the proration, tax and cancellation policies in Stripe before enabling live billing. Use standard Stripe-hosted checkout and portal domains.
3. Sign into a new normal account. Choose Pro, complete [Stripe test checkout](https://docs.stripe.com/testing) and verify the project count and paid plan in Billing. Exercise cancellation and upgrade in the customer portal. The demo's Ann account is a Team fixture and has no real subscription.
4. For production switch to the corresponding live prices and secret on an HTTPS deployment with its own database. Do not mix Stripe accounts or test and live customers in one database. Keep billing secrets out of browser code, logs, screenshots and Git.

The portal creates a dedicated Stripe customer for the signed-in account. It queries Stripe for subscriptions on billing refresh and ownership increases, and caches the header status for up to 60 seconds. Only an active subscription matching a configured price grants a paid plan. Scheduled cancellation preserves access until the subscription ends. Unpaid, past-due and cancelled subscriptions grant Free limits. No webhook is required for this read-through implementation. Billing management and checkout use Stripe-hosted pages, and the return URL never grants paid access.

## Load Home from an API after a splash screen

The library contains six individually designed kits and 108 variations in 12 collections. Filter by category or search for the sample, app or screen name. An installation uses one project slot. Each kit starts at `home`.

1. In **Flows**, connect the splash screen to `home` using your existing navigation. For an automatic transition, choose **When the screen opens** as the trigger. Use a direct route, a condition expression, a host authentication flag or a GET response to select the next screen. Opening another screen replaces the startup screen in the back stack. Avoid cycles between automatic routes. Attach the request to Home so it runs when that screen starts.
2. Select **home → Add data block → Repeating list**. Use **GET when this screen opens** and enter `/api/home`. Choose **On button tap** for a manual request or **Sample data only** for an offline prototype.
3. Paste this fictional sample into **Sample JSON**.

```json
{"products":[{"name":"Canvas","price":"$48"},{"name":"Ink","price":"$12"}]}
```

4. Set **Object or array path** to `products`, **Title field** to `name` and **Value field** to `price`. The preview checks up to three sample rows locally. For a single object, use a metric tile, directory row, headline card, message preview or quote card. Paths accept dot-separated field names. Leave the path blank for the response root.
5. Save the draft. In a host app with a configured Weft transport and base URL, open Home. The SDK fetches JSON, displays loading or failure feedback, and binds returned rows. **Load data** runs the request again. Test the actual endpoint in the app before releasing. The portal does not proxy requests.
6. Reopen **Add data block** to edit or remove a saved block. Editing regenerates the selected block, including its children. Other screen content is retained. Undo is available immediately after saving.

Blocks use schema 1 components on column or lazyColumn screens. Each has a separate source and state key such as `dataBlock1`. To reuse its data in another text component, bind `{{dataBlock1.products[0].name}}`. Keep the block while using its bindings. The SDK calls external HTTPS hosts only when allowed by the app's policy. Configure authentication in the app transport for the intended host. Never put secrets or real customer data in a URL or sample. The document ships to clients.

## Configure and test requests

In **Flows → Add data block**, select GET, POST, PUT, PATCH or DELETE. Only GET can run on screen open. Writes require a tap. Data sources automatically retry reads only. Verify the remote state after a timeout before retrying a write.

- Use an HTTPS URL or an app-relative path. Supply public headers as a JSON object of strings, for example `{"X-Region":"west"}`. Write requests accept a JSON body, for example `{"quantity":2}`. Use an API that returns JSON or select **Success confirmation** for empty responses such as HTTP 204.
- Open **Test in browser** to send a real request to a separate HTTPS origin. For a relative URL, enter the test origin. Use a sandbox with CORS enabled for the portal origin, method and headers. The tester omits cookies, rejects redirects, times out after 15 seconds and accepts responses up to 256 KiB. A CORS error can occur after the server made a change.
- The tester supports bearer, Basic and API key authentication. Credentials and responses are temporary. **Mapping preview** switches between the last JSON response and the fictional sample. Keep a matching sample for save-time validation. The test sends literal JSON. SDK expressions are evaluated in the app only.
- For runtime authentication, supply short-lived credentials from the app's transport, for example the KtorTransport headers callback. Restrict that callback to the intended HTTPS origin and disable redirects. Never save private headers, tokens, passwords or real customer data in a document.
- To navigate after an API call, choose **Add or replace a rule → API response** on a separate button. Select the request and optionally enter a boolean response path. A rule copies the request at save time. Reapply after changes. To branch on data already loaded without calling the endpoint again, use a Boolean condition such as `dataBlock1.ready`.

## Preview and styling

**Build → Layout → Lazy Column** adds a bounded, scrollable list. iOS and Android use different phone frames. Tablet and Desktop show larger layouts where space permits. All four use the shared Compose web renderer. Verify native behavior on a device. Dropdowns use a rounded, filled field and checked selection menu.

**Design system → Theme library** offers eight original themes plus twelve hue families with nine presets each. Select a family, compare light and dark mode and save the desired colors, spacing, corners and type scale.

## Visual studio

### Arrange a project

In **Flows → Project canvas**, drag the background to pan. Scroll to move, or use Ctrl/Command and scroll to zoom. Drag a screen to reposition it. Shift selects several screens and Alt suspends snapping. **Fit** centers the board and **Auto layout** restores the route-based arrangement. The browser saves positions locally. These positions do not change published navigation.

Cards start with a text outline. **Preview** opens a Compose rendering for up to two screens at once. Choose a platform to inspect its overrides. **Edit screen** opens the builder. Return to Flows to change links.

### Design and compare

- Filter the library by family or search by name. Its 263 entries include 63 existing starters and 200 editable compositions across 20 families. Compositions reuse the existing SDK renderer. Prices, labels, charts and contacts are examples.
- Use **Layout** to apply one property to several layers. Select a width class or platform to write an adaptive override. Leave the value empty to remove that property. Choose a property supported by every selected layer.
- Switch devices to evaluate the corresponding platform rules. Tablet uses Android rules. **Rotate** changes the frame dimensions. **Compare** pairs the current draft on iOS and Android. The comparison follows document and appearance changes. Each preview has independent interaction state.
- **Ctrl/Command + K** opens commands, layer search and component insertion when the builder has focus. **History** restores a session revision. The dashboard retains its separate release history.

### Make a screen respond to data

1. In **Data → State**, create a variable called `visits` with JSON value `0`. Enable persistence only for non-sensitive values and configure storage in your host app. Use **Computed** for a derived expression such as `visits + 1`.
2. In **Data → Request**, add a GET source named `catalog` with the relative URL `/catalog`. For the preview enter a fictional mock response such as `{"name":"Canvas tote","price":48}`. This example is included in document metadata. Never put credentials or personal data there.
3. In **Data → Bind property**, select a text layer, set the property to `text` and enter `catalog.name`. To bind several fields in a card, use **Flows → Add data block**. Drag a field onto Title or Value, or use the corresponding button.
4. **Import endpoints** reads methods and paths from OpenAPI 3 JSON and Postman collection JSON locally. It drops query strings, origins, scripts, headers and bodies. Check paths for sensitive values and replace placeholders before testing. Import does not execute requests.
5. In **Logic**, choose screen open or a button. Add, reorder and condition actions before applying them. For example, set `visits` to `{{visits + 1}}` and show a toast. Parallel reads take comma-separated GET source names. The list loop displays a message per item. **Load next page** accepts a relative URL like `/orders?cursor={{next}}` and a destination such as `orders`. The SDK expects `items` and `next` and exposes `orders.items` and loading state.
6. Give a sequence a name to reuse it on the same screen. Applying a sequence appends a copy after existing actions. Use Undo or JSON to revise an applied chain. Requests already configured for automatic loading generally do not need another on-open action.

The app still owns transport authentication, access control and secure storage. The previews use the Compose web renderer. Check real-device behavior before publishing.

**GraphQL over POST** in the data block panel generates a JSON request from a query or mutation and a variables object. Review the generated body, confirm the endpoint and map fields under `data`. GraphQL can return HTTP 200 with application errors. Inspect the response before publishing. This composer does not implement subscriptions.

## Portal administration

Open **Account → Admin** with the portal administrator account. Search the project inventory and rename, close, or reopen projects. Reopening follows the original owners’ project quotas. Changes appear in project Activity. Use **Manage accounts** for account recovery.

Look up an account by email under **Subscriptions**. Refresh from Stripe to verify the plan and cancellation status. Use the Stripe customer link for subscription changes, invoices, and refunds. Those operations require access to the Stripe account.

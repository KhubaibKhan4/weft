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

## Animations

`weft-lottie` plays Lottie animations on every platform. Give the same registry to the view and to `capabilities`, so your server knows the
app can play them:
```kotlin
val components = RendererRegistry.Default.withLottie()
Router(DocumentRepository(loader, storage, capabilities = components.capabilities(config)), "home", scope, config)
WeftHost(router, registry = components)
```
An animation can be part of the screen, so it plays offline and is signed with it, or come from an address:
```kotlin
document("done") {
    animation("tick", File("tick.json").readText())
    content {
        column {
            lottie("tick", alt = "Done", loop = false) { on("finish") { navigate("home") } }
            lottie(url = "https://cdn.example.com/party.lottie", alt = "") { fallback { icon("star") } }
        }
    }
}
```
- **In the builder,** add an **Animation** and choose one of 36 that were drawn for Weft. Type to search them; everyday words work too, so
  "truck" finds `delivery`. For your own, press **Choose a Lottie file**, or drop a `.json` or `.lottie` file on the screen. Up to 1 MB goes
  into the screen. Put larger files on your server and use `url`; the builder does not load addresses, the app does.
- **Playing:** `loop` and `playing` are on unless you say otherwise. `speed` below 0 plays backwards. `progress`, from 0 to 1, shows one moment
  instead, for example to follow a slider.
- **Addresses** have to be `https`, unless you pass `allow`. The most is 10 MB.
- **If it cannot play,** or the app does not have `weft-lottie`, the node's `fallback` shows.
- Scripts inside an animation (Lottie expressions) never run, and pictures or fonts in separate files are not loaded.

## Reduced motion

Some people turn off animation on their phone, often because movement makes them unwell. Weft follows that setting on Android, iOS and the
web: screens and parts fade instead of moving, carousels wait for a swipe, loops and Lottie animations stand still, and confetti is left out.
A `finish` event still happens, so nothing waits for an animation that never plays.

Expressions can read `env.reducedMotion`. In your own components, ask `reducedMotion()`. For a switch in your app, or on the desktop, where
there is no setting to read, provide the answer yourself:
```kotlin
CompositionLocalProvider(LocalReducedMotion provides true) { WeftHost(router) }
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

## Edit screens while the app runs

`HotReload` loads your compiled screens again after each change, and the open app receives only the difference, so it keeps what you
typed. Add a second entry point to your server, for development only:
```kotlin
object MyScreens : HotScreens { override fun screens() = listOf(home(), shop(sampleItems)) }

fun main() {
    val hot = HotReload(MyScreens::class.java); hot.start()
    val server = DevServer(hot.live, port = 8787) // /ui/<screen> and /live/<screen>, on this computer only
    println("Serving on ${server.port}")
    Thread.currentThread().join()
}
```
Run it, and let Gradle compile in a second terminal with `./gradlew -t :server:classes`. Point `KtorDocumentLoader` and `KtorLiveSource` at
`http://127.0.0.1:8787`, or `http://10.0.2.2:8787` on the Android emulator. If the app checks signatures, pass `sign` to `DevServer`. A
screen that fails to build is logged, and the last working one stays. To try it here, run `./gradlew :sample-server:dev`, then
`./gradlew -t :sample-server:classes`, and choose **Local server** in the sample.

Your classes are loaded anew each time, so anything they keep in memory starts over. Libraries and Weft itself are not reloaded.

## Release to some users first

`Rollouts` shows a new version of a screen to a share of your users. The same user always gets the same version, and raising the share only
adds users.
```kotlin
val rollouts = Rollouts(onRollback = { screen, why -> alert("$screen was rolled back: $why") })
rollouts.publish(shop())          // Everyone
rollouts.start(newShop(), 5)      // 5% of users
rollouts.percent("shop", 50)
rollouts.finish("shop")           // Everyone, or rollback("shop") for nobody

get("/ui/{id}") { call.respondText(rollouts.current(id, userId)!!.encode()) }
sse("/live/{id}") { rollouts.changes(id, userId, revision).collect { send(data = it.encode()) } }
```
Open screens move along when the share changes, and keep what the user typed.

**It can stop by itself.** Let the app send its problems, and pass them on:
```kotlin
val reporter = ProblemReporter(transport, "https://api.example.com/problems", scope) // In the app
val config = WeftConfig(transport = transport, onProblem = reporter::report)

post("/problems") { rollouts.problem(ProblemReport.decode(call.receiveText()), userId) }
```
The new version is taken back when at least 5 people, and 5% of those who have it, reported a problem with it. Change that with
`RolloutGuard`. Take `userId` from your login, never from the request, or anyone could stop a rollout. Use one id per person: people without
one always get the published version.

`Rollouts` keeps everything in memory. After a restart, make the same `publish` and `start` calls again. With several servers, make them on
each one; every server counts problems on its own. Or save them:

## Find the screen in a bug report

A screen can change several times a day, so "the shop crashed" is not enough. The id and revision together say exactly what the user saw.

**Problems** that Weft notices have both. `ProblemReporter` sends them, or pass them to your own logs:
```kotlin
WeftConfig(onProblem = { log("${it.screen} revision ${it.revision}: ${it.message}") })
```
`revision` is 0 when no screen was open yet. `loading` is true when getting a screen or an update failed; the open revision is not to blame
then.

**Crashes,** also outside Weft, need to know which screen shows. `onScreen` is called when it changes, and with null when none shows:
```kotlin
WeftConfig(onScreen = { shown ->
    // Crashlytics
    crashlytics.setCustomKey("weft_screen", shown?.id ?: "none")
    crashlytics.setCustomKey("weft_revision", shown?.revision ?: 0)
    // Or Sentry
    Sentry.configureScope { it.setTag("weft_screen", shown?.id ?: "none"); it.setTag("weft_revision", "${shown?.revision ?: 0}") }
})
```
It is called before the screen is drawn, so a crash while drawing names the right one. Neither value says anything about the user.

**Then get that revision back.** Your server has to keep old ones. `SavedRollouts`, below, never deletes them:
```kotlin
val seen = rollouts.history("shop", limit = 1_000).firstNotNullOfOrNull { e -> e.document?.takeIf { it.revision == 42L } }
```
With the dashboard, open `api/screens/shop/versions/42` under its address, or pick the revision in the screen's history. Paste its JSON in the
[playground](https://khubaibkhan4.github.io/weft/) to see it. If your screens come from code, raise `revision` with every change and keep the
JSON you sent, or note which commit had which revision.

## Save screens and rollouts

`SavedRollouts` does the same with a database behind it. Screens and rollouts survive a restart, all servers show the same thing, and they
count problems together. `weft-postgres` has the store; bring your own driver and connection pool.
```kotlin
val store = PostgresScreenStore(dataSource)
val rollouts = SavedRollouts(store, onRollback = { screen, why -> alert("$screen was rolled back: $why") })

store.createTables()              // Or run PostgresScreenStore.SCHEMA with your migration tool
rollouts.sync()                   // Load everything before serving
rollouts.follow(scope) { log(it) } // Then pick up what other servers do, once a second

rollouts.publish(shop(), by = "ann")
rollouts.start(newShop(), 5, by = "ann")
rollouts.history("shop")          // Who did what, the newest first
```
Serve `current` and `changes` as above. Reading a screen never waits for the database: if it is down, each server keeps showing what it has,
and only changes fail. A `publish` with the same content as before does nothing, so it is safe to call at every start.

User ids are saved as hashes, only while a rollout or an A/B test runs. That is still personal data in most places, since anyone who can guess an id can
check for it. For another database, implement `ScreenStore`; `MemoryScreenStore` is there for tests.

### Release at a set time

A planned version shows to everyone from one time, and until another if you like. Then the version from before returns.
```kotlin
rollouts.schedule(saleShop(), at = friday.toEpochMilliseconds(), until = monday.toEpochMilliseconds(), by = "ann")
rollouts.endSchedule("shop")      // Before its time is over
rollouts.cancelSchedule("shop")   // Drop the plan. If it has begun, the planned version stays
```
`follow` begins and ends it, on whichever server gets there first. If no server runs at that time, the next one to start catches up; a plan
that is already over by then is only noted in the history. A screen has either a plan or a rollout, not both.

### Compare two versions

An A/B test is a rollout with a goal: something your server sees people do. Start it, and say when it happens.
```kotlin
rollouts.start(newShop(), 50, goal = "ordered", by = "ann")

post("/orders") { save(call.receive()); rollouts.reached("ordered", userId); call.respond(OK) }

rollouts.status("shop")?.test     // People and orders with each version, and a verdict
```
Use the same user id as in `current`. A person counts once, and only after opening the screen, so calling `reached` when no test runs is fine.
The verdict is `TooEarly` until each version has 100 people, and 20 people in all reached the goal. After that it names a winner only if chance alone
would show such a difference in fewer than 1 of 100 tests. That holds for looking once: who checks every hour and stops at the first winner
is wrong more often, so decide beforehand how long the test runs. `finish` gives the new version to everyone, `rollback` takes it back, and
the history keeps the numbers.

### Choose who gets a version

A rollout, a test and a planned release can each be for an `Audience` only, such as people in one country or with a new enough app:
```kotlin
val lahore = Audience(Rule("country", Compare.Is, listOf("PK")), Rule("app_version", Compare.AtLeast, listOf("2.4")))
rollouts.start(newShop(), 20, audience = lahore)   // 20% of the people who match every rule

rollouts.current(id, userId, facts = mapOf("country" to country, "app_version" to version))
```
Your server says what it knows about a person with `facts`. Pass the same ones to `current`, `changes` and `included`. Someone whose fact is
missing never matches, so they keep the version from before. After `finish`, everyone gets the new version.

## Edit and release in the browser

`weft-dashboard` adds a page to your Ktor server. People change a screen in the builder, which saves a draft that users do not see. Then
they release it to some users or to everyone, watch how many have a problem, and take it back if needed. Try it with
`./gradlew :weft-dashboard:demo`.

See [Dashboard workspaces](dashboard.md) for environment setup, analytics, notifications and AI generation.

In **Screen library**, select a count to filter the list, then search by screen name or draft author.
Counts cover all screens and can overlap. For example, an A/B test also counts as a rollout.
Choose **With issues** and sort by **Most affected users first** to review rollout problems.
**Next scheduled change** sorts by start time for upcoming releases and end time for running ones.
**Reset** clears the search and filter and restores name order.


```kotlin
routing {
    route("/weft") {
        weftDashboard(rollouts, store, linter = Linter(Catalog.Default + StoreMap.spec)) { call ->
            // Your own login decides. Null means no access.
            val person = call.sessions.get<Employee>() ?: return@weftDashboard null
            DashboardUser(person.email, canEdit = person.isDesigner, canRelease = person.isLead)
        }
    }
}
```
There is no login of its own, so never return a user without checking who it is. Someone without `canEdit` or `canRelease` can only look, and
that includes drafts. Releases are saved in the history under the user's name.

The builder also offers the [components of your own](#your-own-components) that the linter's catalog has. You drag them in and edit their
props like any other part. The preview draws a labelled box in their place, because their drawing code is in your app.

Pictures from the web are placeholders until you say where they may come from:
```kotlin
val images = HttpClient(CIO) { followRedirects = false }
weftDashboard(rollouts, store, loadImage = { url ->
    if (url.startsWith("https://cdn.example.com/")) images.get(url).takeIf { it.status.isSuccess() }?.readRawBytes() else null
}) { call -> /* ... */ }
```
Your server loads them, and everyone who can open the dashboard can ask for any address. So always check the address, as here. PNG, JPEG, GIF,
WebP and AVIF up to 10 MB work.

To add pictures of your own, say where to keep them. This is the same `saveImage` that [Figma imports](#start-from-a-figma-design) use:
```kotlin
weftDashboard(rollouts, store, saveImage = { name, bytes -> bucket.upload(name, bytes); "https://cdn.example.com/$name" }) { call -> /* ... */ }
```
Then select an image and press **Choose a picture**, or drop a picture on the screen. Before it is sent, the browser makes it at most 2,000
pixels wide or high and removes details such as where a photo was taken. GIFs are sent as they are, so they keep moving. The file's name
becomes the description, so check that it says what the picture shows.

To release a draft later, press **Release at a set time**. For [A/B tests](#compare-two-versions), list what your server counts:
`weftDashboard(rollouts, store, goals = listOf("ordered", "signed_up"))`. The page then has **Run an A/B test**, and shows the result so far.

To let people [choose who gets a version](#choose-who-gets-a-version), list the facts your server passes to `current`, with their values if
there are only a few: `weftDashboard(rollouts, store, facts = mapOf("country" to listOf("PK", "IN"), "app_version" to emptyList()))`.

### Manage your screens

- **Copy** a screen to start a new one from it.
- **Take it offline** if nobody should get it any more. Your server then answers that there is no such screen; apps that have it open or saved
  keep it until they load it again. Nothing is deleted, and you can bring it back. In code: `rollouts.takeOffline("offer")`.
- **Activity** lists who changed what on every screen.
- **Export all screens** saves them, drafts included, in one file. **Import** reads it in another dashboard, as drafts. That moves screens from a
  test server to the real one, and is a backup of the screens. It has no history, and pictures stay where they are.

### Review a draft

- **What changes:** the page lists, in words, how a draft differs from what is released.
- **Checks:** it looks for text that is hard to read in light or dark mode, pictures and buttons without a description, and translations
  that are likely to be cut off. Errors have to be fixed before a release; the rest is advice.
- **Comments:** people ask for a review, comment, approve, or ask for changes. This stays with the draft until it is released or discarded.
- **Two pairs of eyes:** with `weftDashboard(..., needsApproval = true)`, someone who did not work on the draft has to approve it first. Any
  later change needs a new approval. `DashboardUser(canApprove = ...)` says who may; without it, everyone who can release.

- **Screens from code:** use `rollouts.publishFirst(shop())` at startup. It publishes a screen only if the store does not have it yet.
  `publish` would replace what people released here.
- **Errors:** a draft that the linter finds errors in is saved, but cannot be released.
- **Two people, one draft:** the second one to save is asked which version to keep.
- **State from the server:** a release contains the screen as it was edited, with the state in its JSON. Values that differ per user belong in
  a `request`, or in your code after `rollouts.current(...)`.
- **Tables:** drafts need a new one. Call `createTables()` again, or run `PostgresScreenStore.SCHEMA`; both keep what is there.

### Translate a screen

Under **Languages**, press **Translate this screen**. Its texts move into the document's `strings`, and the screen gets `{{t('key')}}` in their
place. Add a language, press **Edit**, and type each text next to the original. The preview shows the language you press, from right to left
where that is how it is read.

- **Values in a text:** "Hello {{user.name}}" becomes "Hello {name}". Keep what is in braces; it can move to where the language needs it.
- **Missing texts** show in English if the screen has it, otherwise in the first language. The page counts them, and says so before a release.
- **New texts** that you add to the screen later wait under **Add to the list**.
- **What the app shows** follows `WeftConfig.locale`: `pt-BR`, then `pt`, then the fallback.
- **Not included:** texts inside expressions, such as `{{late ? 'Late' : 'On time'}}`, and what your server answers.
- **Letters in the preview:** the browser gets those that the built-in font lacks, such as Arabic or Japanese, from Google Fonts. Apps use the
  device's own.

To get suggestions, connect a translation service. The dashboard fills in the texts that are missing and marks them, and someone reads them
before they are saved. The texts go to that service, so choose one you may send them to:
```kotlin
weftDashboard(rollouts, store, translate = { texts, from, to -> service.translate(texts, from, to) }) { call -> /* ... */ }
```
A `Portal` takes the same `translate`. The `portal-server` program has none yet.

### Connect a screen to your server

**Connect**, on the right, lists what a screen still needs. Click a name to see the part. Each step changes the screen's JSON, so you can
undo it, change it by hand and copy it as Kotlin.

- **Buttons** open a screen, go back, or send values to your server. Before sending, the fields are checked. The button shows that it is
  busy, then the app shows your message and goes where you chose.
- **Lists** turn cards that look alike into a list from a `GET` address. The first card becomes the pattern, with a placeholder while it
  loads, a message when it fails or is empty, and **Try again**. A card that opens a screen passes the item's `id` along, which that screen
  reads as `env.params.id`.
- **One item** fills a details screen. Give it an address such as `/teas/{id}`, where `{id}` is the one that was passed along, and choose
  which texts and pictures come from the answer. It has the same placeholder, message and **Try again** as a list.
- **Checks** make a field required, or ask for an email, a link, a number or a shortest length.

Paste an example answer to fill in the names. Without one, the preview shows the items from the design. Examples are kept in the draft as
`meta.replies`, where everyone who can open the dashboard sees them. They are taken out when you release. To see a list or an item in the preview again,
press **Example** next to it.

To mark fields from the server, answer with status 422 and the names you send: `{ "errors": { "email": "Already in use" } }`. Addresses on
another server have to be in the app's `allowedHosts`.

## Run a portal for several apps

`weft-portal` is a website around the dashboard, with accounts and as many apps as you like. Each app has its own screens, team and numbers.
The [starter](../starter/README.md) has an app and a portal for your own computer.
Try it with `./gradlew :weft-portal:demo`. For your own server, run the `portal-server` program in this repository:
```bash
./gradlew :portal-server:installDist
DATABASE_URL=jdbc:postgresql://localhost/weft DATABASE_USER=weft DATABASE_PASSWORD=... \
  PORTAL_URL=https://weft.example.com PORT=8080 portal-server/build/install/portal-server/bin/portal-server
```
Or [host it with Docker](#host-the-portal-with-docker), which brings the database and https along.

It prints a code for the first account. Put a server with https in front of it, such as Caddy or nginx, that passes `PORTAL_URL` on to this
port. Without `DATABASE_URL` everything is forgotten when it stops. Or add the portal to a Ktor server you have:
```kotlin
val portal = Portal(PostgresPortalStore(dataSource).also { it.createTables() }, "https://weft.example.com", scope)
routing { weftPortal(portal) }
```

Anyone can read its public pages: features, platforms, templates, components, this documentation and the changelog. After signing up, four
steps lead to a first screen with your own words, in an app that is connected. The button in the header changes between light, dark and the colors of the device. Every project has:

- **Overview:** what is left to set up, the numbers of the last seven days, and what the team did lately.
- **Screens:** the [dashboard](#edit-and-release-in-the-browser) of that app, with everything it can do.
- **Flows:** a map of which screen leads where, and how often each was opened. It marks links to screens that do not exist and screens that
  nothing leads to, and **Connect a button** makes a button open another screen.
- **A/B tests:** all running tests with their result so far, the finished ones, and the goals.
- **Events:** how often something happened per day. Opened screens and problems count by themselves, and so does everything that a screen
  sends with `track`. Any event can be the goal of a test.
- **Team:** invite people with a link that works once. They can look, review, edit, release, or own the app.
- **Testers:** phones that show drafts before anyone else sees them, also while someone is editing. Add the id that your app gives as `user`.
  Someone who has the key and knows that id can see the drafts too, so use ids that nobody can guess.
- **Screen problems:** why a screen, or a part of it, did not show, with the versions of the app it happened in. Mark one as fixed, and it
  comes back if it happens again. The latest 200 are kept for up to 30 days. The app versions come from the fact `app_version`.
- **API access:** tokens for [scripts and build servers](#release-from-a-script).
- **Analytics, Crash reports, Remote config, In-app updates:** what your app reports, and what you can change in it. Your app needs `portal.services`, see below.
- **Settings:** a copy of the project for trying things out, the code to connect your app, what releases can be aimed at, whether drafts need an approval, and a Slack channel that hears
  about releases and about versions that were taken back.

Connect an app with the code from its Settings page:
```kotlin
val portal = PortalClient(client, "https://weft.example.com", app = "tea-shop", key = "...", scope,
    facts = { mapOf("country" to country, "app_version" to version) }, user = { installId })
val config = WeftConfig(KtorTransport(client), analytics = portal::track, onProblem = portal::report)
val router = Router(DocumentRepository(portal.screens, storage), "home", scope, config, live = portal.live)
```

For analytics, crash reports, settings and update prompts, add:
```kotlin
val services = portal.services(platform = "Android", build = 7)   // Android, iOS, Desktop or Web
val settings = services.configuration()                            // for WeftAppGate, and your own flags in settings["values"]
if (agreed) services.track("purchase", screen = "basket", revenueCents = 450)
```
Only track people who agreed to it. An event is counted under **Events** too, so send each one either with `services.track` or with
`portal.track`, not both. Analytics go back one day and hold the latest 20,000 events of each app. **Events** keeps the counts per day for longer. See
[App services](app-services.md) for what each setting does.

- **The key is no secret.** It is in every copy of your app. Someone who takes it out can load the released screens and send wrong events,
  problems or facts. So do not put private data into a screen, and treat the numbers as a guide. If you turn on rollouts, keep in mind that made-up
  problems could take a version back. To check who asks, serve screens from [your own server](#save-screens-and-rollouts) instead.
- **Tell your users:** the portal gets the `user` id, the `facts` and the events. It keeps counts per day, and hashes of the ids while a
  rollout runs. Use an id that says nothing about the person.
- **Leaving:** people can delete their account themselves. What they did stays in the history, under their address.
- **Forgotten passwords:** with a [mail server](#send-emails), people ask for a link themselves. The person with the first account can also make
  one, under their name and **Everyone**.
- **Several servers:** they can share a database. Limits on sign-in attempts count per server.

Press Cmd+K or Ctrl+K to search projects, screens, pages and this documentation.

### Release from a script

Keep screens in your repository, and let a build server send them. An owner makes a token under **API access**. It works for that project only,
and it can look, edit or release. This needs `jq`:
```bash
jq '{release: true, document: .}' home.json |
  curl --fail-with-body -X PUT "https://weft.example.com/apps/tea-shop/screens/api/screens/home" \
  -H "Authorization: Bearer $WEFT_TOKEN" -H "Weft-Dashboard: 1" \
  -H "Content-Type: application/json" --data-binary @-
```

- Without `release`, the screen becomes a draft.
- If a person is working on a draft of that screen, the request stops with 409. Add `replace: true` to replace the draft.
- A screen that is out already does not count as a new release. The answer then says `"changed": false`.
- Screens with errors are not released. Where drafts need an approval, a person has to give it, in the portal.
- The portal keeps only a digest of the token, so copy it when you make it. Tokens stay when the person who made them leaves the team. Delete
  the ones you do not need.

### Who can make an account

Only people with an invitation can, unless you set `PORTAL_OPEN_SIGN_UP=true`, or `openSignUp` in code. Then anyone can make an account and
projects of their own. Set up [emails](#send-emails) as well, so the portal can check that an address belongs to the person who typed it.

For **Continue with Google**:

1. In the [Google Cloud console](https://console.cloud.google.com/auth/clients), create an OAuth client of the type **Web application**.
   The first time, Google asks for the name of your app and an email address. Choose **External** as the audience.
2. Under **Authorized redirect URIs**, add `https://weft.example.com/auth/google/callback`, with your own address in front.
3. Give the portal `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET`. In code, that is `Portal(..., google = GoogleSignIn(id, secret))`.
4. Under **Audience**, press **Publish app**. Until then, only the test users you list there can sign in.

Without them the button is not there. Google gives the portal a name, an address and an id. Someone who already has an account with a password
signs in with it first, and connects Google under their name. The portal does not join the two by address alone, because someone else could have
made that account.

### Send emails

With a mail server, the portal asks people to confirm their address, and sends a link to anyone who forgot their password. Your email provider
lists the settings under SMTP:

| Setting | What it is |
|---|---|
| `SMTP_HOST` | The server, such as `smtp.example.com` |
| `SMTP_PORT` | 587 unless you set it, or 465 |
| `SMTP_USER`, `SMTP_PASSWORD` | How the portal signs in there. Some providers want a password made for apps |
| `MAIL_FROM` | The sender, such as `Weft <weft@example.com>`. Your provider has to allow this address |

In code, that is `Portal(..., mail = SmtpMail(host, port, user, password, from))`. `PortalMail` has one function, for a service of another kind.

- The link to confirm an address works for three days, and the one for a new password for one hour. Each works once.
- People can use the portal before they confirm. A line at the top reminds them until they do.
- One address gets at most three links in 15 minutes, and the whole portal sends at most 200.
- A new password signs out every other device. People with a confirmed address get an email about it.
- The connection has to be encrypted, unless the mail server runs on the same computer.
- `./gradlew :weft-portal:demo` sends nothing. Its emails are at `http://localhost:8792/stand-in/mail`.

### Design system

**Design system** in a project holds its colors, corners, spacing and text size, for light and dark. Start from a color or a ready set, or read
one from the Figma plugin or a design tokens file. The page says when two colors are hard to read together. **Use it in your screens** puts it
into the screens you choose, as drafts. `"dynamic": true` in a theme uses the colors of the wallpaper on Android 12 and later.

### AI and coding tools

Under **AI and tools**, an owner connects Claude, ChatGPT, Gemini or another service that speaks the same language as OpenAI, with their own
key. Editors can then use these. Each shows its result first, and changes nothing until someone presses **Use this** or **Create draft**:

| What | Where |
|---|---|
| Describe a new screen, or copy one from a screenshot | **Create with AI** under **Screens** |
| Plan and write up to eight screens that lead to each other | **Create with AI > Whole flow**, or **Create a flow with AI** under **Flows** |
| Change the open screen, in words or with a picture to follow | **Change with AI** beside a screen |
| Repair broken JSON and misspelled parts | **Content > Checks > Repair it** |
| Find and fix what is hard to use with a screen reader, large text or low vision | **Content > Checks > Accessibility** |
| Translate the texts that are missing | **Content > Languages > Edit > Suggest translations** |

- **Your data stays:** a change keeps the screen's sources, translations, icons and pictures, and the actions it had. If a field, a list or an
  action is missing from the new version, the preview says so.
- **Without a service:** repair, the accessibility check and its easy fixes work by rules, and send nothing.
- **Screenshots** need a model that can look at pictures. Photos in them become icons, because Weft does not copy them.
- **What is sent:** what you write, the picture, and the screen you change. New actions that call a server or open a link are removed.
- **Try it without a key:** `./gradlew :weft-portal:demo` has a stand-in that answers by simple rules. Under **AI and tools**, choose
  **Another service**, the address `http://localhost:8792/stand-in/ai` and the model `stand-in`.

In your own server, `DashboardWorkspace.writer` turns this on. An own `ScreenWriter` has to override the `write` with a picture to read screenshots.

The portal is also an MCP server, at `/mcp`. Claude Code, Codex, Gemini CLI, Cursor and VS Code can work on screens with a token from
**API access**. They can read screens and how they lead to each other, look up components and shared components, check and repair a screen, check
its accessibility, translate it, and save or discard drafts. The page shows the setup for each. A token can never approve a draft.

### Host the portal with Docker

You need a server with Docker, and a domain name that points to it. Build the program, choose a password and start everything:
```bash
./gradlew :portal-server:installDist
cd portal-server/deploy
cp example.env .env     # set DOMAIN and DATABASE_PASSWORD in it
docker compose up --build --detach
docker compose logs portal     # shows the code for the first account
```
This starts the portal, a PostgreSQL database, and Caddy, which gets the https certificate. With `DOMAIN=localhost` you can try it on your
computer; the browser then warns about the certificate, because Caddy made it itself.

- **Suggested translations:** set `TRANSLATE_URL` to a [LibreTranslate](https://libretranslate.com) server. Editors then get a button for texts
  that are missing. The texts of the screen are sent to that server.
- **Sign in with Google:** set `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET`. See [Who can make an account](#who-can-make-an-account).
- **Emails:** set `SMTP_HOST`, `MAIL_FROM` and the others in [Send emails](#send-emails), to confirm addresses and replace forgotten passwords.
- **Keys for AI services:** set `PORTAL_SECRET` to a long random text. Projects can then add their own service under **AI and tools**. Their
  keys are encrypted with it, so keep it: without it, they have to be entered again.
- **Describe screens with AI in every project:** set `AI_URL`, `AI_MODEL` and `AI_KEY`. What an editor writes there is sent to that service. The
  other AI features need a service under **AI and tools**.
- **Backups:** everything is in the database, pictures too. `docker compose exec db pg_dump -U weft weft > backup.sql` saves it to a file.
- **Updates:** get the new code, build it, and run `docker compose up --build --detach` again. New tables are added when it starts.

### Host the portal for free

[Render](https://render.com) can run the portal and [Neon](https://neon.com) can keep its data, both on a free plan and without a domain of your
own. This suits a demo or a small project. After 15 minutes without visitors Render stops the portal, and the next visitor waits about a minute.
Apps get no live updates in that time.

1. **Image:** in your copy of this repository on GitHub, open **Actions > Portal image** and press **Run workflow**. Then open the package
   `weft-portal` on your profile and make it public under **Package settings**.
2. **Database:** make a project on Neon. Press **Connect**, turn off **Connection pooling**, and copy the address that starts with
   `postgresql://`. It contains the password, so treat it like one.
3. **Portal:** on Render, choose **New > Web Service**, then **Existing Image**, and enter `ghcr.io/<your GitHub name>/weft-portal:latest` in small
   letters. Pick the region nearest to the database, which you cannot change later, and the **Free** plan. Render asks some
   accounts for a card, even for this plan.
4. **Settings:** add these under **Environment Variables** before you deploy:

   | Name | Value |
   |---|---|
   | `DATABASE_URL` | The address from Neon |
   | `DATABASE_CONNECTIONS` | `3` |
   | `PORTAL_SETUP_CODE` | A long code you make up. You type it once, for the first account |
   | `PORTAL_SECRET` | A long random text, which Render can generate. Keep it |

5. **First account:** open the address Render shows, such as `https://weft-portal.onrender.com`, and enter your code.
6. **Google:** follow [Who can make an account](#who-can-make-an-account) with that address, and add the two keys under **Environment**. Set
   `PORTAL_OPEN_SIGN_UP` to `true` if people should be able to sign up without an invitation.

Good to know:

- **Passwords are slow here:** checking one can take half a minute right after the portal wakes up, and a few seconds later on. Signing in with Google does not have to.
- **Do not keep it awake** with a service that visits it all day. The database would use up its free hours before the month ends.
- **Emails:** the free plan blocks ports 25, 465 and 587. Use a provider that also offers another one, and set `SMTP_PORT`.
- **Updates:** run the workflow again, then press **Manual Deploy** on Render.

The portal also runs on other hosts that take a Docker image. Set `PORTAL_URL` to its address there; on Render and Koyeb it knows it already.

## Start from a Figma design

The [tutorial](tutorial.md) goes from a design to a running app in about 20 minutes, with files you can use.

The plugin in `figma-plugin` turns selected frames into screens, and the dashboard saves them as drafts.

1. In the Figma desktop app, choose **Plugins > Development > Import plugin from manifest** and open `figma-plugin/manifest.json`.
2. Select one or more frames and run **Weft**. Press **Copy for Weft**, or save a file.
3. In the dashboard, press **Import** and paste, or choose the file. It lists what is left to connect.

| In Figma | In Weft |
|---|---|
| Auto layout | Rows, columns and wrapping rows that adapt to the phone |
| Frames without auto layout | Rows and columns worked out from the positions. A rectangle with parts on it becomes their card; other parts that overlap keep their places |
| Cards that wrap in equal columns | The same number side by side on every phone, sharing the width |
| Layers named `Button`, `Text field`, `Search`, `Checkbox`, `Switch` or `Slider` | The real component. Fields keep what people type in `form` |
| Icons and other vectors | Drawings, or a picture if they are very large or use a mask |
| Color variables | Theme colors, with their dark mode. `Text/Default/Secondary` becomes `textSecondary` |
| Prototype links on tap | `navigate`, `back` and `openUrl` |

Requests, live data, validation and error messages are not part of a design. Add them with
[Connect](#connect-a-screen-to-your-server). A text such as `{{user.name}}` in the
design becomes a real expression. Animations, overlays, scroll links and font families are left out.

Pictures need an address that apps can load. Give the dashboard a place to keep them:
```kotlin
weftDashboard(rollouts, store, saveImage = { name, bytes -> bucket.upload(name, bytes); "https://cdn.example.com/$name" }) { call -> /* ... */ }
```
With `listImages = { bucket.addresses() }` people can also choose from the pictures that are already there. The portal does both by itself.

### Layers, and copying parts

In the builder, **Layers** lists everything on the screen. Click a layer to select it, double-click to name it, and drag it to move it.
The arrow keys work too.

- **Hide** gives a part a condition that is never true, so it is hidden in the app as well. A condition it already had comes back when you
  show it again.
- **Lock** keeps a part from being moved or deleted in the builder, and lets clicks through to what is behind it. Its name and lock are kept
  in the node's `editor`, which apps skip.
- **Copy and paste** with the buttons or the usual keys, also into another screen or project of the same portal. The state, computed values,
  templates, icons and animations the part uses come along. If the screen already has state with the same name, the part uses that.

### Shared components

A header or a card that many screens use can be one component. Change it once, and it changes on all of them.

1. In a screen, select the part and press **Make shared**. Give it a name, and tick the texts that may differ between screens, such as the title.
2. On other screens it is at the top of the parts list. Each screen can fill in its own texts.
3. To change it, select it and press **Edit everywhere**. Nothing is saved until you press **Save everywhere**.

- **Nothing goes out by itself.** Every screen that uses the component gets a draft. **Shared components** in the portal releases all drafts that
  hold nothing else. Screens with other changes are listed, so you can look at them first. If your project needs approval, that still counts.
- **Detach** turns one use into ordinary parts of that screen.
- **Delete** takes a component out of the project. Screens keep their own copy, so your app does not change.
- Each screen carries a copy in its `templates`, under a name that starts with `shared:`. Older apps show it too, and released versions stay as they were.
- State that a component uses, such as a counter, is shared with the screen if both use the same name.

The dashboard without the portal has them too. Without a `WorkspaceStore`, call `workspace.persistShared(path)` to keep them after a restart.

### See a draft on your phone

Open a screen in the portal, press **On a phone**, and scan the code with the phone's camera. The draft opens in the browser, and each change
you make shows there about a second later. What you typed on the phone stays. An iPhone needs iOS 18.2 or later.

- **Who can see it:** anyone with the code, without signing in, but only the draft of this one screen. Each link ends after a day, when you
  press **End all links**, or when the person who made it leaves the project. Viewers cannot make links.
- **The phone has to reach the portal.** Online, that just works. A portal on your own computer only answers that computer. Give phones in
  your Wi-Fi the previews, and nothing else of the portal, with a second server:

```kotlin
val address = "http://${networkAddress()}:8081"
val portal = Portal(store, "http://localhost:8080", scope, previews = address)
embeddedServer(Netty, port = 8081, host = "0.0.0.0") { routing { weftPreviews(portal) } }.start(wait = false)
```

  The demo does this with `PHONES=yes ./gradlew :weft-portal:demo`. Without https, others in the same network could read along, so only do
  this in a network you trust.

The browser draws Weft's own components. To see a draft with yours, open the link in a build of your own app for your team:

```kotlin
val link = PreviewLink.parse(text) ?: return // from the code, or weft://preview?link=...
httpClient.previewDrafts(link, onProblem = { showProblem(it.message) }).collect { document -> show(document) }
```

**Open in your app** on the phone's page uses `weft://preview`. The sample apps handle it: see `PreviewActivity` for Android, `onOpenURL` in
`WeftApp.swift` for iOS, and `PreviewScreen` for what both show. Any page can open such a link, so ask before you load it, and leave this out
of the app you release.

### Choose icons, pictures and colors

Add an icon, a picture or an avatar in the builder, and a list opens to choose what it shows. The button in front of a field opens it again.

- **Icons:** type to search about 2,100 icons, each filled, outlined, rounded or sharp. Other words work too, such as "basket" or "trash".
  **All icons** opens a window with categories, recent icons and favorites. A screen keeps only the drawings that it uses, so the app does
  not grow.
- **Your own icons:** choose an SVG file, and it becomes a drawing in the color of the text. A PNG, JPEG or WebP file keeps its own colors.
  Gradients, masks and text inside an SVG are left out.
- **Pictures:** choose one from your project, upload more, or paste an address.
- **Colors:** choose one from the theme, which changes with dark mode, or mix your own.
- **Text:** the smiley button inserts emoji and values of the screen, such as `{{user.name}}`.
- **Lists:** menu items, chips, chart bars and the like have a row each. **Edit as JSON** shows them as text.

The icons are Google's Material Icons, under the Apache License 2.0.

## Your own components

Describe the props once, as a class that both the server and the app use. The compiler then finds typing mistakes on both sides.
```kotlin
@Serializable data class MapProps(val lat: Double, val lng: Double, val zoom: Int = 12)
val StoreMap = typedComponent<MapProps>("map", "A map with one pin.")

// Server
node(StoreMap, MapProps(36.3, 74.6)) { fallback { text("Karimabad, Hunza Valley") } }
node(StoreMap, MapProps(0.0, 0.0), StoreMap[MapProps::lat] to "{{shop.lat}}", StoreMap[MapProps::lng] to "{{shop.lng}}")

// App
val registry = RendererRegistry.Default.with(StoreMap) { p -> MyMap(p.lat, p.lng, p.zoom, modifier) }
```
A property with a default value is optional. If the app receives props it cannot use, it shows the `fallback` and reports the problem. Give
the linter `Catalog.Default + StoreMap.spec`, so it checks this component too. `Catalog.jsonSchema()` and `prompt()` then include it.

## Files and photos

```kotlin
node("filePicker", "url" to "/photos", "bind" to "photo", "label" to "Photo", "accept" to "image/*", "maxBytes" to 5_000_000, "offline" to true)
```
The file is sent as the form field `file`. The server's answer is written to `photo`, which is empty until then, so a `required` rule holds
the form back. `uploads.photo` has `status`, `progress` and `error`. A failed upload offers **Retry**.

With `offline`, a file chosen without a network waits in the queue. Until it is sent, `photo` is `{"queued": true, "id": "…"}`. The upload
carries that id as its `Idempotency-Key`, and the queue keeps its order, so a form that is queued after it can refer to the file by id.

- Set `maxBytes` to your server's limit. A server that stops reading a large upload looks like a lost connection to the app.
- An upload that has not moved for a minute counts as failed, however long the whole file takes.
- `accept` and `maxBytes` are checked in the app, which someone can get around. Check the file again on the server.
- A file is held in memory. `Policy.maxUploadBytes` limits what any screen can ask for, 20 MB by default.
- Browsers keep only about 5 MB, so a larger file cannot wait offline there.
- If you wrap a `Transport`, pass on `upload` as well as `send`.
- For a camera button or your own dialog, provide a `LocalFilePicker`.

## Lists that load page by page

```kotlin
lazyColumn {
    on("endReached") { loadPage("/posts", into = "feed", size = 20) }
    card { repeat("feed.items"); text("{{item.title}}") }
}
```

`feed` then holds `items`, `next`, `loading`, `error` and `end`. If your server answers with a cursor, name its field with `next`. If it does
not, pages are counted. `key` leaves out items that arrive twice, and `reset = true` starts again, for example after a pull to refresh.

## Keep things on the device

```kotlin
secure("login.password")                                  // encrypted by the phone
source("menu", "/menu", into = "menu", cacheMs = 600_000) // shown at once for ten minutes
```

- **Secure paths** need a place to go: `DeviceServices(secureStorage = androidSecureStorage(context))` on Android, which uses the Android
  Keystore, or `KeychainStorage()` on iOS. Without one they are kept only while the app is open.
- **Passwords:** a token that your server can take back is safer than a password, so keep that where you can.
- **`clearCache()`** forgets what sources kept, for example when someone signs out.

## Purchases

```kotlin
val config = WeftConfig(device = DeviceServices(purchases = PlayPurchases(context, activity = { current })))
button("Get Plus") { onClick { purchase("plus_monthly", into = "order") } }
```

| | |
|---|---|
| `PlayPurchases` in `weft-play-billing` | Google Play |
| `RevenueCatPurchases(apiKey)` in `weft-revenuecat` | App Store and Google Play. Only public keys: it refuses one that begins with `sk_`. |
| `PaymentLinks(links) { url -> open(url) }` | Payment pages, such as Stripe's. |

- `loadProducts` gets names and prices, and `restorePurchases` gets what someone already owns.
- **Check on your server** before you unlock something valuable. Pass `confirm` to `PlayPurchases` to send it the token.
- **Payment pages** always answer `pending`, because the app cannot see whether someone paid. Your server hears that from Stripe.
- In the portal, **Payments** holds the ids and public keys of a project, and `portal.payments()` reads them in the app.

## Reminders and background work

```kotlin
remind("tea", title = "Your tea is ready", inMs = 240_000, route = "orders")
scheduleWork("sync", work = "sync", inMs = 0, everyMs = 3_600_000, network = true)
```

Pass `AndroidScheduler(context)` or `AppleScheduler()` from `weft-schedule` as `DeviceServices(scheduler = ...)`. Work is code in your app:
`AndroidScheduler.register("sync") { context -> ... }`. Do that in `Application.onCreate`, so it is there when Android starts the app for it.

- **Android** uses WorkManager. `exact = true` uses AlarmManager, which needs a permission that Google allows only to some apps.
- **iOS** shows reminders, but cannot run `work`.
- **Desktop and web** run both only while the app is open, with `OpenAppScheduler`.

Your app has to ask for permission to show notifications.

## Different on each platform

`adaptive` changes a part for a window size (`medium`, `expanded`) or for a platform (`android`, `ios`, `desktop`, `web`). A platform wins
over a size. Expressions can read `env.platform`.

```json
{ "type": "grid", "props": { "columns": 1 }, "adaptive": { "expanded": { "props": { "columns": 3 } }, "ios": { "props": { "spacing": 4 } } } }
```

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
| `pick("Add a photo", file)` | Choose a file in a `filePicker`. |
| `goOffline()`, `goOnline()` | Lose the connection, then reconnect and send the queue. |
| `advance(1_000)` | Let time pass. Timers and retries wait for this. |
| `effects`, `events`, `problems` | What the screen asked the app to do, tracked and reported. |
| `publish(document)` | Send a new version of the open screen. |
| `ui` | The Compose test underneath. |

Every test also fails on a linter error, a reported problem or an unexpected request. Call `clearProblems()` after a step that is meant to
go wrong, or pass `strict = false`.

`tapEverything()` taps everything that can be tapped and fails if one of them reports a problem.

**Tests** in the dashboard, or `document.toTests()` in code, writes a test file for a screen: pictures in light, dark and on a tablet, a tap on
everything, and typing into each field. Fill in what your server answers, and it is yours to change.

On the desktop, `assertImage("shop")` compares the screen with `src/jvmTest/images/shop.png`. Run the test once with `WEFT_RECORD=1` to
create the picture. Text is drawn differently on each operating system, so record and compare on the same one.

The web tests need `binaries.executable()` on the `js` and `wasmJs` targets, and Android device tests need
`androidx.compose.ui:ui-test-manifest`.

## Good to know

- Revisions must keep rising, also across server restarts, or signed clients refuse the screen. `LiveDocuments` uses the clock.
- Queued actions run later, against newer data. Your server should check that a price or stock level still holds.
- Numbers are doubles. Send 64-bit ids as strings.
- Built-in storage is not encrypted. Mark private paths as `secure` to keep them in the phone's protected storage, or as `sensitive` to never
  store them. See [Keep things on the device](#keep-things-on-the-device).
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
- 60 actions with `then`, `catch` and `finally`, plus your own.
- Undo and redo, persisted state, plural-aware translations, deterministic experiments.

**UI**
- [127 components](components.md), including charts, Lottie animations, calendar, QR codes, drag to reorder, chat, tables and markdown.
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
- The [playground](https://khubaibkhan4.github.io/weft/) has a builder: drag components onto a screen, and copy it as Kotlin. `Document.toKotlin()`
  does the same in code.
- `HotReload` shows a changed screen in the running app. `Rollouts` releases it to a few users first.
- `Releases` fails a test when a screen would not work on an app version you have released.
- `Linter` finds broken expressions, unknown components, dead machine states, duplicate ids, low contrast, missing labels and
  missing translations. Run it in CI or in your CMS.
- `WeftInspector` shows the timeline, state and lint results, and can jump back to any earlier state.
- `HtmlRenderer` turns a document into static, script-free HTML for search and link previews.

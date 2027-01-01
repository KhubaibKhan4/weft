# Changelog

## 0.2.0

The first version on Maven Central. Built with Kotlin 2.5.0, Compose Multiplatform 1.13.0, Material 3 1.13.0, Ktor 3.6.3 and Coil 3.7.0.
Android apps need `compileSdk` 37.1, because of Compose 1.13. The libraries work with Java 11 and later, `weft-postgres`,
`weft-dashboard` and `weft-portal` with 17 and later.

**New**

- **Playground:** edit a screen as JSON in the browser, see it drawn as you type, and share it as a link. It has a gallery, device
  frames, theme controls and a live demo of a server update.
- **Builder:** press **Build** in the playground to drag components onto the screen, click a part to change or move it, and undo.
  **Copy as Kotlin** gives you the code. `Document.toKotlin()` does the same for any document.
- **Portal pages:** folders and tags for screens, custom analytics intervals, a live event list with a checker, custom team roles,
  tokens that expire, environment labels and pretend purchases. `reportWithFrames` adds function names to a crash report.
- **Hot reload:** save a screen, and the running app shows it and keeps what you typed. See
  [Edit screens while the app runs](docs/guide.md#edit-screens-while-the-app-runs).
- **Rollouts:** show a new screen to a share of your users, with rollback by hand or when too many report a problem. See
  [Release to some users first](docs/guide.md#release-to-some-users-first).
- **Saved screens and rollouts:** `SavedRollouts` and the new `weft-postgres` keep them in a database. They survive a restart, several
  servers agree and count problems together, and there is a history of who changed what. See
  [Save screens and rollouts](docs/guide.md#save-screens-and-rollouts).
- **Dashboard:** `weft-dashboard` adds a page to your Ktor server for editing screens in the builder, saving drafts, releasing them to some
  users or everyone, and taking them back. Your own login decides who may do what. See
  [Edit and release in the browser](docs/guide.md#edit-and-release-in-the-browser).
- **Analytics and crash reports:** the dashboard shows live sessions, funnels, builds side by side, and problems your team can assign and
  resolve. Apps send events with `WeftAppClient`. See [App services](docs/app-services.md).
- **Starter project:** a small Android and iOS app with a portal on your own computer. Copy the folder to begin. See
  [the starter](starter/README.md). `Portal.prepare` fills an empty portal with an app and its first screens.
- **App settings:** change values, announcements and required updates without an app release. `WeftAppGate` shows the update screen. See
  [App services](docs/app-services.md).
- **Compare and restore:** see two versions of a screen side by side, and release an earlier one again. See
  [Dashboard workspaces](docs/dashboard.md).
- **New components:** `feedbackScale`, `checklist`, `releaseNotes`, `updateCard`, `comparisonBars` and `messageList`. A `dropdown` can be searched.
- **Portal as a platform:** each app has its own analytics, crash reports, settings and update prompts, kept in the database and shared
  between servers. `PortalClient.services` connects them. Slack can hear about releases. See
  [Run a portal for several apps](docs/guide.md#run-a-portal-for-several-apps).
- **Portal website:** public pages with templates, all components and this documentation, open sign-up, sign-in with Google, first steps for a
  new account, an overview of each project, charts you can point at, and light and dark colors. See
  [Who can make an account](docs/guide.md#who-can-make-an-account).
- **Calmer project pages:** the portal and the dashboard share one look, with a menu with icons, a title and a purpose on every page, and your
  account in one place. **Releases** shows what is running, planned and live, and who released what lately. **Screens** reads like a table.
- **Pictures on the website:** every component has a picture drawn by Weft, and 33 of them play when you point at them. The component search
  understands other names, such as "carousel" for `pager`. The features page shows each feature in a picture or recording. The
  platforms page shows one sale arriving on Android, iPhone, desktop and web, and the templates move when you point at them.
- **First steps in the portal:** a phone follows along while a new person names a project, tries a screen, puts their own words in it, releases it
  and connects an app.
- **Projects at a glance:** the list of projects shows each one's first screen on a small phone, how often it was opened, and what waits for you.
  Pin, sort, search, or see them as a list, and begin a new project with a first screen.
- **AI and coding tools:** connect Claude, ChatGPT, Gemini or another service to a project. Describe a screen, copy one from a screenshot, plan a
  whole flow, change a screen without losing its data, repair broken JSON, translate, and find and fix accessibility problems. You see every result
  before it is used. The portal is an MCP server for Claude Code, Codex, Gemini CLI, Cursor and VS Code. See [AI and coding tools](docs/guide.md#ai-and-coding-tools).
- **Design systems:** colors, corners and spacing for all screens of a project, from Figma, a tokens file or one color, and the colors of the
  wallpaper on Android. See [Design system](docs/guide.md#design-system).
- **Purchases:** Google Play, RevenueCat and Stripe payment pages, with `purchase`, `loadProducts` and `restorePurchases`. See
  [Purchases](docs/guide.md#purchases).
- **Reminders and background work:** `remind` and `scheduleWork`. See
  [Reminders and background work](docs/guide.md#reminders-and-background-work).
- **Paging, caching and protected storage:** `loadPage`, `cacheMs` and `secure`. See
  [Keep things on the device](docs/guide.md#keep-things-on-the-device).
- **Tests that write themselves:** `toTests()` and **Tests** in the dashboard make a test file for a screen, and `tapEverything()` finds buttons
  that fail. See [Testing](docs/guide.md#testing).
- **More components:** `loader`, `splash`, `storyRow`, `post`, `likeButton`, `actionRail`, `chatRow`, `chatInput`, `photoGrid`,
  `profileHeader`, `voiceNote` and `reactions`, fuller `topBar` and `bottomBar`, and snackbars with a kind and a place. Six new templates.
- **Drawing links:** drag an arrow from one screen to another on **Flows**.
- **Platforms:** a project can have several, and a part can look different on each. See
  [Different on each platform](docs/guide.md#different-on-each-platform).
- **Your profile:** a photo, what you do, and the devices where you are signed in.
- **Emails from the portal:** give it a mail server, and people confirm their address and replace a forgotten password by themselves. See
  [Send emails](docs/guide.md#send-emails).
- **Finding your way in the portal:** your account has a menu with a page each for your profile, sign-in and devices. In the first steps, the Back
  button and the finished steps lead back, and keep what you typed.
- **Portal tools:** a page that says why screens failed and in which versions of the app, tokens to release screens from a script, a copy of a
  project for trying things out, search with Cmd+K, and signing out on all other devices. See
  [Release from a script](docs/guide.md#release-from-a-script).
- **Portal with Docker:** one command starts it with its database and https. Settings turn on suggested translations and generated screens. See
  [Host the portal with Docker](docs/guide.md#host-the-portal-with-docker).
- **The portal for free:** it runs on Render with a database on Neon, without a domain of your own. The image takes less memory,
  and `DATABASE_URL` can be the address that hosts show. See [Host the portal for free](docs/guide.md#host-the-portal-for-free).
- **Planned releases:** a screen goes live at a set time, and the version from before returns at another. In code or in the dashboard. See
  [Release at a set time](docs/guide.md#release-at-a-set-time).
- **A/B tests:** show two versions, count who reaches a goal, and see whether the difference is more than luck. See
  [Compare two versions](docs/guide.md#compare-two-versions).
- **Translations:** the dashboard collects a screen's texts, and you translate them side by side. See
  [Translate a screen](docs/guide.md#translate-a-screen).
- **Portal:** the new `weft-portal` is a website with accounts and several apps, each with its screens, team, flows between screens, A/B tests
  and events. `portal-server` runs it as a program of its own, and `PortalClient` in `weft-ktor` connects an app. See
  [Run a portal for several apps](docs/guide.md#run-a-portal-for-several-apps).
- **Audiences:** give a rollout, a test or a planned release only to some people, by country, app version or anything else your server knows.
  See [Choose who gets a version](docs/guide.md#choose-who-gets-a-version).
- **Reviews and checks:** the dashboard lists what a draft changes, checks contrast, labels and long translations, and takes comments and
  approvals. See [Review a draft](docs/guide.md#review-a-draft).
- **Manage your screens:** copy a screen, take it offline, see everything that happened, and move all screens to another dashboard. See
  [Manage your screens](docs/guide.md#manage-your-screens).
- **Suggested translations:** connect a translation service, and the dashboard fills in missing texts for someone to check. See
  [Translate a screen](docs/guide.md#translate-a-screen).
- **Testers:** the portal shows drafts on the phones you choose, before anyone else sees them. See
  [Run a portal for several apps](docs/guide.md#run-a-portal-for-several-apps).
- **Import from Figma:** a plugin turns frames into screens with real fields, buttons, theme colors and links between them, and the
  dashboard saves them as drafts. See [Start from a Figma design](docs/guide.md#start-from-a-figma-design).
- **Connect:** the dashboard connects buttons, lists, details screens and fields to your server without writing JSON. See
  [Connect a screen to your server](docs/guide.md#connect-a-screen-to-your-server).
- **Your own components and pictures in the builder:** the dashboard's builder offers the components in its linter's catalog, and shows real
  pictures through the new `loadImage`. See [Edit and release in the browser](docs/guide.md#edit-and-release-in-the-browser).
- **Pictures from your computer:** choose or drop one in the dashboard's builder, and `saveImage` keeps it. See
  [Edit and release in the browser](docs/guide.md#edit-and-release-in-the-browser).
- **Reduced motion:** screens keep still for people who turned off animation on their phone. See
  [Reduced motion](docs/guide.md#reduced-motion).
- **Tutorial:** [from a Figma design to a running app](docs/tutorial.md), with the finished tea shop in `sample-shop`.
- **Lottie animations:** the new `lottie` component and the optional `weft-lottie` play them on Android, iOS, desktop and the web. Import a
  `.json` or `.lottie` file in the builder, or load one from an address. See [Animations](docs/guide.md#animations).
- **Find the exact screen:** every problem from an open screen has its id and revision, also when a refresh or a live update fails. The new
  `WeftConfig.onScreen` gives them to your crash logs. See [Find the screen in a bug report](docs/guide.md#find-the-screen-in-a-bug-report).
- **`error.body`:** `catch` can read what the server answered, such as a message for each field.
- **`filePicker`:** choose a file or photo and upload it, with progress, retry and an offline queue. See
  [Files and photos](docs/guide.md#files-and-photos). A `Transport` of your own needs `upload` for this.
- **Typed components:** describe your own component's props as a class that the server and the app share. See
  [Your own components](docs/guide.md#your-own-components).
- **Release check:** record what each app version can show, and a test fails when a screen would break one of them. See
  [Old app versions](docs/guide.md#old-app-versions).
- **`weft-test`:** test a screen the way a user meets it. Tap, type, fake the server, go offline, move the clock, and compare pictures on
  the desktop.
- **Icons in the builder:** adding one opens a searchable list of about 2,100 icons in four styles, a window with categories and favorites,
  and a way to use your own SVG or picture. An entry of a document's `icons` can now also be the address of a picture. See
  [Choose icons, pictures and colors](docs/guide.md#choose-icons-pictures-and-colors).
- **Animations to choose from:** the builder has 36 of its own, with a search. They go into the screen as Lottie, so they play offline.
- **New screen** in the portal offers all templates, with pictures.
- **Layers in the builder:** everything on the screen as a list, to find, name, hide, lock and move parts. The parts you added last come first.
- **See a draft on your phone:** press **On a phone** and scan the code. Each change shows about a second later, without signing in or
  building an app. `previewDrafts` shows the same link in your own app. See [See a draft on your phone](docs/guide.md#see-a-draft-on-your-phone).
- **Shared components:** make a header or card once and use it on many screens, with its own texts on each. A change reaches all of them as
  drafts, which you release together. See [Shared components](docs/guide.md#shared-components).
- **Copy and paste in the builder,** also into other screens and projects. The state, icons and animations a part uses come along.
- **The first steps after signing up** work with all 15 templates: the newer ones follow your words on the phone too.
- **Pickers for everything else:** pictures, colors, values, emoji and numbers have their own controls in the builder, and lists have a row
  for each item. `listImages` tells the dashboard which pictures there are.
- **Themes:** a `radius` named `small`, `medium` or `large` also shapes cards and other built-in parts.
- The DSL can set `meta`, sources with a method, headers or a body, and `persist`, `undoable` and `sensitive` for a path inside a value.

**Changed since 0.1.0**

- `t(...)` falls back to the first language in `strings` when a screen has no `en`. Before, it showed the key.
- A border is at most 100 dp wide, and a shadow at most 100 dp high.
- `radius` on a `button` now shapes the button. Before, it only cut off the round ends.

**Fixed**

- A change that arrived while a screen was open was gone at the next start without a network, and the older version showed. Signed screens
  still show the version that was last loaded.
- A condition such as `it.id == {{x}}` always counted as true, so `remove` could empty a list. It is now an error, and the linter
  reports it.
- An app with only the standard components did not name them in `Weft-Capabilities`, so a server on a newer Weft counted its own new
  components as supported and could send a screen the app cannot show.
- With signed screens, a screen the app version cannot show no longer costs the user their saved copy.
- The linter no longer warns about the column names of a table.

## 0.1.0

Not published to Maven Central. First version: server-driven UI for Android, iOS, desktop and web, with signed screens, live updates, an offline queue, a payload linter
and A2UI 1.0 support. The API and the wire format may still change before 1.0.

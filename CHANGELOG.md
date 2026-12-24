# Changelog

## Unreleased

- **Changed:** Android apps now need `compileSdk` 37.1, because of Compose 1.13.
- **Changed:** built with Kotlin 2.5.0, Compose Multiplatform 1.13.0, Material 3 1.13.0, Ktor 3.6.3 and Coil 3.7.0.
- **Release check:** record what each app version can show, and a test fails when a screen would break one of them. See
  [Old app versions](docs/guide.md#old-app-versions).
- **Fixed:** an app with only the standard components did not name them in `Weft-Capabilities`, so a server on a newer Weft counted its own
  new components as supported and could send a screen the app cannot show.

## 0.2.0

The first version on Maven Central.

- **`weft-test`:** test a screen the way a user meets it. Tap, type, fake the server, go offline, move the clock, and compare pictures on
  the desktop.
- **Playground:** edit a screen as JSON in the browser, see it drawn as you type, and share it as a link. It has a gallery, device
  frames, theme controls and a live demo of a server update.
- **Themes:** a `radius` named `small`, `medium` or `large` also shapes cards and other built-in parts.
- **Fixed:** a condition such as `it.id == {{x}}` always counted as true, so `remove` could empty a list. It is now an error, and the
  linter reports it.
- **Fixed:** the linter no longer warns about the column names of a table.
- **Fixed:** with signed screens, a screen the app version cannot show no longer costs the user their saved copy.

## 0.1.0

Not published to Maven Central. First version: server-driven UI for Android, iOS, desktop and web, with signed screens, live updates, an offline queue, a payload linter
and A2UI 1.0 support. The API and the wire format may still change before 1.0.

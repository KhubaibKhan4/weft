# Changelog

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

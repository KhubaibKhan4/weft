# What exists, and what Weft adds

Survey date: 22 December 2026. Sources are the projects' own READMEs and docs, not a hands-on evaluation. "Not mentioned"
means the pages below do not describe it; the project may still have it.

| Project | Approach | Strengths |
|---|---|---|
| [DivKit](https://github.com/divkit/divkit) | JSON, native clients for Android, iOS, Web, Flutter | Mature; expressions, variables, triggers, timers |
| [Mosaic](https://github.com/RodrigoFerreira001/Mosaic) | Kotlin DSL to Compose Multiplatform | 89 components, 74 events, headless server tests, PWA plugin |
| [AnySDUI](https://github.com/fediim-dev/anysdui-kmp) | A2UI 1.0 for KMP, KSP over your own components | Agent SDK, validation, 3D, XR and media catalogs |
| [Nebula](https://github.com/AndroidPoet/nebula) | JSON and a binary protocol | Streaming model output, canvas, 71 operators |
| [Keliver](https://github.com/waliasanchit007/keliver) | Redwood fork: runs Kotlin compiled to JS | Real code on the server side, visual editor |
| [Remote Compose](https://developer.android.com/jetpack/androidx/releases/compose-remote) | AndroidX, binary documents | First-party; alpha |
| [A2UI](https://a2ui.org/specification/v1.0-a2ui/) | Protocol for agents | Open standard with streaming |
| [Beagle](https://github.com/ZupIT/beagle-ios), [Nimbus](https://github.com/ZupIT/nimbus-swiftui) | Native clients | Archived |

They compete mostly on component count. Weft now has 109, but its focus is what goes wrong once a server controls your UI: tampering,
flaky networks, bad payloads and mixed app versions.

| Capability | Weft | Mentioned in the pages above |
|---|---|---|
| Ed25519-signed documents with rollback protection, on every target | Yes | Keliver signs its code bundles with Ed25519. Not mentioned for the JSON and binary document formats |
| Optimistic updates that take back only their own writes | Yes | Not mentioned |
| Persistent offline mutation queue with idempotency keys | Yes | Mosaic lists offline caching as being reworked |
| State machines in the payload | Yes | Not mentioned |
| Computed minimal diffs between two documents | Yes | DivKit has patches |
| Payload linter with contrast, label and translation checks | Yes | Mosaic and AnySDUI validate structure |
| Time travel and undo as data | Yes | Not mentioned |
| On-device experiments with unbiased exposure logging | Yes | Not mentioned |
| Sensitive paths masked in logs, analytics and storage | Yes | AnySDUI redacts transport headers |
| Server-side HTML from the same document | Yes | Not mentioned |
| A2UI 1.0 basic catalog: 18 components, 15 functions, checks, messages both ways | Yes, except agent functions used as inline values | AnySDUI, which also has an agent SDK and more catalogs |
| Expressions, templates, streaming, binary format | Yes | Various, often deeper than Weft |

Where others are ahead: Mosaic lists more events, and counts of components are not a like-for-like comparison.
AnySDUI goes further with A2UI: an agent SDK and 3D, XR and media catalogs. Weft has no built-in video or audio player. DivKit and Remote Compose
have real production or first-party backing. Keliver can run arbitrary Kotlin logic. Weft is new and has no production users.

# Document format

```json
{
  "id": "home", "revision": 3,
  "state": { "n": 0 },
  "computed": { "double": "n * 2" },
  "root": {
    "type": "column",
    "props": { "spacing": 12 },
    "children": [
      { "type": "text", "props": { "text": "Double is {{double}}" } },
      { "type": "button", "props": { "text": "Add" },
        "on": { "click": [ { "do": "increment", "args": { "path": "n" } } ] } }
    ]
  }
}
```

Components are listed in [components.md](components.md).

## Document fields

`id`, `root` (required), `revision`, `expiresAt`, `requires`, `state`, `computed`, `watch`, `sources`, `timers`, `machines`,
`experiments`, `templates`, `strings`, `theme`, `icons`, `animations`, `persist`, `undoable`, `sensitive`, `secure`, `onLoad`, `meta`.
Unknown fields are ignored. `Document.kt` documents each one.

`theme` holds `light` and `dark` colors, `spacing` and `radius` sizes you can use by name, and `fontScale`. A `radius` named `small`,
`medium` or `large` also shapes the built-in parts, such as cards.

`icons` holds the drawings that a screen uses besides the built-in ones: a name and its path on a canvas of 24 by 24, which takes the
color of the text. The address of a picture, beginning with `https://`, works too and keeps its own colors.

## Node fields

| Field | Meaning |
|---|---|
| `type`, `id`, `props`, `modifier`, `children`, `slots` | Structure |
| `on` | Event name to actions |
| `if` | Condition |
| `repeat` | `{ "items": "cart", "as": "line", "key": "line.id" }` |
| `adaptive` | `{ "medium": { "props": {}, "modifier": {} } }`; `medium` also covers `expanded`. `android`, `ios`, `desktop` and `web` win over sizes |
| `fallback` | Shown when the client cannot render this node |
| `animate`, `a11y`, `track` | Motion, accessibility, visibility analytics |

Structural types: `use` (a template, with `with` params), `slot`, `fragment`, `switch` (shows the slot named by `value`, or `default`).

**Modifiers:** `padding`, `margin`, `width`, `height`, `size`, `minWidth`, `maxWidth`, `minHeight`, `maxHeight`, `fill`, `fillWidth`,
`fillHeight`, `weight`, `align`, `aspectRatio`, `background` (color or gradient), `radius`, `border`, `shadow`, `alpha`, `rotate`,
`scale`, `offset`, `blur`, `safeArea`.

## Expressions

`{{ }}` in any string. A string that is only an expression keeps its type. `if`, `repeat`, `where`, `test`, `computed` and `watch`
take a bare expression.

Names in scope: your state and computed values, `state`, `env` (`width`, `platform`, `dark`, `reducedMotion`, `locale`, `params`), `machine`, `errors`, `source`,
`uploads`, `exp`, `now`, `canUndo`, `canRedo`; `it` and `index` in lambdas; `value`, `result`, `error`, `event` in actions.
`error` has `message`, `status`, `offline` and `body`, the server's answer.

Operators: `|>  ? :  ??  ||  &&  == !=  < > <= >=  + -  * / %  !`. Missing values are null and never throw.

## Actions

`{ "do": type, "args": {}, "if": cond, "then": [], "catch": [], "finally": [] }`. A failure without `catch` stops the chain.

- State: `set` `toggle` `increment` `append` `insert` `remove` `move` `toggleItem` `merge` `reset` `undo` `redo`
- Flow: `sequence` `parallel` `when` `forEach` `delay` `debounce` `throttle` `retry` (`times`, `delayMs`, `do`) `fail`
- Network: `request` `optimistic` `load` `loadPage` (`url`, `into`, `items`, `next`, `size`, `key`, `reset`) `clearCache` (`source`) `flushQueue`
- Logic: `send` `validate` `setErrors` (`errors`: path to message) `clearErrors` `startTimer` `stopTimer`
- UI: `toast` (a snackbar: `text`, `actionLabel`, `onAction`, `kind`, `durationMs`, `position`) `dialog` `sheet` `confirm` (`do`, `else`) `dismiss` `scrollTo` `focus` `announce` `setTheme` (`light`, `dark`, `system`) `setLocale`
- Device: `purchase` (`product`) `restorePurchases` `loadProducts` (`products`), all with `into`; `schedule` (`id`, `at` or `inMs`, `title`, `text`, `route`, `everyMs`, `exact`, or `work` with `network` and `charging`) `cancelSchedule` (`id`)
- Host: `navigate` `back` `popTo` `reload` `prefetch` `openUrl` `copy` `share` `haptic` `emit` `track` `log`

## Functions

Write `upper(name)` or `name |> upper`. Lambdas use `it` and `index`.

- Numbers: `abs` `floor` `ceil` `sqrt` `round` `min` `max` `clamp` `number` `formatNumber` `currency` `percent` `compact` `distance`
- Text: `string` `upper` `lower` `capitalize` `trim` `startsWith` `endsWith` `replace` `split` `truncate` `padStart` `initial` `initials` `mask`
  `slug` `words` `lines` `urlEncode` `isEmail` `matches` `plural`
- Lists and objects: `size` `isEmpty` `contains` `first` `last` `take` `drop` `slice` `chunk` `reverse` `distinct` `flatten` `zip` `union` `without`
  `join` `keys` `values` `entries` `get` `merge` `range` `median`
- With a lambda: `map` `filter` `find` `indexOf` `any` `all` `count` `sum` `avg` `sortBy` `sortByDesc` `groupBy`
- Logic: `when` `coalesce`
- Dates: `formatDate` `parseDate` `addDays` `daysBetween` `relativeTime` `duration`

`matches` and the `pattern` rule use a regex engine that runs in linear time, so a hostile pattern cannot hang the app. It has no
lookaround or backreferences.

## Validation rules

`required` `email` `url` `number` `min` `max` `minLength` `maxLength` `pattern` `digits` `luhn` `equals` `oneOf`, or `{ "expr": "value == form.password", "message": "..." }`.

## Patches

`{ "document": "shop", "base": 3, "revision": 4, "ops": [] }`. Ops: `replace`, `remove`, `insert`, `move`, `props`, `node`, `document`, `state`.
`at` is `#id` or a position such as `0/2` or `0/@topBar`. A client on another base must reload the full document.
A signed patch must carry `document` and `base`.

When a screen is refreshed or patched, state the user changed stays, and state nobody touched takes the new value. The `state` op always
overwrites.

## Live updates

The client opens `GET <live>/<route>?revision=<n>` as server-sent events, where `n` is the revision it shows. The server first sends one
patch from `n` to the current version, if they differ, then one for each change. `404` or `410` means the screen has no live updates.

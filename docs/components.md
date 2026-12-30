# Components

Generated from `Catalog.Default`: 127 components. `*` marks a required prop.
Every component also accepts the events `click`, `longPress`, `doubleClick`, `hoverStart`, `hoverEnd`, `appear` and `disappear`.

| Component | What it does | Props | Events | Slots |
|---|---|---|---|---|
| `accordion` | Expandable section. | `title*` `subtitle` `bind` `open` | `change` |  |
| `actionRail` | Column of icons with a count under each, for the edge of a video: items of {icon, label, text, value, color}. | `items*` `size` `color` | `select` |  |
| `animatedNumber` | Number that counts to its new value. | `value*` `format` `decimals` `currency` `durationMs` `style` `color` |  |  |
| `audio` | Audio in the app's player, or a button that opens the link. | `url*` `title` |  |  |
| `autocomplete` | Text input with suggestions. With `remote`, the server supplies matching options. | `bind*` `label` `rules` `enabled` `options*` `placeholder` `helper` `remote` `debounceMs` | `change` `select` |  |
| `avatar` | Round image with initials as a fallback. | `name*` `url` `size` `color` |  |  |
| `avatarGroup` | Overlapping avatars of {name, url}, with a +N for the rest. | `items*` `max` `size` |  |  |
| `badge` | Small count or status. | `text` `color` `contentColor` |  |  |
| `banner` | Inline notice. | `text*` `title` `kind` `dismissible` | `dismiss` `click` |  |
| `beforeAfter` | Two images with a draggable divider. | `before*` `after*` `alt` `ratio` `start` |  |  |
| `bottomBar` | Navigation destinations: items of {label, icon, selectedIcon, value, badge}. A `badge` of true is a dot. | `items*` `bind*` `style` `labels` `color` `contentColor` `selectedColor` `indicatorColor` `elevation` `divider` | `change` |  |
| `box` | Overlapping layers. | `align` |  |  |
| `bulletList` | Bulleted, numbered or icon list. | `items*` `ordered` `icon` `color` |  |  |
| `button` | Button. | `text*` `icon` `style` `enabled` `loading` `color` `contentColor` | `click` |  |
| `calendar` | Month view. Marks are dates or {date, color}; `month` is yyyy-MM. | `bind*` `month` `marks` `min` `max` `weekStart` | `change` |  |
| `candlestick` | Price chart of {open, high, low, close}. | `items*` `height` `upColor` `downColor` |  |  |
| `canvas` | Vector drawing from ops {op: rect\|circle\|line\|path\|text, ...}. `width` and `height` are the viewBox; it scales to the available width. | `ops*` `width*` `height*` |  |  |
| `card` | Grouped surface, optionally tappable. | `style` `color` `spacing` | `click` `longPress` |  |
| `chart` | Line, area, bar, pie or donut chart. Series are {name, values, color}; pie uses `values` and `labels`. | `kind*` `series` `values` `labels` `height` `legend` `colors` |  |  |
| `chatBubble` | Chat message. | `text` `mine` `name` `caption` |  |  |
| `chatInput` | Message field with a send button, and a microphone while it is empty. | `bind*` `placeholder` `attach` `voice` `enabled` | `send` `attach` `voice` `change` |  |
| `chatRow` | A conversation in a list. | `name*` `avatar` `message` `time` `unread` `online` `muted` `pinned` `receipt` | `click` `longPress` |  |
| `checkbox` | Checkbox. | `bind*` `label` `rules` `enabled` | `change` |  |
| `checklist` | Tasks with a completion meter. Binds a list of checked values. | `bind*` `label` `rules` `enabled` `options*` | `change` `complete` |  |
| `chips` | Selectable chips. Binds a value, or a list when `multiple`. | `bind*` `label` `rules` `enabled` `options*` `multiple` | `change` |  |
| `choiceCards` | Large selectable options of {label, value, description, icon, trailing}. | `bind*` `label` `rules` `enabled` `options*` | `change` |  |
| `choiceList` | Radio, checkbox or chip choices that always bind a list. Can filter long lists. | `bind*` `label` `rules` `enabled` `options*` `multiple` `style` `filterable` | `change` |  |
| `codeBlock` | Monospaced block with horizontal scrolling. | `text*` `language` |  |  |
| `collapsingHeader` | Large title that shrinks as the content scrolls. | `title*` |  | `leading` `actions` |
| `colorPicker` | Color swatches, plus a hue slider when `custom`. Binds a hex string. | `bind*` `label` `rules` `enabled` `colors` `custom` | `change` |  |
| `column` | Vertical layout. | `spacing` `align` `arrange` `scroll` |  |  |
| `comparisonBars` | Horizontal bars relative to the largest value. | `items*` `suffix` |  |  |
| `confetti` | Burst of confetti when `trigger` changes to a truthy value. | `trigger*` `count` `height` `colors` | `finish` |  |
| `countdown` | Live countdown to an epoch-millisecond time. | `until*` `format` `style` `color` | `finish` |  |
| `datePicker` | Date input bound to a yyyy-MM-dd string. | `bind*` `label` `rules` `enabled` `placeholder` `min` `max` | `change` |  |
| `dateRange` | Date range bound to [start, end] as yyyy-MM-dd. | `bind*` `label` `rules` `enabled` `placeholder` `min` `max` | `change` |  |
| `dateTimePicker` | Date and time bound to yyyy-MM-ddTHH:mm. | `bind*` `label` `rules` `enabled` `placeholder` `min` `max` | `change` |  |
| `divider` | Separator line. | `color` `thickness` `vertical` |  |  |
| `drawer` | Side menu over the content. `openBind` opens it; items are as in `bottomBar`. | `items*` `bind*` `openBind*` | `change` | `header` |
| `dropdown` | Menu of options. | `bind*` `label` `rules` `enabled` `options*` `placeholder` `searchable` `emptyText` | `change` |  |
| `emptyState` | Placeholder for empty content. | `title*` `text` `icon` |  |  |
| `fab` | Floating action button. | `icon*` `alt*` `text` | `click` |  |
| `feedbackScale` | Numeric feedback from zero to a maximum of ten. | `bind*` `label` `rules` `enabled` `max` `low` `high` | `change` |  |
| `filePicker` | Chooses a file or photo and uploads it as a form field. `bind` receives the server's answer. `accept` lists types such as image/png or image/*, separated by commas. `uploads` in expressions has the progress per path. | `url*` `bind*` `label` `rules` `enabled` `text` `accept` `maxBytes` `field` `offline` | `change` `error` |  |
| `flipCard` | Two-sided card that turns when tapped. | `bind` | `change` | `front` `back` |
| `flowColumn` | Column that wraps. | `spacing` `runSpacing` |  |  |
| `flowRow` | Row that wraps. | `spacing` `runSpacing` |  |  |
| `form` | Groups inputs so `validate` can target them by the form's id. | `spacing` |  |  |
| `funnel` | Funnel of shrinking bars. | `values*` `labels` |  |  |
| `gauge` | Arc gauge with a centered label. | `value*` `max` `label` `color` `size` |  |  |
| `grid` | Virtualized grid with fixed columns or a minimum cell width. | `columns` `minCell` `spacing` `padding` | `endReached` |  |
| `heatmap` | Grid of colored cells from rows of numbers. | `values*` `rows` `columns` `color` `cell` |  |  |
| `holdButton` | Hold to confirm something destructive. | `text*` `holdMs` `enabled` `color` | `confirm` |  |
| `icon` | Icon by name, from the document's `icons` or the built-in set. | `name*` `alt` `size` `color` |  |  |
| `iconButton` | Icon-only button. `alt` is its accessible name. | `icon*` `alt*` `style` `enabled` `color` | `click` |  |
| `image` | Remote or bundled image. | `url*` `alt` `fit` `ratio` |  |  |
| `keyValues` | Label and value rows of {label, value, bold}. | `items*` |  |  |
| `lazyColumn` | Virtualized vertical list. Fires endReached near the end. | `spacing` `padding` `reverse` | `endReached` |  |
| `lazyRow` | Virtualized horizontal list. | `spacing` `padding` | `endReached` |  |
| `likeButton` | Heart that pops when tapped. `count` is without this person's own like. | `bind*` `count` `alt` `vertical` `size` `color` | `change` |  |
| `listDetail` | Two panes on wide screens, one at a time on narrow ones. `bind` is true while the detail shows. | `bind*` `breakpoint` `listWidth` | `change` | `list` `detail` `empty` |
| `listItem` | Standard list row. | `title*` `subtitle` `overline` | `click` `longPress` | `leading` `trailing` |
| `loader` | Animated sign that something is loading, with an optional `text`. `speed` 2 is twice as fast. | `style` `text` `color` `size` `speed` |  |  |
| `lottie` | Lottie animation, by its name in the document's `animations` or from a URL. Needs `weft-lottie` in the app. `progress`, from 0 to 1, shows one moment instead of playing. | `name` `url` `alt` `loop` `playing` `speed` `progress` `fit` `ratio` | `finish` |  |
| `markdown` | Markdown: headings, lists, quotes, code, emphasis and links. | `text*` | `link` |  |
| `marquee` | One line that scrolls sideways when it does not fit. | `text*` `speed` `style` `color` |  |  |
| `maskedField` | Text in a pattern: `#` digit, `A` letter, `*` either. Binds the raw characters. | `bind*` `label` `rules` `enabled` `mask*` `placeholder` `helper` `debounceMs` | `change` `complete` |  |
| `masonry` | Grid whose cells keep their own height. | `columns` `minCell` `spacing` `padding` |  |  |
| `matrix` | Survey grid. Binds a map from row to the chosen option. | `bind*` `label` `rules` `enabled` `rows*` `options*` | `change` |  |
| `menu` | Button with a popup menu: items of {label, value, icon, danger, enabled} or {divider: true}. | `items*` `text` `icon` `alt` | `select` |  |
| `messageList` | Inbox that binds the IDs of read messages. | `bind*` `items*` `unreadOnly` `emptyText` `badge` | `change` `open` |  |
| `navigationRail` | Side navigation for wide screens: items of {label, icon, value, badge}. | `items*` `bind*` | `change` | `header` |
| `otp` | One-time code input. | `bind*` `label` `rules` `enabled` `length` | `complete` |  |
| `pager` | Swipeable pages with dots. `vertical` pages fill the screen one at a time, as short videos do. | `bind` `vertical` `indicator` `autoMs` `spacing` `peek` | `change` |  |
| `passwordStrength` | Strength meter for the password at `bind`. | `bind*` |  |  |
| `photoGrid` | Square pictures side by side: items of {url, alt, value, icon, text}. | `items*` `columns` `spacing` `radius` `ratio` | `open` |  |
| `poll` | Poll that shows results after a vote. Options are {label, value, votes}. | `bind*` `label` `rules` `enabled` `options*` `changeable` | `change` |  |
| `post` | A post with its author, words, picture and buttons. `bind` is whether this person likes it; `likes` counts the others. | `name*` `avatar` `time` `text` `image` `alt` `ratio` `bind` `likes` `comments` `shares` | `change` `comment` `share` `open` `more` `author` |  |
| `profileHeader` | Picture, name, numbers and words about a person. `stats` are {label, value}. | `name*` `handle` `avatar` `cover` `about` `verified` `centered` `stats` | `stat` |  |
| `progress` | Progress. Indeterminate without a value. | `value` `style` `color` `size` |  |  |
| `pullToRefresh` | Pull down to refresh. | `refreshing` | `refresh` |  |
| `qrCode` | QR code drawn on the device. | `text*` `alt` `size` `color` |  |  |
| `quantity` | Minus and plus stepper. | `bind*` `label` `rules` `enabled` `min` `max` `step` | `change` |  |
| `quote` | Pull quote. | `text*` `author` |  |  |
| `radar` | Radar chart of series {name, values, color}. | `labels*` `series*` `max` `size` |  |  |
| `radioGroup` | One of several options: strings or {label, value, description}. | `bind*` `label` `rules` `enabled` `options*` | `change` |  |
| `rangeSlider` | Slider bound to [low, high]. | `bind*` `label` `rules` `enabled` `min` `max` `steps` | `change` |  |
| `rating` | Star rating. Interactive when bound. | `value` `bind` `max` `size` `color` | `change` |  |
| `reactions` | Small counters of {emoji, count, value}. Binds the chosen one. | `bind` `items*` `add` | `change` `add` |  |
| `releaseNotes` | Expandable release highlights. | `title*` `version` `items*` `preview` `more` `less` |  |  |
| `reorderable` | Long-press to drag rows into a new order. Bind the list the children repeat over. | `bind*` `spacing` | `change` |  |
| `richText` | Styled spans of {text, bold, italic, color, size, underline, strike, code, event}. A span with an event is tappable. | `spans*` `style` `align` | `span` |  |
| `row` | Horizontal layout. | `spacing` `align` `arrange` `scroll` |  |  |
| `scaffold` | Screen frame. | `color` |  | `topBar` `bottomBar` `fab` |
| `scatter` | Scatter or bubble chart of {x, y, size, color}. | `points*` `height` `xLabel` `yLabel` |  |  |
| `search` | Search field with a clear button. | `bind*` `placeholder` `debounceMs` | `change` `submit` |  |
| `section` | Titled group. Inside `sections` its title sticks while scrolling. | `title*` `spacing` |  | `header` |
| `sections` | Virtualized list of `section` children with sticky titles. | `spacing` `padding` |  |  |
| `segmented` | Segmented control. | `bind*` `label` `rules` `enabled` `options*` | `change` |  |
| `signature` | Freehand signature bound to SVG path data. | `bind*` `label` `rules` `enabled` `height` `color` | `change` |  |
| `skeleton` | Shimmering placeholder. | `width` `height` `lines` `radius` |  |  |
| `slideToConfirm` | Slide to confirm something important. | `text*` `enabled` `color` | `confirm` |  |
| `slider` | Slider. | `bind*` `label` `rules` `enabled` `min` `max` `steps` `showValue` | `change` |  |
| `spacer` | Empty space. | `size` |  |  |
| `sparkline` | Tiny trend line. | `values*` `color` `height` |  |  |
| `splash` | Full-screen opening with a logo, for the first screen. `finish` fires after `durationMs`; 0 waits for a tap or your own action. | `title` `subtitle` `icon` `image` `imageSize` `color` `endColor` `contentColor` `animation` `loader` `durationMs` | `finish` `click` |  |
| `stat` | Headline figure with a trend. | `label*` `value*` `delta` `caption` |  |  |
| `status` | Colored dot with a label. | `text*` `kind` `color` |  |  |
| `stepper` | Progress through named steps. | `steps*` `current*` | `change` |  |
| `storyRow` | Round pictures in a row, with a ring around new ones: items of {name, url, value, seen, live}. | `items*` `size` `color` | `open` |  |
| `swipe` | Swipe a row to reveal and trigger actions. | `startLabel` `endLabel` `startColor` `endColor` `startIcon` `endIcon` | `swipeStart` `swipeEnd` |  |
| `table` | Data table. Columns are {key, label, align, width, sortable}. | `columns*` `rows*` `striped` `sortBind` | `rowClick` |  |
| `tabs` | Tab bar that shows the selected child. | `bind*` `labels*` `scrollable` | `change` |  |
| `tagsInput` | Free-form tags bound to a list. | `bind*` `label` `rules` `enabled` `placeholder` `helper` `max` | `change` |  |
| `text` | Text. | `text*` `style` `color` `size` `weight` `align` `maxLines` `italic` `underline` `strike` `selectable` |  |  |
| `textField` | Text input. | `bind*` `label` `rules` `enabled` `placeholder` `helper` `kind` `maxLength` `icon` `style` `debounceMs` | `change` `submit` `focus` `blur` |  |
| `timePicker` | Time input bound to an HH:mm string. | `bind*` `label` `rules` `enabled` `placeholder` | `change` |  |
| `timeline` | Vertical events of {title, text, time, done, color}. | `items*` |  |  |
| `toggle` | On/off switch. | `bind*` `label` `rules` `enabled` | `change` |  |
| `tooltip` | Hint on hover or long press. | `text*` |  |  |
| `topBar` | Screen title bar. | `title*` `subtitle` `size` `centered` `color` `contentColor` `elevation` `divider` |  | `leading` `actions` |
| `tree` | Expandable tree of {label, value, icon, children}. | `items*` `bind` `expanded` | `select` |  |
| `typewriter` | Text that types itself. Growing text continues where it was. | `text*` `charMs` `style` `color` | `finish` |  |
| `updateCard` | An update callout with an optional later action. | `title*` `message*` `action` `dismiss` `required` | `update` `later` |  |
| `video` | Video in the app's player, or a poster that opens the link. | `url*` `poster` `title` `ratio` |  |  |
| `voiceNote` | Sound message as a wave. `progress`, from 0 to 1, is how far it has played. | `bind` `levels` `progress` `time` `mine` | `change` |  |
| `zoomable` | Pinch or double-tap to zoom. | `max` |  |  |

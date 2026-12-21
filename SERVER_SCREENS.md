# Server screens

Camafy lets a server define a screen while it runs, send it to a player's client, hear what the player does with it,
change it while it is open, and close it. The client has never seen the screen before: everything it draws comes in
the definition the server sends. A server-only mod, a KubeJS script, a JSON file or a command can open one; no
client-side code of the host's own is needed.

It does what the data-driven dialogs of Minecraft 1.21.6 do, and more: layouts, lists that scroll, tabs, items, player
heads, pictures, progress bars, text inputs, toggles, choices and sliders, live updates, a Back button between
screens, rich text, and a chest-menu fallback for clients without Camafy.

CamaCraft Economy's shops, Game Start's menus and game-file screens, CamaCraft Social's server menu and Camafy's own
`/itemban menu` are all drawn this way.

- Package: `net.camacraft.camafy.screen` (server and shared), `net.camacraft.camafy.client.screen` (drawing).
- Since: Camafy 0.1.95. The [version table](#what-came-in-which-version) lists what later versions added.
- Network channel: `camafy:screen`, protocol 2, optional on both sides.

## Contents

1. [How it works](#how-it-works)
2. [Setting up](#setting-up)
3. [Quick start](#quick-start)
4. [The JSON format](#the-json-format)
   - [The screen](#the-screen)
   - [Fields every element takes](#fields-every-element-takes)
   - [Texts, rich text and colours](#texts-rich-text-and-colours)
   - [Content elements](#content-elements)
   - [Input elements](#input-elements)
   - [Layout elements](#layout-elements)
   - [Actions](#actions)
   - [Carried screens](#carried-screens)
   - [Minecraft 1.21.6 dialogs](#minecraft-1216-dialogs)
   - [Limits](#limits)
5. [The Java API](#the-java-api)
   - [ServerScreens](#serverscreens)
   - [Building screens in Java: Screens](#building-screens-in-java-screens)
   - [Hearing the player: handlers and events](#hearing-the-player-handlers-and-events)
   - [Sessions](#sessions)
6. [Live updates](#live-updates)
7. [The way back](#the-way-back)
8. [What the server trusts](#what-the-server-trusts)
9. [Clients without Camafy: the chest menu](#clients-without-camafy-the-chest-menu)
10. [Commands, files and permissions](#commands-files-and-permissions)
11. [KubeJS](#kubejs)
12. [On the client](#on-the-client)
13. [The network messages](#the-network-messages)
14. [Buttons on the vanilla trade screen](#buttons-on-the-vanilla-trade-screen)
15. [Testing](#testing)
16. [Source map](#source-map)
17. [What came in which version](#what-came-in-which-version)

---

## How it works

```
 server (host)                                   client (Camafy)
 ─────────────                                   ───────────────
 ScreenDef  ── ServerScreens.open ──► Open(session, version, JSON) ──► ServerScreenView draws it
                                                                          │ the player types, clicks, slides
 handler ◄── checked against the session ◄── Event / Navigate / Back / Closed
    │
    └─ ServerScreens.update ─────────► Update(session, version, changes) ──► the view changes in place
       ServerScreens.close  ─────────► Close(session)                     ──► the view closes
```

- A **definition** (`ScreenDef`) is the screen as JSON: its title, size, body and footer elements, and any screens
  it carries along. It is checked and normalised when it is read: every element gets an id, every number is held to
  its range, and anything that breaks the format is refused with a list of problems.
- Opening a screen for a player starts a **session** (`ScreenSession`). The server keeps the session: which
  definition, which of its screens is on display, a **version** that goes up with every update, and the values of
  the inputs as far as the server has accepted them. A player has at most one session at a time.
- The client draws the screen and reports what the player does: a **submit** (a button, an item or a slot that has a
  `submit` action), a **change** (an input with a `submit` in its `on_change`), a move to a carried screen, Back, and
  the close.
- Every report is checked against the session the server keeps, never against what the client claims, before the
  host's **handler** hears it ([What the server trusts](#what-the-server-trusts)).
- The host can **update** elements of the open screen, **replace** it by opening another, or **close** it.

All `ServerScreens` methods, handlers and events run on the server thread.

## Setting up

### In a mod

Camafy is a normal dependency. From `mavenLocal()` (after `./gradlew build publishToMavenLocal` in Camafy):

```groovy
dependencies {
    implementation fg.deobf("net.camacraft.camafy:camafy:${camafy_version}")
}
```

In `mods.toml`, depend on `camafy` with a floor of the version that added what you use: `[0.1.95,0.2)` for
the basics, higher for later features ([version table](#what-came-in-which-version)).

Only the server needs your mod. The client needs Camafy to draw a real screen; a client without it gets a chest menu
where the screen fits in one ([Clients without Camafy](#clients-without-camafy-the-chest-menu)). Keep the server and
client on the same Camafy version.

### Switches

| Where | Setting | Default | What it does |
|---|---|---|---|
| `camafy-common.toml`, `[screens]` | `serverScreens` | `true` | Off: no screen is sent to any client; every player is treated as a client without Camafy (chest menu or nothing). |
| JVM | `-Dcamafy.serverScreens=false` | | The same, without the file. |
| `camafy-client.toml`, `[screens]` | `linkImages` | `true` | Off: pictures from https links are never fetched; a plain frame stands in. |
| `camafy-client.toml`, `[screens]` | `linkImageCacheHours` | `24` (1 to 720) | How long a fetched picture is kept on disk before it is fetched again. |
| JVM, tests only | `-Dcamafy.screenImagesAllowLocalHttp=true` | | Also allows `http://127.0.0.1:<port>/` and `http://localhost:<port>/` picture links. |

Server screens are library code, not a Camafy patch: nothing changes until a host opens a screen, and
`[patches] disablePatches` does not affect them.

## Quick start

### From a JSON file

Put a file in `config/camafy/screens/`. The file's name is the screen's id. The folder is read when the server
starts and again by `/screen reload`.

`config/camafy/screens/welcome.json`:

```json
{
  "title": "Welcome",
  "subtitle": "Pick a starting kit",
  "width": 300,
  "body": [
    "Choose one. You can change it later at spawn.",
    {"type": "choice", "id": "kit", "label": "Kit", "style": "row",
     "options": [{"id": "miner", "label": "Miner"}, {"id": "farmer", "label": "Farmer"}]},
    {"type": "input", "id": "nick", "label": "Nickname", "hint": "optional", "max_length": 16}
  ],
  "footer": [
    {"type": "button", "id": "ok", "label": "Start", "style": "primary",
     "actions": [{"type": "command", "command": "/kit $(kit)"}, "close"]}
  ]
}
```

Then `/screen open @p welcome`, or from code `ServerScreens.openFile(player, "welcome")`. The button runs
`/kit miner` (or `/kit farmer`) as the player's own command, so the server's normal permission check decides it.

### From Java

```java
ScreenDef def = Screens.screen("mymod.bank").title("Bank").width(260)
        .body(
            Screens.text("Balance: 0").id("balance"),
            Screens.number("amount", 1, 10_000, 100).label(Component.literal("Amount")),
            Screens.bar("goal", 0, 100).set("label", "Savings goal"))
        .footer(
            Screens.button("deposit", Component.literal("Deposit")).style("primary").submit("amount"),
            Screens.button("close", Component.literal("Close")).close())
        .build();

ServerScreens.open(player, def, e -> {
    switch (e.kind()) {
        case SUBMIT -> {
            if (e.element().equals("deposit")) {
                long amount = (long) e.values().number("amount", 0);
                long balance = deposit(e.player(), amount);              // your own logic
                ServerScreens.update(e.player(), "balance", "text", "Balance: " + balance);
                ServerScreens.update(e.player(), "goal", "value", Math.min(100, balance / 100.0));
            }
        }
        case CLOSE -> forget(e.player());
        default -> {}
    }
});
```

### From a command

```
/screen show @p {"title":"Hello","body":[{"type":"text","id":"msg","text":"Hi there!"}],"footer":[{"type":"button","label":"OK","actions":["close"]}]}
/screen update @p msg {"text":"Changed while open"}
/screen close @p
```

---

## The JSON format

A screen is a JSON object. Every field is optional except where marked. Unknown fields are kept but ignored.
Numbers outside their range are held to it; anything that breaks the format (an unknown element type, an item that
does not exist, a bad id, an `open` of a screen that is not carried) is refused, and the whole list of problems comes
back (`ScreenDef.Invalid.problems()`, the server log for files, the chat for `/screen show`).

### The screen

| Field | Type | Default | Description |
|---|---|---|---|
| `id` | id | `"screen"` | The screen's name. A file's name replaces it. Ids are 1 to 64 letters, digits or `_ . : / -`. |
| `title` | text | the id | Shown in the header band. |
| `subtitle` | text | | A second line under the title. |
| `width` | int, 0 to 1024 | 320 | Panel width in GUI pixels. Always held inside the window. |
| `height` | int, 0 to 1024 | 0 | Panel height in GUI pixels. 0: as tall as the content, up to the window. The body scrolls when it does not fit. |
| `accent` | colour | `#7FA2FF` | The header stripe, primary buttons, bars, focus edges. |
| `escape` | bool | `true` | Escape closes the screen, and the header shows a close button. `false`: the player can only leave through a footer button or a server close, so give them one. |
| `back` | bool | `true` | Show a Back button when this screen was opened from another one. `false`: no Back, and the screen it was opened from is not remembered. (0.1.132) |
| `walk` | bool | `false` | With InvMove installed on the client, the player may walk while the screen is open. A focused text input always holds them still. (0.1.137) |
| `markdown` | bool | `false` | Every text given as a plain string in this screen is read as rich text. Carried screens take the root's value unless they set their own. (0.1.139) |
| `body` | list of elements | | Laid out as a column. Scrolls when taller than the panel allows. |
| `footer` | list of elements | | Laid out as one centred row at the bottom, after the Back button when there is one. |
| `screens` | object: id to screen | | Screens carried along, shown by an `open` action without asking the server ([Carried screens](#carried-screens)). |

The header shows a close button (×) only when `escape` is true **and** the footer has no Close of its own (a usable
button whose actions only close the screen; a `sound` beside the close is allowed). This keeps one close control on
every screen.

### Fields every element takes

An element is a JSON object with a `type`. A bare string is a `text` element, and an object with a `text` but no
`type` is a `text` element too.

| Field | Type | Default | Description |
|---|---|---|---|
| `type` | string | | One of the types below. Required, except for texts. |
| `id` | id | `#1`, `#2`, ... | Names the element for updates and reports. Unique within its screen. Elements without one get `#n` in reading order: give an id to anything you will update or read. |
| `visible` | bool | `true` | Hidden elements take no space. Hiding a layout hides everything in it. |
| `enabled` | bool | `true` | A disabled control is greyed and cannot be used. Nothing inside a disabled layout can be used. |
| `tooltip` | text | | Shown on hover. |
| `width` | int, 0 to 1024 | 0 | A fixed width in GUI pixels. 0: the layout decides. A control is never made narrower than its label needs. |
| `slot` | int, -1 to 53 | | Where it goes in the chest menu for clients without Camafy. |
| `markdown` | bool | inherited | Turns rich text on or off for this element and the ones inside it. |
| `actions` | list of actions | | What a click does (buttons and items). See [Actions](#actions). |

### Texts, rich text and colours

**Text fields** (marked *text* below: `title`, `subtitle`, `text`, `label`, each of `lines`, `tooltip`, `hint`, an
option's `label`) take a plain string or a Minecraft text component in JSON, as `/tellraw` does:

```json
"Plain text"
{"text": "Gold and bold", "color": "gold", "bold": true}
{"translate": "block.minecraft.diamond_block"}
["", {"text": "Click ", "color": "gray"}, {"text": "here", "underlined": true,
      "clickEvent": {"action": "open_url", "value": "https://example.com"}}]
```

Click and hover events in a `text` element work as they do in chat.

**Rich text** (0.1.139). With `"markdown": true` on the screen or an element, a text given as a plain string (or as
`{"text": "..."}` and nothing else) is read as markup. It is turned into a text component once, on the server, when
the screen is read, so the client draws a finished component.

| Markup | Result |
|---|---|
| `&6`, `&l`, `&r`, `§6` | Minecraft colour and format codes, as in chat. They carry over line breaks. |
| `&#FF8800` | A hex colour as a code. |
| `<#FF8800>text</#FF8800>`, `<gold>text</gold>`, `<color:#FF8800>text</color>`, `</>` | Colour tags, closed where they end. Every game colour name works. |
| `**bold**`, `*italic*`, `_italic_`, `__underline__`, `~~strike~~` | Emphasis. `*` and `_` do not work inside a word. A sign with no partner later on its line is shown as it is. |
| `` `code` `` | Shown as it is, in grey. |
| `[label](https://...)` | A link. It opens after the game's confirmation, and the address shows on hover. |
| `# `, `## `, `### ` at a line's start | Headings: bold and underlined, bold, bold italic. |
| `- `, `* `, `+ ` | Bullets. Two spaces deeper per level. |
| `1. ` | Numbered lines. |
| `> ` | A quote, grey and italic. |
| `---` | A rule. |
| `\*` | A backslash shows the next sign as it is. |

Markdown ends at each line's end; colour codes run on. Texts longer than 32,768 characters are cut.

**Colours** (`accent`, a bar's `color`, a text's `color`) are `"#RRGGBB"`, `"#AARRGGBB"`, a game colour name
(`"gold"`, `"dark_aqua"`) or a number (ARGB; a number without alpha is made opaque).

**Items** (an `item` element's `item`, a button's `icon`) are an item id (`"minecraft:diamond"`) or an object:

```json
{"id": "minecraft:diamond_sword", "count": 1, "nbt": "{Enchantments:[{id:\"minecraft:sharpness\",lvl:5s}]}"}
```

`count` is 1 to 99; `nbt` is SNBT, at most 32,768 characters. An item that does not exist is refused.

### Content elements

#### `text`

| Field | Type | Default | Description |
|---|---|---|---|
| `text` | text | | Required. Wraps to the width it has. |
| `align` | `left`, `center`, `right` | `left` | |
| `color` | colour | | The text's own colour. (0.1.139) |
| `scale` | number, 0.5 to 3 | 1 | Size. |

#### `button`

| Field | Type | Default | Description |
|---|---|---|---|
| `label` | text | `""` | |
| `icon` | item or picture | | An item drawn beside the label, or since 0.1.139 a picture: `{"url": "https://..."}` or `{"texture": "<resource location>", "texture_width": n, "texture_height": n}`, with `fit` (`contain`, `cover`, `stretch`). |
| `lines` | list of text, at most 8 | | Smaller lines under the label: a card-style button. |
| `style` | `normal`, `primary`, `danger` | `normal` | `primary` is edged in the accent colour, `danger` in red. A disabled button looks disabled whatever its style. |
| `actions` | list of actions | | What a click does. A button without actions does nothing. |

A right click and a shift click on a button are reported too (`ScreenEvent.right()`, `shift()`).

#### `item`

| Field | Type | Default | Description |
|---|---|---|---|
| `item` | item | | Required. Hovering shows the item's own tooltip. |
| `size` | int, 16 to 64 | 16 | Drawn size in GUI pixels. |
| `label` | text | | With a label, lines or `card`, the item is a card: the item with the text beside it, as wide as it can be. |
| `lines` | list of text, at most 8 | | |
| `card` | bool | `false` | A card even without a label. |
| `actions` | list of actions | | Makes the item clickable (shops). |
| `line_rows` | list of int, 0 to 4 each, at most 8 | | The rows each of `lines` takes (0.1.152): a longer line is cut with …, a shorter one padded, so every card of a set is as tall as the others. The title is cut the same way, and the card's own `tooltip` shows anywhere over it: put the whole text there. |
| `dim` | bool | `false` | The item drawn faded (0.1.152): something not held or locked. |
| `accent` | colour | | A stripe down the card's left edge in this colour (0.1.152). |

#### `image`

Either a texture the client has (a vanilla, mod or resource-pack texture):

| Field | Type | Default | Description |
|---|---|---|---|
| `texture` | resource location | | Required unless `url` is given. |
| `width`, `height` | int | the region's size | Drawn size in GUI pixels. Shrunk to the width available, keeping its shape. |
| `u`, `v` | number, 0 to 8192 | 0 | Top-left corner of the region in the texture. |
| `region_width`, `region_height` | int, 0 to 1024 | `width`, `height` | Size of the region in the texture. |
| `texture_width`, `texture_height` | int, 0 to 8192 | the region's size | Size of the whole texture file. |
| `fit` | `contain`, `cover`, `stretch` | | Given: the whole texture is fitted to the box instead of the u/v region. (0.1.139) |

Or a picture from a link (0.1.139):

| Field | Type | Default | Description |
|---|---|---|---|
| `url` | string | | `https://` only, at most 512 characters, no spaces. |
| `width`, `height` | int | 32 by 32 | Drawn size. |
| `fit` | `contain`, `cover`, `stretch` | `contain` | `contain`: the whole picture, centred. `cover`: the box filled, the picture's middle shown. `stretch`: the picture stretched to the box. |

Each client fetches a link's picture itself, off the render thread: PNG or JPEG, at most 2 MiB and 1024 pixels a
side, redirects only to https, eight seconds to answer. It is cached in `camafy/cache/link-images` for
`linkImageCacheHours`. A failed link is tried again after five minutes, and an old copy on disk stands in when the
link can't be reached. At most 64 pictures are held on the graphics card at once. While a picture loads, has failed,
or the player has switched link pictures off, a plain frame stands in its place. Fetching a picture tells its host the
player's IP address, as opening the link in a browser would; host your pictures somewhere you trust.

#### `head`

| Field | Type | Default | Description |
|---|---|---|---|
| `player` | string | | Required. A player name or UUID (at most 36 characters). |
| `size` | int, 8 to 64 | 16 | |
| `label` | text | | Shown beside the face. |
| `uuid` | UUID | | The account (0.1.152). With an online-mode UUID the client asks Mojang for the account's own skin when the player isn't in its player list. |
| `textures`, `signature` | strings | | The skin the server knows the player in (0.1.152): Mojang's signed `textures` property, as on a profile (`skin.PlayerSkins.seenIn` gives it, a `/skin` included). The client checks the signature; no request. |

A face is the player list's skin when the player is listed, else `textures`, else the account's own skin by `uuid`, else by name; each is asked for once and kept for the session, the default skin standing in while it loads (0.1.152; before, a player not in the list always had a default face).

#### `bar`

| Field | Type | Default | Description |
|---|---|---|---|
| `value` | number | 0 | Must be finite. |
| `max` | number | 1 | Must be finite; 0 or less becomes 1. |
| `color` | colour | the screen's accent | |
| `label` | text | | Drawn on the bar, or above it when the bar is under 9 pixels tall. |
| `height` | int, 4 to 24 | 10 | |

### Input elements

Inputs hold a value the player sets. A `submit` sends their values to the server. An input's `on_change` (a list of
actions, usually `["submit"]`) runs when its value changes and is reported as a CHANGE event.

| When `on_change` runs | |
|---|---|
| `input` | After the typing pauses: 400 ms, or the input's `pause`. |
| `toggle`, `choice` | At once. |
| `slider` | When it is let go, or on each arrow-key step. |

#### `input` (a text field)

| Field | Type | Default | Description |
|---|---|---|---|
| `value` | string | `""` | The starting text. Cut to `max_length`. |
| `max_length` | int, 1 to 4096 | 64 | |
| `lines` | int, 1 to 12 | 1 | More than 1: a text area that accepts line breaks. |
| `hint` | text | | Grey text shown while it is empty. |
| `label` | text | | Shown above the field. |
| `numeric` | bool | `false` | Whole numbers only (0.1.117): the field refuses anything but digits, is one line, and the value is held to `min` and `max` where they are given. The value is still sent as a string of digits. |
| `min`, `max` | number | | For a numeric input. |
| `pause` | int, 50 to 2000 | 400 | Milliseconds the typing must rest before `on_change` runs. (0.1.141) |
| `on_change` | list of actions | | |

Enter in a one-line input presses the footer's first button that submits, as in a web form.

#### `toggle` (a check box)

| Field | Type | Default | Description |
|---|---|---|---|
| `value` | bool | `false` | |
| `label` | text | | |
| `on_change` | list of actions | | |

#### `choice`

| Field | Type | Default | Description |
|---|---|---|---|
| `options` | list | | Required, 1 to 64. Each is an id string or `{"id": "...", "label": text}`; an option without a label shows its id. Option ids are at most 64 characters. |
| `value` | string | the first option | An option's id. A value that is not an option becomes the first. |
| `style` | `cycle`, `row` | `cycle` | `cycle`: one button that steps through the options. `row`: every option as a segment side by side. There is no dropdown. |
| `label` | text | | |
| `on_change` | list of actions | | |

#### `slider`

| Field | Type | Default | Description |
|---|---|---|---|
| `min` | number | 0 | Must be finite. |
| `max` | number | 1 | Must be finite and above `min`. |
| `step` | number | 0 | 0: any value. Otherwise values are held to `min + n × step`, and the arrow keys move one step. |
| `value` | number | `min` | Held to the range and step. |
| `decimals` | int, 0 to 6 | | Decimal places shown. |
| `label` | text | | |
| `on_change` | list of actions | | |

### Layout elements

Layouts hold other elements in `children`. Elements may be nested at most 12 deep.

| Type | Fields | Description |
|---|---|---|
| `row` | `children`, `gap` (0 to 32, default 4), `align` (`stretch`, `start`, `center`, `end`; default `stretch`) | Children side by side. `stretch`: the children without a `width` share the space left. Other aligns: each child at its natural width, the group placed at the start, centre or end. Children that don't fit go on to another line. |
| `column` | `children`, `gap` | Children one under another, each as wide as the column. |
| `grid` | `children`, `columns` (1 to 16, default 2), `gap` | Children in equal columns, left to right, then down. |
| `panel` | `children`, `title` (text), `gap` | A card with an optional title: groups a section. |
| `list` | `children`, `height` (20 to 2000), `gap` | A column that scrolls on its own inside `height` pixels. The mouse wheel passes on to the body's scroll at the list's ends. |
| `tabs` | `children` (or `tabs`): only `tab` elements; `value`: the id of the tab shown first | Tab buttons, and the chosen tab's children under them. An entry without a `type` is a `tab`. Without a `value` the first tab is shown; the player's own choice is kept across updates and a redraw of the same id. |
| `tab` | `label` (text), `children` | One tab. Only inside `tabs`. |
| `spacer` | `height` (0 to 256), `width` | Empty space. |
| `separator` | | A thin horizontal line. |

Every control is at least as wide as its label needs. The panel works in GUI pixels, so it follows the player's GUI
scale and stays inside the window at any size.

### Actions

Buttons and items have `actions`; inputs have `on_change`. Each is a list of up to 16 actions, run in order on the
client. An action is an object with a `type`, or just the type as a string (`"close"`, `"submit"`).

| Type | Fields | What it does |
|---|---|---|
| `submit` | `values` (list of input ids, optional), `close` (bool, optional) | Sends the values of the screen's inputs to the server (only those named in `values`, when given) and the host hears SUBMIT (or CHANGE, from `on_change`). `"close": true` closes the screen after sending. |
| `close` | | Closes the screen. The host hears CLOSE with reason PLAYER. |
| `open` | `screen` | Shows a carried screen ([Carried screens](#carried-screens)). The screen must be carried along, or the definition is refused. |
| `command` | `command` (at most 256 characters, no line breaks or `§`) | The client sends it as the player's own command, as if typed, so the server's own permission check decides. `$(id)` is replaced by that input's current value on this screen. The leading `/` is optional. |
| `suggest` | `command` | Opens the chat with this text for the player to finish. Stops the actions after it. |
| `copy` | `text` (at most 4096 characters) | Copies the text to the clipboard. |
| `url` | `url` (`http://` or `https://`, at most 512 characters) | Opens the page after the game's own link confirmation. Stops the actions after it. |
| `sound` | `sound` (sound id), `volume` (0 to 4, default 1), `pitch` (0.5 to 2, default 1) | Plays a UI sound on the client. |

An `open` or a `close` takes effect after the rest of the list has run (an `open` wins over a `close`). Nothing here
can make the server run something in the player's name except through their own command path: a `command` action
has exactly the rights of the player typing it.

### Carried screens

A screen can carry other screens in `screens` (an object from id to screen, at most 32). An `open` action shows one
at once, without a round trip: good for wizards, detail pages and confirmations. The server is told
(a NAVIGATE event, and `ScreenSession.screenId()` says which one is on display), and `update` acts on the screen on
display unless a change names another with `"screen"`. Carried screens can't carry screens of their own: everything
is carried by the root.

```json
{
  "id": "shop",
  "title": "Shop",
  "body": [
    {"type": "item", "id": "sword", "item": "minecraft:iron_sword", "label": "Iron sword", "lines": ["50 coins"],
     "actions": [{"type": "open", "screen": "confirm"}]}
  ],
  "screens": {
    "confirm": {
      "title": "Buy the iron sword?",
      "body": ["It costs 50 coins."],
      "footer": [
        {"type": "button", "id": "buy", "label": "Buy", "style": "primary", "actions": [{"type": "submit", "close": true}]},
        {"type": "button", "id": "cancel", "label": "Cancel", "actions": [{"type": "open", "screen": "shop"}]}
      ]
    }
  }
}
```

The handler hears `SUBMIT` with `screen()` = `confirm` and `element()` = `buy`. Inputs are kept per screen:
`ScreenSession.values(screenId)` reads another screen's.

### Minecraft 1.21.6 dialogs

A definition whose `type` is a 1.21.6 dialog type is converted on reading (`ScreenDef.fromDialog`):

| Dialog | Becomes |
|---|---|
| `minecraft:notice`, `confirmation` | The body and inputs, and a footer of its buttons. |
| `multi_action` | Its buttons in a grid of `columns` (default 2) in the body. |
| `dialog_list` | One button per inline dialog, each opening it as a carried screen. Dialogs named by id or tag are not supported (they live in the game's registry). |

Body `plain_message` becomes `text`, `item` becomes `item`. Inputs `text`, `boolean`, `single_option` and
`number_range` become `input`, `toggle`, `choice` and `slider` (the input's `key` is its id). Button actions
`run_command` and `dynamic/run_command` (with `$(key)` templates) become `command`, `suggest_command` becomes
`suggest`, `open_url` becomes `url`, `copy_to_clipboard` becomes `copy`, `show_dialog` with an inline dialog becomes
`open`, and `custom` / `dynamic/custom` become `submit`. `can_close_with_escape` and `after_action` are honoured.

```json
{"type": "minecraft:confirmation", "title": "Reset your plot?",
 "body": [{"type": "minecraft:plain_message", "contents": "This can't be undone."}],
 "yes": {"label": "Reset", "action": {"type": "minecraft:run_command", "command": "/plot reset"}},
 "no": {"label": "Keep it"}}
```

### Limits

| What | Limit | Constant |
|---|---|---|
| A definition, as the JSON sent | 256 KiB | `ScreenDef.MAX_BYTES` |
| Elements across the screen and its carried screens | 1024 | `ScreenDef.MAX_ELEMENTS` |
| Nesting depth | 12 | `ScreenDef.MAX_DEPTH` |
| Carried screens | 32 | `ScreenDef.MAX_SCREENS` |
| An id | 64 characters | `ScreenDef.MAX_ID` |
| An input's `max_length` | 4096 | `ScreenDef.MAX_INPUT_LENGTH` |
| A choice's options | 64 | `ScreenDef.MAX_OPTIONS` |
| Actions per list | 16 | `ScreenDef.MAX_ACTIONS` |
| `lines` per element | 8 | `ScreenDef.MAX_LINES` |
| An update, as the JSON sent | 64 KiB | `ScreenNet.MAX_UPDATE_BYTES` |
| Reports from one player | 20 a second (bursts of 20) | `ServerScreens.EVENTS_PER_SECOND` |
| Screens remembered for Back | 8 | `ServerScreens.MAX_BACK` |

---

## The Java API

### ServerScreens

`net.camacraft.camafy.screen.ServerScreens`. All methods are for the server thread.

**Opening**

| Method | Description |
|---|---|
| `Shown open(ServerPlayer, ScreenDef, ScreenHandler)` | Opens the screen. Returns `SCREEN` (a real screen), `CHEST` (a chest menu, for a client without Camafy) or `NONE` (not opened). The definition is copied, so changing it afterwards changes nothing that is open. A screen already open for the player is replaced. |
| `Shown open(ServerPlayer, ScreenDef, ScreenHandler, boolean chest)` | `chest = false`: never fall back to a chest menu (returns `NONE` for a client without Camafy). |
| `Shown openJson(ServerPlayer, String json[, ScreenHandler])` | Parses and opens. Throws `IllegalArgumentException` listing every problem. |
| `Shown openFile(ServerPlayer, String id[, ScreenHandler])` | Opens a screen of `config/camafy/screens/`. `NONE` (and a warning, logged once) when there is no such file. |

The handler may be `null`: the screen is then only heard by `listen` and the Forge event.

**Changing and closing**

| Method | Description |
|---|---|
| `boolean update(ServerPlayer, String element, String field, Object value)` | Changes one field. The value may be a string, a number, a boolean, a `Component` or any `JsonElement`. An empty element id changes the screen's `title` or `subtitle`. |
| `boolean update(ServerPlayer, String element, JsonObject fields)` | Changes several fields of one element. |
| `boolean update(ServerPlayer, JsonArray changes)` | Changes several elements in one message. See [Live updates](#live-updates). |
| `boolean close(ServerPlayer)` | Closes the player's screen. Their handler hears CLOSE with reason SERVER. |
| `boolean close(ServerPlayer, ScreenSession)` | Closes it only if that session is still the open one, so a host does not close a screen another host has put in its place. |

**Asking**

| Method | Description |
|---|---|
| `ScreenSession session(ServerPlayer)` | The player's open session, or `null`. |
| `boolean isOpen(ServerPlayer, String screenId)` | Whether the opened definition, or the carried screen on display, has that id. |
| `boolean canShow(ServerPlayer)` | Whether the player's client can draw a real screen: the switch is on and the client has the `camafy:screen` channel. |
| `boolean chestCanShow(ScreenDef)` | Whether the screen can be shown as a chest menu. |
| `boolean enabled()` | The `[screens] serverScreens` switch. |
| `Object check(ScreenDef.Element input, Object raw)` | A value as the input would accept it, or `null`. The same check the server applies to reports. |

**Listening and counting**

| Method | Description |
|---|---|
| `listen(String screenId, ScreenHandler)` / `unlisten(...)` | Hears every event of every session whose definition has this id, whoever opened it. |
| `passed()`, `dropped()`, `droppedBy()` | Reports taken and dropped since the server started, and the dropped ones by reason. |
| `backs()` | Screens reopened by Back since the server started. |
| `openScreens(MinecraftServer)` | Player name to the screen they have open. |

### Building screens in Java: Screens

`net.camacraft.camafy.screen.Screens` writes the same JSON through methods. `build()` parses it and throws
`IllegalArgumentException` listing every problem.

```java
ScreenDef def = Screens.screen("vote").title("Vote for the map").width(300).escape(true)
        .body(
            Screens.text(Component.literal("Pick one")),
            Screens.choice("map", Component.literal("Map"), "castle", "harbour").style("row"),
            Screens.slider("rounds", Component.literal("Rounds"), 1, 9, 1, 3),
            Screens.panel(Component.literal("Options"),
                Screens.toggle("hardcore", Component.literal("Hardcore"), false),
                Screens.input("note", 64).set("hint", "A note for the host")))
        .footer(Screens.button("ok", Component.literal("Vote")).style("primary").submit().close())
        .build();
```

| Factory | Element |
|---|---|
| `screen(id)` | A `ScreenBuilder`: `title`, `subtitle`, `width`, `height`, `escape`, `back`, `walk`, `accent(argb)`, `body(...)`, `footer(...)`, `carry(ScreenBuilder)`, `json()`, `build()`. |
| `text(Component)`, `text(String)` | `text` |
| `button(id, Component label)` | `button` |
| `item(id, ItemStack)` | `item` (`itemSpec(stack)` gives the item JSON, NBT included) |
| `image(id, ResourceLocation, width, height)` | `image` from a texture |
| `head(player)` | `head` |
| `bar(id, value, max)` | `bar` |
| `input(id, maxLength[, pauseMs])` | `input` |
| `number(id, min, max, value)` | a numeric `input` |
| `toggle(id, Component, value)` | `toggle` |
| `choice(id, Component, String... options)` | `choice` (add labelled options with `.option(id, Component)`) |
| `slider(id, Component, min, max, step, value)` | `slider` |
| `row(...)`, `column(...)`, `grid(columns, ...)`, `panel(Component, ...)`, `list(height, ...)`, `tabs(...)`, `tab(id, Component, ...)`, `spacer(height)`, `separator()` | layouts |

Each element (`Screens.El`) has `id`, `width`, `slot`, `tooltip`, `visible`, `enabled`, `label`, `value`, `style`,
`icon(ItemStack)`, `lines(...)`, `option(...)`, the actions `submit(String... values)`, `close()`, `open(screen)`,
`command(cmd)`, `suggest(cmd)`, `copy(text)`, `url(url)`, `sound(id)`, `submitOnChange()` (adds a `submit` to
`on_change`), and `set(key, value)` for any other field. Note that `.submit().close()` adds two actions (send, then
close), the same as `{"type": "submit", "close": true}`.

### Hearing the player: handlers and events

A `ScreenHandler` is a functional interface, `void handle(ScreenEvent event)`. Each event is heard, in this order, by
the handler given to `open`, by every `listen` handler for the definition's id, and then on Forge's event bus as a
`ServerScreenEvent` (`get()` returns the `ScreenEvent`; not cancellable). An exception from any of them is caught and
logged once; it does not stop the others.

`ScreenEvent` is a record:

| Component | Description |
|---|---|
| `kind()` | `SUBMIT`, `CHANGE`, `NAVIGATE`, `CLOSE` or `BACK` (below). |
| `player()` | The `ServerPlayer`. |
| `session()` | The `ScreenSession`. |
| `screen()` | The id of the screen on display (a carried screen's after an `open`). |
| `element()` | The element that sent it. Empty for NAVIGATE, CLOSE and BACK. |
| `values()` | The screen's input values: the ones just sent laid over what the server held. |
| `right()`, `shift()` | A right click; shift was held. |
| `reason()` | Why a CLOSE happened, otherwise `null`. |

| Kind | When |
|---|---|
| `SUBMIT` | A `submit` action ran: a button, an item, or a chest-menu slot. |
| `CHANGE` | An input with a `submit` in its `on_change` changed. `element()` is the input; `values()` holds its new value beside the others as the server held them. |
| `NAVIGATE` | The player went to a carried screen, or back to the carried screen before it. |
| `CLOSE` | The session ended. Sent **exactly once** per session. |
| `BACK` | The player came back to this screen with Back (0.1.132). This is a new session ([The way back](#the-way-back)). |

| CloseReason | Why |
|---|---|
| `PLAYER` | Escape, a `close` action, or the client opened another screen of its own. |
| `SERVER` | `ServerScreens.close`. |
| `REPLACED` | `ServerScreens.open` put another screen in its place, **including a screen of the same id opened again to redraw it**. |
| `LEFT` | The player logged out, or the server stopped. |
| `BACK` | The player pressed Back and the screen this one was opened from took its place. |

Because a redraw by `open` ends the old session with REPLACED, a host that cleans up on CLOSE should check the
reason, or check that the session closing is still the one it holds.

`ScreenValues` reads the values:

| Method | Returns |
|---|---|
| `text(id[, fallback])` | A text input's text, a choice's option id, `"true"`/`"false"`, or a number without a needless `.0`. |
| `option(id)` | A choice's option id (the same as `text`). |
| `bool(id)` | A toggle. |
| `number(id, fallback)` | A slider, or a numeric input (parsed from its digits). |
| `has(id)`, `ids()`, `raw(id)`, `asMap()` | |

Every value in it has already been checked against the input's limits.

### Sessions

`ScreenSession` is the server's record of an open screen. Read it from `event.session()` or
`ServerScreens.session(player)`.

| Method | Description |
|---|---|
| `player()` | The player's UUID. |
| `id()` | The session's number (counts up across the server). |
| `rootId()` | The id of the definition that was opened. |
| `screenId()` | The id of the screen on display. |
| `version()` | Goes up by one with every update. |
| `isOpen()`, `isChest()` | Whether it is still open; whether the player sees it as a chest menu. |
| `definition()` | The definition with every update applied. Read it; change it only through `ServerScreens.update`. |
| `values()`, `values(screenId)` | The inputs' values as the server holds them. |
| `canGoBack()`, `parentId()`, `depth()`, `trail()`, `cameBack()` | The way back ([below](#the-way-back)). |

---

## Live updates

`ServerScreens.update` changes the screen while it stays open. The player keeps their scroll, focus, chosen tab and
typed text.

```java
// one field
ServerScreens.update(player, "timer", "text", "0:42");
// several fields of one element
JsonObject f = new JsonObject();
f.addProperty("value", 80);
f.addProperty("color", "#55FF55");
ServerScreens.update(player, "progress", f);
// several elements at once: one message, all or nothing
JsonArray changes = JsonParser.parseString("""
    [{"id": "buy", "enabled": false, "tooltip": "Not enough coins"},
     {"id": "price", "text": "Price: 120"},
     {"title": "Shop (sale ends soon)"}]
    """).getAsJsonArray();
ServerScreens.update(player, changes);
```

- A change is `{"id": <element>, <field>: <value>, ...}`. Without an `id` it changes the screen's `title` and
  `subtitle`. `"screen": "<id>"` aims at a carried screen instead of the one on display.
- Only these fields can be updated (`ServerScreens.UPDATABLE`): `text`, `label`, `title` (a panel's), `lines`,
  `tooltip`, `hint`, `value`, `min`, `max`, `step`, `options`, `visible`, `enabled`, `item`, `icon`, `player`,
  `texture`, `color`, `style`, `max_length`, `size`, `scale`, `align`, `decimals`, `url`, `fit`. To change anything
  else (an element's type, children, actions, width), open the screen again.
- The whole list is checked as a definition would be. If any change is wrong (no such element, a field that can't
  change, a value the element can't hold), nothing is applied, `update` returns `false` and the problem is logged
  once. An update must fit in 64 KiB.
- Setting an input's `value` sets what it holds. Changing its limits (`min`, `max`, `step`, `options`, `max_length`,
  `lines`, `visible`, `enabled`) keeps the player's value where the new limits allow it, and makes any report the
  client made before the change stale (dropped as `version`).
- In a screen with `"markdown": true`, updated texts are read as rich text too.
- For a chest menu, the menu is redrawn.

**Redrawing by opening again.** Opening a definition with the **same id** as the open one replaces it but keeps the
player's scroll, focus, tab and typed text on the client, and keeps the carried screen on display and the way back.
This is the simplest way to change a screen's structure (a shop page with new items). The old session's handler hears
CLOSE with reason REPLACED; the new session starts at version 1.

**Many players.** Sessions are per player: to change a screen everyone has open, call `update` for each player.
Updates are cheap (only the changed fields are sent).

## The way back

Since 0.1.132, a screen of another id opened while one of the server's screens is open on the player's client is
**opened from** it (whether a click on the first opened it, or the server put it over it). The server remembers the
first screen as the player left it: its updates, the carried screen on display, what the player had typed and set,
and its handler. The client draws a Back button at the left of the footer.

- Pressing Back first steps back through carried screens. With none left, the server opens the remembered screen
  again as a **new session**: the screen being left hears CLOSE with reason BACK, and the handler of the screen that
  returns hears a BACK event (`session().cameBack()` is true). A host that keeps state per session takes the new
  session there.
- Opening a screen that already lies behind takes the way back it had, so Back never runs in a circle. A redraw (the
  same id) keeps the way back. At most 8 screens are remembered.
- `"back": false` on a screen: no Back button, and nothing is remembered behind it.
- Chest menus have no Back.

## What the server trusts

A report from a client is the client's word. Before a handler hears it, the server checks it against the session it
keeps, and drops it whole if anything is off:

| Check | Dropped as |
|---|---|
| At most 20 reports a second per player, by the clock. | `rate` |
| It names the player's own open session (not a chest menu). | `session` |
| Its version is between 1 and the session's current version. | `version` |
| It comes from the screen on display. | `screen` |
| The element exists, is visible and enabled (and so is every layout it sits in), and has a `submit` in its `actions` (or, for a change, in its `on_change`). | `element` |
| It is no older than the last change to the limits of any element it names. | `version` |
| Its values are only for inputs of that screen that are usable and that the submit may send (those in its `values`, when given); a change carries only the changed input's value. | `value` |
| Each value is what its input takes: a text within `max_length`, made of characters allowed in chat (a line break only where the input has several lines; no `§`); a numeric input's digits held to its bounds; a boolean for a toggle; an option id of the declared list; a finite number inside a slider's range, held to its step. | `value` |
| A move to a carried screen is reachable from the screen on display by a usable `open`. | `navigate` |
| Back is pressed on the screen on display and there is somewhere to go back to. | `back` |

Drops are counted (`ServerScreens.droppedBy()`, `/screen list`) and logged once per player and reason. A `command`
action is not a report: the client sends it as the player's own command and the server's command permissions decide.
The client is never sent more than a definition (256 KiB) or an update (64 KiB) can hold, and the decoder refuses
an event with more than 128 values or a text over 8,192 characters.

What this means for a host: you can trust that a SUBMIT came from a button the screen had, enabled, at a version the
server sent, with values inside the limits you declared. You can't trust that the player *should* be allowed to do
what the button does: check that in the handler (their balance, their permission, the item still in stock), as you
would for a command.

## Clients without Camafy: the chest menu

A player whose client has no `camafy:screen` channel (a vanilla client, or every client while `serverScreens` is
off) gets a chest menu instead, when the screen holds only texts, buttons, items, heads and layouts. A screen with
any input or tabs, in itself or in a carried screen, does not open for them: `open` returns `NONE` and the host
decides what they get instead. In a pack where every player has Camafy, as the CamaCraft pack requires, this path is
not used.

- A button becomes its icon item (a stone button without one), named by its label, with its lines and tooltip as
  lore. A text becomes a sheet of paper, an item stays itself, a head becomes the player's head. Images, bars, spacers
  and separators are left out.
- An element's `slot` (0 to 53) places it; the rest flow in order, nine to a row, each `row` and `grid` row on a row
  of its own, the footer on the last row. Nothing can be taken out of the menu.
- A click runs the element's actions on the server: `submit` reaches the handler as a SUBMIT (with `right()` and
  `shift()`), `close` and `open` do what they say, `command` runs as the player's own command source (their own
  permission level and nodes), `copy`, `url` and `suggest` become a chat line to click, and `sound` plays to the
  player.
- `update` redraws the menu.

Pass `chest = false` to `open` to refuse the fallback.

## Commands, files and permissions

| Command | Permission node | Description |
|---|---|---|
| `/screen open <players> <id>` | `camafy.command.screen` | Opens a screen of `config/camafy/screens/`. |
| `/screen close <players>` | `camafy.command.screen` | Closes their screens. |
| `/screen list` | `camafy.command.screen` | The screens in the folder, who has what open, and the counts of reports taken and dropped. |
| `/screen show <players> <json>` | `camafy.command.screen.edit` | Opens a screen written in the command. |
| `/screen update <players> <element> <json>` | `camafy.command.screen.edit` | Changes fields of an element, e.g. `/screen update @a gold {"value": 40}`. |
| `/screen reload` | `camafy.command.screen.edit` | Reads the folder again and reports the files that could not be read. |

Both nodes stand for operator level 2 and can be given to staff through a permissions mod (LuckPerms, through
Forge's permission API). An element id that holds a `#` (the ids given to elements without one) must be quoted in a
command: `/screen update @p "#1" {"text": "..."}`.

**The folder** `config/camafy/screens/` holds one screen per `.json` file. The file's name is its id (an `id` in the
file is replaced). It is read when the server starts and by `/screen reload`; a file that can't be read is reported
in the log and left out, and the others load.

## KubeJS

```js
const ServerScreens = Java.loadClass('net.camacraft.camafy.screen.ServerScreens')

// open with a handler
ServerScreens.openJson(player, JSON.stringify({
  id: 'kjs_name',
  title: 'Your name',
  body: [{ type: 'input', id: 'name', label: 'Name', max_length: 16 }],
  footer: [{ type: 'button', id: 'ok', label: 'Save', style: 'primary', actions: [{ type: 'submit', close: true }] }]
}), e => {
  if (e.kind().name() == 'SUBMIT') {
    console.log(e.player().username + ' saved the name ' + e.values().text('name'))
  }
})

// change and close
ServerScreens.update(player, 'gold', 'value', 40)
ServerScreens.close(player)

// hear every screen, whoever opened it
ForgeEvents.onEvent('net.camacraft.camafy.screen.ServerScreenEvent', event => {
  const e = event.get()
  if (e.kind().name() == 'SUBMIT' && e.session().rootId() == 'welcome') {
    console.log(e.player().username + ' pressed ' + e.element())
  }
})
```

## On the client

- **Look.** The CamaCraft dashboard theme (`client.gui.theme`): a centred panel with a header band, the accent
  stripe, flat themed buttons, fields, check boxes, segments and sliders, cards for panels and item cards, and scroll
  bars where the body or a list scrolls. Tooltips are drawn over everything. The game does not pause.
- **Keyboard.** Tab moves the focus; a control is lit on hover, or on focus after keyboard navigation. Enter in a
  one-line input presses the footer's first button that submits. Escape closes the screen when `escape` is true.
  Arrow keys step a slider that has a `step`.
- **InvMove.** With InvMove installed, a server screen holds the player still unless it says `"walk": true`, and
  always while a text input has the focus.
- **What the client keeps.** What the player has typed, ticked and slid on each screen of the session, the scroll of
  the body and of each list, the chosen tab and the focus are kept across updates, a window resize and a redraw of
  the same id.
- **No key mappings and no mixins.** The client half only opens a screen when the server sends one.

## The network messages

`camafy:screen`, made with `CamafyChannel.createOptional`, protocol `"2"`. A client without the channel is never sent
a screen; a client with it on a server without it never sees one.

| Message | Direction | Content |
|---|---|---|
| `Open` | to the client | Session, version, the definition as UTF-8 JSON (with the server's `$back` block for the way back). |
| `Update` | to the client | Session, new version, a JSON list of changes. |
| `Close` | to the client | Session. |
| `Event` | to the server | Session, version, screen, element, kind (submit 0, change 1), flags (right 1, shift 2), values (id to string, boolean or double). |
| `Navigate` | to the server | Session, version, the carried screen shown. |
| `Back` | to the server | Session, version, the screen Back was pressed on. Sent only to a server whose screens say they answer it (0.1.132). |
| `Closed` | to the server | Session. |
| `MerchantButtonList`, `MerchantClick` | both | The trade-screen buttons ([below](#buttons-on-the-vanilla-trade-screen)). |

Hosts never use these directly; `ServerScreens` sends and checks them.

## Buttons on the vanilla trade screen

`MerchantButtons` (0.1.116) is a smaller API on the same channel: a server mod adds buttons above the vanilla
merchant (villager or wandering trader) screen. CamaCraft Economy's "Market" button on the wandering trader is one.

```java
MerchantButtons.register("mymod:sell_all", Component.literal("Sell all"), Component.literal("Sell every crop you carry"),
        (player, merchant) -> merchant instanceof Villager v && v.getVillagerData().getProfession() == VillagerProfession.FARMER,
        (player, merchant) -> sellAll(player, merchant));
```

- `register(id, label, tooltip, shows, click)`: `shows` decides per player and merchant; `registerAsync` lets it
  answer later through a `CompletableFuture`.
- At most 8 buttons per screen; ids up to 64 characters.
- A click comes back as the button's id alone. The server checks that the player still has that trade menu open
  with a living merchant within 10 blocks, asks `shows` again, allows one click per 5 ticks, and only then runs
  `click` on the server thread.

## Testing

- **Harness scenarios** (`TESTING\PACK HARNESS`, entries in `DOCS\testing\HARNESS_SCENARIOS.md`): `camafy_gui`
  opens a screen with every element, drives it through its own controls, updates it, sends forged reports and checks
  they are dropped, and checks the chest menu; `gs_screens` covers Game Start's screens; `hub_menu` covers the way
  back, label widths and the single close control.
- **Client snapshot.** `net.camacraft.camafy.client.screen.ServerScreenClient.snapshot()` returns what the open screen
  holds: session, version, screen and root id, title, the panel's rectangle, each element's texts, values, visibility
  and tooltip, each control's rectangle (`widget.<key> = x y w h`), and counts of what the client sent.
- **Checking a definition.** `ScreenDef.parse(json)` throws `ScreenDef.Invalid` with `problems()`; `/screen show` in
  game prints them.

## Source map

| File | What it holds |
|---|---|
| `screen/ServerScreens.java` | The API: open, update, close, listen; the session checks and the way back. |
| `screen/ScreenDef.java` | The format: parsing, normalising, limits, 1.21.6 dialogs, colours. |
| `screen/Screens.java` | The Java builder. |
| `screen/ScreenSession.java` | A player's open screen as the server keeps it. |
| `screen/ScreenEvent.java`, `ScreenHandler.java`, `ScreenValues.java`, `ServerScreenEvent.java` | What hosts hear. |
| `screen/ScreenText.java` | Rich text (markdown and colour codes). |
| `screen/ScreenChest.java` | The chest-menu fallback. |
| `screen/ScreenFiles.java`, `ScreenCommand.java`, `ScreenConfig.java` | The folder, `/screen`, the switch. |
| `screen/ScreenNet.java` | The network messages. |
| `screen/MerchantButtons.java` | Buttons on the trade screen. |
| `client/screen/ServerScreenView.java` | The drawn screen: layout, widgets, actions, the way back. |
| `client/screen/ScreenWidgets.java` | The themed controls. |
| `client/screen/ServerScreenClient.java` | Receives the messages; the test snapshot. |
| `client/screen/LinkImages.java`, `ScreenPictures.java`, `ScreenClientConfig.java` | Pictures from links and textures; the client options. |
| `client/screen/MerchantButtonsClient.java` | Draws the trade-screen buttons. |

## What came in which version

| Camafy | Added |
|---|---|
| 0.1.95 | Server screens: the format, the elements and actions, carried screens, live updates, the session checks, the chest menu, `config/camafy/screens/`, `/screen`, 1.21.6 dialogs. |
| 0.1.102 | A text field shows its whole text when the screen is drawn again. |
| 0.1.108 | A disabled primary button looks disabled; the snapshot reports tooltips. |
| 0.1.116 | Buttons on the vanilla trade screen (`MerchantButtons`); protocol 2. |
| 0.1.117 | Numeric inputs (`"numeric": true`, `Screens.number`). |
| 0.1.132 | The way back (`"back"`, the BACK event and close reason); every control as wide as its label; rows wrap instead of squeezing. |
| 0.1.133 | One close control: the header × only where the footer has no Close of its own. |
| 0.1.137 | `"walk"` with InvMove; the mouse wheel passes from a list at its end to the body; controls lit only on hover or keyboard focus. |
| 0.1.139 | Rich text (`"markdown"`), a text's `color`, pictures from https links, picture icons on buttons, `fit`, the client's `[screens]` options. |
| 0.1.141 | An input's `pause` before its `on_change` runs. |

The Camafy README's "New in" sections give the details of each.

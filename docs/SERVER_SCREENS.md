# Server screens

A server can open its own screens on a player's client. A screen is JSON that the server sends. It can have text, buttons, items, pictures, text fields, sliders and tabs, and it can change while it is open. Only the server needs your mod or script. The client only needs Camafy.

The code is in `net.camacraft.camafy.screen`.

## Quick start

### With a JSON file

Put a file in `config/camafy/screens`. Its name is the id of the screen. This is `welcome.json`:

```json
{
  "title": "Welcome",
  "subtitle": "Pick a starting kit",
  "width": 300,
  "body": [
    "Choose one. You can change it later at spawn.",
    {"type": "choice", "id": "kit", "label": "Kit", "style": "row",
     "options": [{"id": "miner", "label": "Miner"}, {"id": "farmer", "label": "Farmer"}]}
  ],
  "footer": [
    {"type": "button", "id": "ok", "label": "Start", "style": "primary",
     "actions": [{"type": "command", "command": "/kit $(kit)"}, "close"]}
  ]
}
```

Run `/screen reload`, then `/screen open @p welcome`. The button runs `/kit miner` or `/kit farmer` as the player.

### With Java

```java
ScreenDef def = Screens.screen("mymod.bank").title("Bank").width(260)
        .body(
            Screens.text("Balance: 0").id("balance"),
            Screens.number("amount", 1, 10_000, 100).label(Component.literal("Amount")))
        .footer(
            Screens.button("deposit", Component.literal("Deposit")).style("primary").submit("amount"),
            Screens.button("close", Component.literal("Close")).close())
        .build();

ServerScreens.open(player, def, e -> {
    if (e.kind() == ScreenEvent.Kind.SUBMIT && e.element().equals("deposit")) {
        long amount = (long) e.values().number("amount", 0);
        long balance = deposit(e.player(), amount);
        ServerScreens.update(e.player(), "balance", "text", "Balance: " + balance);
    }
});
```

### With KubeJS

```js
const ServerScreens = Java.loadClass('net.camacraft.camafy.screen.ServerScreens')

ServerScreens.openJson(player, JSON.stringify({
  id: 'nickname',
  title: 'Your name',
  body: [{ type: 'input', id: 'name', label: 'Name', max_length: 16 }],
  footer: [{ type: 'button', id: 'ok', label: 'Save', style: 'primary', actions: [{ type: 'submit', close: true }] }]
}), e => {
  if (e.kind().name() == 'SUBMIT') {
    console.log(e.player().username + ' saved ' + e.values().text('name'))
  }
})
```

## The screen

All fields are optional. A number outside its range is set to the nearest allowed value. If something is wrong, such as an unknown item, the screen is refused and you get a list of all problems.

| Field | Type | Default | Description |
|---|---|---|---|
| `id` | id | `screen` | The file name replaces it. Ids have 1 to 64 letters, digits or `_ . : / -` |
| `title` | text | the id | |
| `subtitle` | text | | A second line below the title |
| `width` | 0 to 1024 | 320 | In GUI pixels |
| `height` | 0 to 1024 | 0 | 0 fits the content. The body scrolls when it is too tall |
| `accent` | color | `#7FA2FF` | Color of the header stripe, primary buttons and bars |
| `escape` | true or false | `true` | Whether Escape closes it. If false, add a button that does |
| `back` | true or false | `true` | Shows a [Back button](#the-back-button) when it opens over another screen |
| `walk` | true or false | `false` | Lets the player walk while it is open. Needs InvMove |
| `markdown` | true or false | `false` | Turns on [rich text](#rich-text) |
| `body` | elements | | One below the other |
| `footer` | elements | | One row at the bottom |
| `screens` | id to screen | | [More screens](#several-screens-at-once) that come along |

## Elements

An element is an object with a `type`. A plain string is a `text` element.

These fields work on every element:

| Field | Type | Default | Description |
|---|---|---|---|
| `id` | id | `#1`, `#2`, … | Set one on everything you want to read or update |
| `visible` | true or false | `true` | A hidden element takes no space |
| `enabled` | true or false | `true` | A disabled element is gray and can't be used |
| `tooltip` | text | | |
| `width` | 0 to 1024 | 0 | 0 lets the layout decide |
| `markdown` | true or false | from the screen | Rich text for this element and everything inside it |
| `slot` | -1 to 53 | | Its place in the [chest menu](#clients-without-camafy) |

### Texts, colors and items

A text is a string or a Minecraft text component, as in `/tellraw`. Click and hover events work.

A color is `"#RRGGBB"`, `"#AARRGGBB"`, a color name such as `"gold"`, or a number.

An item is an id or an object:

```json
{"id": "minecraft:diamond_sword", "count": 1, "nbt": "{Enchantments:[{id:\"minecraft:sharpness\",lvl:5s}]}"}
```

### Rich text

With `"markdown": true` these work in plain strings:

| Write | For |
|---|---|
| `&6`, `&l`, `&r` | Color and format codes |
| `&#FF8800`, `<#FF8800>text</#FF8800>`, `<gold>text</gold>` | Colors |
| `**bold**`, `*italic*`, `__underline__`, `~~strike~~`, `` `code` `` | Emphasis |
| `[label](https://…)` | A link |
| `# `, `## `, `### ` | Headings |
| `- `, `1. `, `> `, `---` | Lists, quotes and a line |
| `\*` | The character itself |

### Content

**`text`**

| Field | Type | Default |
|---|---|---|
| `text` | text | required |
| `align` | `left`, `center`, `right` | `left` |
| `color` | color | |
| `scale` | 0.5 to 3 | 1 |

**`button`**

| Field | Type | Default | Description |
|---|---|---|---|
| `label` | text | | |
| `icon` | item or picture | | A picture is `{"url": "https://…"}` or `{"texture": "…", "texture_width": 16, "texture_height": 16}` |
| `lines` | up to 8 texts | | Smaller lines below the label |
| `style` | `normal`, `primary`, `danger` | `normal` | |
| `actions` | actions | | What a click does |

**`item`**

| Field | Type | Default | Description |
|---|---|---|---|
| `item` | item | required | |
| `size` | 16 to 64 | 16 | |
| `label`, `lines` | text, up to 8 texts | | Text next to the item. This makes it a card |
| `card` | true or false | `false` | A card without text |
| `line_rows` | list of 0 to 4 | | How many rows each line takes, so all cards have the same height |
| `dim` | true or false | `false` | Draws the item faded |
| `accent` | color | | A stripe on the left of the card |
| `actions` | actions | | What a click does |

**`image`** with a texture from the game, a mod or a resource pack:

| Field | Type | Default | Description |
|---|---|---|---|
| `texture` | id | required | |
| `width`, `height` | GUI pixels | size of the region | |
| `u`, `v` | pixels | 0 | The left and top edge of the region to show |
| `region_width`, `region_height` | pixels | `width`, `height` | Size of the region |
| `texture_width`, `texture_height` | pixels | size of the region | Size of the whole file |
| `fit` | `contain`, `cover`, `stretch` | | Shows the whole texture instead of a region |

**`image`** from the web:

| Field | Type | Default | Description |
|---|---|---|---|
| `url` | `https` address | required | PNG or JPEG, up to 2 MB and 1024 pixels on each side |
| `width`, `height` | GUI pixels | 32 | |
| `fit` | `contain`, `cover`, `stretch` | `contain` | |

Every player's game loads the picture itself, so the website sees their IP address.

**`head`**

| Field | Type | Default | Description |
|---|---|---|---|
| `player` | name or UUID | required | |
| `uuid` | UUID | | The account, for players who are offline |
| `textures`, `signature` | strings | | A signed skin, as in a game profile |
| `size` | 8 to 64 | 16 | |
| `label` | text | | |

**`bar`**

| Field | Type | Default |
|---|---|---|
| `value`, `max` | numbers | 0, 1 |
| `color` | color | the accent |
| `label` | text | |
| `height` | 4 to 24 | 10 |

### Inputs

All inputs have a `label` and `on_change`. `on_change` is a list of actions, most often `["submit"]`. It runs when the player changes the value.

**`input`** is a text field.

| Field | Type | Default | Description |
|---|---|---|---|
| `value` | string | | |
| `max_length` | 1 to 4096 | 64 | |
| `lines` | 1 to 12 | 1 | More than 1 allows line breaks |
| `hint` | text | | Gray text while it is empty |
| `numeric` | true or false | `false` | Only digits, limited by `min` and `max` |
| `pause` | 50 to 2000 | 400 | Milliseconds without typing before `on_change` runs |

Enter presses the first button in the footer that submits.

**`toggle`** is a check box. `value` is true or false.

**`choice`** is a selection.

| Field | Type | Default | Description |
|---|---|---|---|
| `options` | 1 to 64 | required | Each is an id or `{"id": "…", "label": "…"}` |
| `value` | id | the first | |
| `style` | `cycle`, `row` | `cycle` | One button that steps through them, or all next to each other |

**`slider`** is a number.

| Field | Type | Default | Description |
|---|---|---|---|
| `min`, `max` | numbers | 0, 1 | |
| `step` | number | 0 | 0 allows any value |
| `value` | number | `min` | |
| `decimals` | 0 to 6 | | How many to show |

### Layouts

They hold other elements in `children`. `gap` is the space between them, 0 to 32.

| Type | Fields | Description |
|---|---|---|
| `row` | `gap`, `align`: `stretch`, `start`, `center`, `end` | Next to each other. `stretch` shares the width. What doesn't fit goes to the next line |
| `column` | `gap` | One below the other |
| `grid` | `columns` 1 to 16, `gap` | Equal columns |
| `panel` | `title`, `gap` | A box with a title |
| `list` | `height` 20 to 2000, `gap` | Scrolls inside its height |
| `tabs` | `value`: the first tab to show | Holds only `tab` elements |
| `tab` | `label` | |
| `spacer` | `height` 0 to 256 | Empty space |
| `separator` | | A line |

## Actions

`actions` and `on_change` are lists of up to 16 actions. They run in order on the client. Write an action without fields as a string, for example `"close"`.

| Type | Fields | What it does |
|---|---|---|
| `submit` | `values`: which inputs to send, `close` | Sends the inputs to the server. Without `values` it sends all |
| `close` | | Closes the screen |
| `open` | `screen` | Shows another screen from `screens` |
| `command` | `command` | Runs a command as the player, with the player's permissions. `$(id)` is the value of an input |
| `suggest` | `command` | Opens the chat with this text |
| `copy` | `text` | Copies text |
| `url` | `url` | Opens a website after the game asks |
| `sound` | `sound`, `volume`, `pitch` | Plays a sound |

`open` and `close` take effect at the end of the list. Nothing runs after `suggest` or `url`.

## Several screens at once

A screen can bring up to 32 others in `screens`. An `open` action shows them at once, without asking the server:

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

The server gets a `SUBMIT` with `screen()` = `confirm` and `element()` = `buy`.

## Minecraft 1.21.6 dialogs

You can also use the JSON of a dialog from Minecraft 1.21.6. `notice`, `confirmation`, `multi_action` and `dialog_list` work. A `dialog_list` can only hold dialogs that are written inside it, not ids or tags.

## Java API

Use `ServerScreens` on the server thread.

| Method | What it does |
|---|---|
| `open(player, def, handler)` | Opens a screen. Returns `SCREEN`, `CHEST` for the chest menu, or `NONE` |
| `open(player, def, handler, false)` | The same without the chest menu |
| `openJson(player, json, handler)` | Opens a screen from JSON |
| `openFile(player, id, handler)` | Opens a screen from `config/camafy/screens` |
| `update(player, element, field, value)` | Changes one field |
| `update(player, element, fields)` | Changes several fields of one element |
| `update(player, changes)` | Changes several elements |
| `close(player)` | Closes the screen |
| `session(player)` | The open screen as the server knows it, or null |
| `isOpen(player, id)` | Whether this screen is open |
| `canShow(player)` | Whether the client can show screens |
| `listen(id, handler)` | Hears the events of a screen, whoever opened it |

`Screens` builds the JSON in Java. It has a method for each element type, and `set(key, value)` for every other field. `build()` throws an `IllegalArgumentException` that lists all problems.

### Events

The handler gets a `ScreenEvent`:

| Kind | When |
|---|---|
| `SUBMIT` | A `submit` action ran |
| `CHANGE` | An input with `submit` in its `on_change` changed |
| `NAVIGATE` | The player went to another screen from `screens` |
| `BACK` | The player came back to this screen with Back. It has a new session |
| `CLOSE` | The screen closed. This comes exactly once |

| Method | Returns |
|---|---|
| `player()`, `session()` | Who, and the open screen |
| `screen()`, `element()` | Where the event comes from |
| `values()` | The inputs: `text(id)`, `bool(id)`, `number(id, fallback)`, `option(id)` |
| `right()`, `shift()` | Whether it was a right click or a shift click |
| `reason()` | Why it closed: `PLAYER`, `SERVER`, `REPLACED`, `LEFT` or `BACK` |

Opening a screen again to redraw it also sends `CLOSE`, with `REPLACED`. Check the reason before you clean up.

The Forge bus gets the same events as `ServerScreenEvent`.

### Updates

The player keeps the scroll position, the focus and the typed text.

```java
ServerScreens.update(player, "timer", "text", "0:42");

JsonArray changes = JsonParser.parseString("""
    [{"id": "buy", "enabled": false, "tooltip": "Not enough coins"},
     {"id": "price", "text": "Price: 120"},
     {"title": "Shop (sale ends soon)"}]
    """).getAsJsonArray();
ServerScreens.update(player, changes);
```

- A change without `id` is for the title or subtitle of the screen.
- `"screen": "<id>"` changes another screen from `screens`.
- If one change is wrong, none is applied and `update` returns false.
- You can update `text`, `label`, `title`, `lines`, `tooltip`, `hint`, `value`, `min`, `max`, `step`, `options`, `visible`, `enabled`, `item`, `icon`, `player`, `texture`, `url`, `fit`, `color`, `style`, `size`, `scale`, `align`, `decimals` and `max_length`.

To change anything else, open the screen again with the same id. The scroll position and the typed text stay here too.

### The Back button

A server screen that opens over another one gets a Back button. It brings back the earlier screen with everything the player typed. Camafy remembers up to 8 screens. Set `"back": false` to turn this off for a screen.

### What the server checks

Camafy checks everything a client sends. The button must exist, be visible and enabled, and be able to submit. The values must be within the limits you set. A player can send 20 events a second.

You still have to check whether the player may do it: their balance, their permission, or whether the item is still there.

## Clients without Camafy

They get a chest menu if the screen has no inputs and no tabs. Buttons and texts become items with a name and lore. Pictures and bars are left out. `slot` sets the place of an element. The others are placed in order.

A screen with inputs or tabs doesn't open for them, and `open` returns `NONE`.

## Commands

| Command | What it does | Permission |
|---|---|---|
| `/screen open <players> <id>` | Opens a screen from the folder | `camafy.command.screen` |
| `/screen close <players>` | Closes their screen | `camafy.command.screen` |
| `/screen list` | Lists all screens and who has one open | `camafy.command.screen` |
| `/screen show <players> <json>` | Opens a screen from JSON | `camafy.command.screen.edit` |
| `/screen update <players> <element> <json>` | Changes an open screen, for example `/screen update @a gold {"value": 40}` | `camafy.command.screen.edit` |
| `/screen reload` | Reads the folder again | `camafy.command.screen.edit` |

Both permissions need operator level 2. Put an id with `#` in quotes: `/screen update @p "#1" {"text": "Hi"}`.

## Settings

| File | Option | Default | What it does |
|---|---|---|---|
| `camafy-common.toml` | `[screens] serverScreens` | `true` | Turns server screens on or off |
| `camafy-client.toml` | `[screens] linkImages` | `true` | Loads pictures from the web |
| `camafy-client.toml` | `[screens] linkImageCacheHours` | 24 | How long pictures are kept |

## Limits

| What | Limit |
|---|---|
| A screen | 256 KB, 1024 elements, 12 levels deep |
| An update | 64 KB |
| A command in an action | 256 characters |
| A web address | 512 characters |
| Text to copy | 4096 characters |

## Planned

- **Themes.** Every screen has the same look today, and a screen can only pick its `accent` color. Themes that a server or a pack defines (colors, panels, button styles) may come later. Nothing of this exists yet.

## Buttons in the trading screen

`MerchantButtons` adds buttons to the screen of villagers and wandering traders:

```java
MerchantButtons.register("mymod:sell_all", Component.literal("Sell all"), Component.literal("Sell every crop you carry"),
        (player, merchant) -> merchant instanceof Villager v && v.getVillagerData().getProfession() == VillagerProfession.FARMER,
        (player, merchant) -> sellAll(player, merchant));
```

The first function decides who sees the button. The second runs on a click. `registerAsync` lets the first one answer later. There can be up to 8 buttons.

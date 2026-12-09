# Camafy: news and patch notes

For server owners and the people who write the website: the network's news, patch notes, guides and vote list,
written once on the website and shown in the game (`news`, since 0.1.147). Nothing happens on a server until its
`[news] url` is set.

## What players get

- **`/news`**: the News screen. One tab per kind of post (News, Patch notes, Guides, Vote, or the feed's own tabs);
  a tab without posts is not shown. Each post is a card (its title, date, kind and a one-line summary, its picture as
  a small icon) that opens the post: its picture, its text with headings, lists, links and pictures, and a button to
  the post on the website. Back returns to the list.
- **`/news <tab>`** opens a tab (`/news guides`, `/news vote`), **`/patchnotes`** the patch notes,
  **`/news read <post>`** one post.
- **What's new**: the first time a player logs in after a post tagged as an update appeared, that post opens once
  (the newest, with a line saying how many more came since). It waits for a quiet moment: login protection over, no
  match or queue, no fight, no other screen or chest open. After a minute without one, or for a client that can't draw
  the screens, a chat line with a **[Read]** link is sent instead. Which updates a player has had is kept on the
  shared storage (namespace `camafy.news`, one record per player), so it happens once for the whole network. A player
  the news has never seen is only noted: new players, and every player on the day the news is set up, do not get the
  updates that were already there.
- Links in posts open through the game's own link handling: its confirmation, then the system browser, or the in-game
  browser where patch `browser_links` is on and Rinku is installed (payment and sign-in pages still go to the system
  browser).

## Setting it up

`[news]` in `config/camafy-common.toml`:

```toml
[news]
	enabled = true
	url = "https://camacraft.net/news.json"
	refreshMinutes = 15
	maxKilobytes = 2048
	maxPosts = 50
	title = "News"
	whatsNew = true
	whatsNewTags = ["patch-notes"]
	whatsNewMaxAgeDays = 30
	whatsNewDelaySeconds = 5
	whatsNewWaitSeconds = 60
```

- The server fetches the feed itself, never the players, on a thread of its own, every `refreshMinutes`. Each fetch
  is a conditional request (`If-None-Match`, `If-Modified-Since`): an unchanged file is answered "not modified" and
  costs a few bytes. A failed fetch is tried again after 1, 2, 4 ... minutes, up to `refreshMinutes`.
- The last good copy is kept in `camafy/cache/news/` (next to the server's `config` folder). A server that starts
  while the site is down shows that copy; a site that sends an error, a web page instead of the feed, or something
  too large changes nothing.
- `/news` and `/patchnotes` exist only while `url` is set (setting it on a running server adds them within a second).
- Each server of a network fetches for itself; with a static file that is a few requests an hour. The players'
  "what's new" records are shared through the storage.
- Switches: `enabled`, `-Dcamafy.news=false` (off for a run), `-Dcamafy.newsUrl=<url>` (stands in for `url`).
  Tests only: `-Dcamafy.newsAllowFile=true` lets `url` be a `file:` address.

| Command | Permission | |
|---|---|---|
| `/news`, `/news <tab>`, `/news read <post>`, `/patchnotes` | `camafy.command.news` (everyone) | The screens. |
| `/news refresh` | `camafy.command.news.admin` (level 2) | Fetch now and say what came of it. |
| `/news status` | same | The address, the posts and tabs held, the last fetch, the next, the what's new counts, the copy on disk. |
| `/news reset <players>` | same | They see the newest update again at their next login. |
| `/news whatsnew <players>` | same | The login check now, as if they had just logged in. |

## What to put on the website

Any one of these, at the address in `url`.

### A `news.json` (the simplest)

One file, edited by hand or written by the site. It is a [JSON Feed 1.1](https://www.jsonfeed.org/version/1.1/)
(any reader of JSON Feeds can read it too), with the post text as markdown:

```json
{
  "version": "https://jsonfeed.org/version/1.1",
  "title": "CamaCraft news",
  "home_page_url": "https://camacraft.net/",
  "items": [
    {
      "id": "2026-12-07-winter-update",
      "title": "The winter update",
      "date_published": "2026-12-07T18:00:00Z",
      "tags": ["patch-notes"],
      "image": {"url": "https://camacraft.net/news/winter-update.png", "width": 1280, "height": 720},
      "url": "https://camacraft.net/news/winter-update",
      "summary": "Seasons on every server, new shops at spawn and a faster hub.",
      "content_markdown": "## What changed\n- **Seasons** now run on every server.\n- New shops at spawn: see the [shop guide](https://camacraft.net/guides/shops).\n\n![The new spawn](https://camacraft.net/news/spawn.png \"1280x720\")\n\n## Fixes\n1. Lightning is no longer drawn dark."
    },
    {
      "id": "2026-12-01-welcome",
      "title": "The website is back",
      "date_published": "2026-12-01",
      "tags": ["news"],
      "body_url": "posts/2026-12-01-welcome.md"
    },
    {
      "id": "guide-getting-started",
      "title": "Getting started",
      "tags": ["guide"],
      "pinned": true,
      "content_markdown": "# Your first day\nPick a kit at spawn, then find your own land."
    },
    {
      "id": "vote-sites",
      "title": "Vote for us",
      "tags": ["vote"],
      "summary": "Vote every day for 50 CraftCoins.",
      "content_markdown": "- [Minecraft Server List](https://minecraft-server-list.com/)\n- [Planet Minecraft](https://www.planetminecraft.com/)"
    }
  ]
}
```

| Field | | |
|---|---|---|
| `id` | needed | Never changes, even when the post is edited: the "what's new" records name posts by it. Any text; a date and a word is easy. |
| `title` | needed | |
| `date_published` | | `2026-12-07`, or a time `2026-12-07T18:00:00Z`. Newest first; posts without a date come last. |
| `tags` | | `patch-notes`, `news`, `guide`, `vote`, or any word. Case and spaces don't matter; `update`, `updates`, `changelog` count as `patch-notes`, `guides` and `wiki` as `guide`. |
| `content_markdown` | | The text (also `markdown`, `body` or `content_text`; `content_html` is turned into markdown). |
| `body_url` | | Instead of the text, a markdown file beside the feed (a relative address is read from the feed's folder). Front matter (`---` lines at the top) is skipped. Fetched when the feed changes, and at most hourly otherwise. |
| `summary` | | The line under the title in the list; without one, the first line of the text. |
| `image` | | The post's picture: an address, or `{"url", "width", "height"}` (the size keeps its shape on the screen). |
| `url` | | The post on the website (the "On the website" button). |
| `pinned` | | `true`: first in its tabs. |

At the top, `title` names the News screen and `home_page_url` is its Website button. `"tabs"` (optional) replaces the
four default tabs: `[{"id": "news", "label": "News", "tags": ["*"], "exclude": ["guide", "vote", "page"]},
{"id": "events", "label": "Events", "tags": ["event"]}]` (at most 8; a post shows in every tab it fits; `*` is every
post). Addresses may be relative to the feed.

**Markdown that works:** `#`, `##`, `###` headings; `**bold**`, `*italic*`, `__underline__`, `~~struck~~`,
`` `code` ``; `- ` bullets (two spaces deeper per level), `1. ` numbered lines, `> ` quotes, `---` a rule;
`[links](https://...)`; a picture alone on its line, `![what it shows](https://.../picture.png)`, optionally with its
size as `![..](https://... "1280x720")`; colour tags `<gold>...</gold>`, `<#FF8800>...</#FF8800>`. One line is one
line on the screen: write a paragraph on one line and leave a blank line between paragraphs. `&` and `§` are shown as
written (no colour codes).

**Pictures:** PNG or JPEG, `https://` only, at most 2 MB and 1024 pixels a side (each player's game fetches them,
so host them where you trust). Wide pictures look best (16:9). The post's own picture is drawn across the
screen's column, at most 96 GUI pixels tall; a picture in the text at most at the size its hint gives, and at most 120
tall, so the first lines of a post show under its picture on a small screen.

### An RSS or Atom feed

What a blog or a site generator (WordPress, Ghost, Hugo, Jekyll) makes by itself. Categories are the tags (a category
"Updates" or "Patch notes" is an update), `content:encoded` or `description` (RSS) and `content` (Atom) the text,
turned from HTML into the screens' markdown (paragraphs, headings, bold and italic, links, pictures, lists, quotes),
an enclosure or `media:thumbnail` the picture.

### The web server

A static file is enough. For the "not modified" answers the server should send `ETag` or `Last-Modified` (nginx does
for static files). A missing file should answer 404.

## For mods

`news.News`: `active()`, `loaded()`, `posts()`, `posts(tab)`, `tabs()`, `post(keyOrId)`, `open(player, tab)`,
`openPost(player, post)`, `refresh(server)`, `listen(listener)` (a new copy of the feed, on the server thread),
`lastResult()`, `lastError()`. A post is a `NewsPost` (`id`, `key`, `title`, `date`, `tags`, `summary`, `body`,
`image`, `url`, `pinned`). The screens are Camafy's server screens (`camafy.news`, `camafy.news.post`,
`camafy.news.whats_new`): a hub menu opens the news with a button that runs `/news`.

## Testing

Pack harness `news_feed` (`DOCS\testing\HARNESS_SCENARIOS.md`): a feed served on 127.0.0.1, the screens at the
owner's GUI sizes, the "what's new" screen once, the copy kept with the site down.

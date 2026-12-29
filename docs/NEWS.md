# News

Show news, patch notes and guides from your website in the game. You write a post once on the website. Players read it with `/news`.

## Setup

1. Put a news file on your website. The format is below. The RSS or Atom feed of a blog also works.
2. Set its address in `config/camafy-common.toml` on the server:

```toml
[news]
	url = "https://example.com/news.json"
```

The server loads the file every 15 minutes. If the website is down, it shows the last copy.

| Option | What it does | Default |
|---|---|---|
| `url` | Address of the news file. Empty turns the news off | empty |
| `refreshMinutes` | Minutes between two checks | 15 |
| `maxPosts` | How many posts to show | 50 |
| `title` | Title of the news screen | `News` |
| `whatsNew` | Opens a new update once for each player after they log in | `true` |
| `whatsNewTags` | Tags that count as an update | `patch-notes` |
| `whatsNewMaxAgeDays` | Older updates don't open by themselves | 30 |

New players don't get updates from before their first visit. In a network each player sees an update only once, on whichever server they join first.

## Commands

| Command | What it does | Level | Permission |
|---|---|---|---|
| `/news [<tab>]`, `/news read <post>` | Opens the news, a tab or a post | 0 | `camafy.command.news` |
| `/patchnotes` | Opens the patch notes | 0 | `camafy.command.news` |
| `/news refresh` | Loads the file now | 2 | `camafy.command.news.admin` |
| `/news status` | Shows the last check and any error | 2 | `camafy.command.news.admin` |
| `/news reset <players>` | Shows them the newest update again at the next login | 2 | `camafy.command.news.admin` |
| `/news whatsnew <players>` | Checks for a new update now, as at a login | 2 | `camafy.command.news.admin` |

## The news file

It is a [JSON Feed](https://www.jsonfeed.org/version/1.1/) with Markdown text:

```json
{
  "version": "https://jsonfeed.org/version/1.1",
  "title": "Our news",
  "home_page_url": "https://example.com/",
  "items": [
    {
      "id": "2026-12-07-winter-update",
      "title": "The winter update",
      "date_published": "2026-12-07",
      "tags": ["patch-notes"],
      "image": {"url": "https://example.com/winter.png", "width": 1280, "height": 720},
      "url": "https://example.com/winter-update",
      "summary": "Seasons on every server and new shops at spawn.",
      "content_markdown": "## What changed\n- **Seasons** on every server.\n- New shops at spawn."
    },
    {
      "id": "guide-getting-started",
      "title": "Getting started",
      "tags": ["guide"],
      "pinned": true,
      "body_url": "posts/getting-started.md"
    }
  ]
}
```

| Field | What it is |
|---|---|
| `id` | Required. Never change it, or players see the update again |
| `title` | Required |
| `date_published` | A date, or a date with time such as `2026-12-07T18:00:00Z`. The newest post comes first |
| `tags` | `news`, `patch-notes`, `guide`, `vote` or your own |
| `content_markdown` | The text |
| `body_url` | A Markdown file with the text, instead of `content_markdown` |
| `summary` | The line below the title in the list |
| `image` | A picture above the text |
| `url` | The post on your website. It gets a button |
| `pinned` | `true` keeps the post at the top |

Addresses can be relative to the news file.

There are four tabs: News, Patch notes, Guides and Vote. Empty tabs are hidden. To use your own tabs, add a list next to `items`. `*` means every post:

```json
"tabs": [
  {"id": "news", "label": "News", "tags": ["*"], "exclude": ["event"]},
  {"id": "events", "label": "Events", "tags": ["event"]}
]
```

### Text and pictures

- Headings, bold, italic, underline, strikethrough, code, links, lists, quotes and lines (`---`) work as in Markdown.
- Colors: `<gold>text</gold>` or `<#FF8800>text</#FF8800>`.
- Write each paragraph on one line, with an empty line between paragraphs.
- Put a picture on a separate line: `![Spawn](https://example.com/spawn.png "1280x720")`. The size at the end is optional.
- Pictures must be PNG or JPEG on an `https` address, up to 2 MB and 1024 pixels on each side. Every player's game loads them from there.

### RSS and Atom

Categories become tags. The HTML text of a post is converted. An attached picture is shown above it.

## For mods

`News.open(player, tab)` and `News.openPost(player, post)` open the screens. `News.posts()` lists the posts. `News.listen` calls you when the news changed.

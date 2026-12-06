# Voxel

The website for the Voxel Minecraft server (Paper 26.3, seed `2344567094`): a homepage with news, a map
preview and live stats, the full world map, and a page for every player. It is a static site served by
GitHub Pages from `docs/`, with no backend. The map is drawn from the server's own world files every night, and
the stats come from the server's own logs.

## The pages

| Page    | File                               | What it is                                                                                                                                                                                                                                 |
| ------- | ---------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| Home    | `docs/index.html`                  | News (a big achievement, a new shop, or a countdown to an event), a small map preview, the stats overview (with the advancement race graph), and who knows who (friends chart from `data/friends.json`, with a real or player name switch) |
| Map     | `docs/map/index.html`              | The full pannable, zoomable world map with borders, shops and search. Read-only                                                                                                                                                            |
| Players | `docs/players/index.html`          | Everyone, with face, badges and when they were last on. Sort by playtime, advancements, deaths or badges; filter by name, badge or advancement. Every choice is in the address (`players/?sort=adv&badge=road_runner&adv=Free`)            |
| Shops   | `docs/shops/index.html`            | Every shop with its own icon, owners and what it sells for how much. Search by item (`shops/?q=planks`, `shops/#log-inn`)                                                                                                                  |
| Player  | `docs/player/index.html?name=Name` | One player: stats, when they play, who they play with, their base and shop, latest achievements                                                                                                                                            |
| Editor  | `docs/editor.html`                 | Your private tool for drawing borders, placing shops and assigning owners. Not linked from the site                                                                                                                                        |
| News    | `docs/news/index.html`             | Villager News: every edition of the news show, each playable at `news/<slug>/`. Written in `docs/news/editor/` (below), which isn't linked from the site                                                                                   |

`generate.sh` (further down) is the original one-off PNG renderer of the seed, kept for reference.

## Run it locally

```bash
./serve.sh
```

Open http://localhost:8000/ for the site and http://localhost:8000/editor.html for the editor. It has to be served
over `http://`: the pages `fetch()` their data files, which a `file://` page cannot do.

## Look and feel

The design follows the Voxel brand guide: an autumn palette on warm paper, Fraunces for headlines and Figtree for
everything else, square corners with one leaf corner on buttons and feature cards, bold outlines instead of shadows,
and a pattern built from the logo's grid. It is mobile first (the base CSS is the phone layout; wider screens add to it)
and follows the visitor's light or dark setting.

- `docs/assets/brand.css`: the brand tokens (copied from the guide's `tokens.json`) and the base components: button, card, tag, face.
- `docs/assets/site.css`: page frame, shared pieces, then one section per page (home, players, shops) and the charts. A contents list at the top says where.
- `docs/assets/map.css`: the map's controls and labels in the same terms.
- `docs/assets/editor.css`: the editor's panels and buttons.
- **All styling lives in these four files; pages and scripts carry no inline `style` and no inline `<script>`.** Fonts, sizes, colours,
  spacing and line weights are CSS, and the scripts only pick class names. Data-driven sizes are SVG attributes: bars and the hour chart
  are drawn by `bar()` and `columns()` in `docs/js/ui.js`, and their colours are classes (`bar__fill`, `tbar__seg--afk`). Chart lines and
  pattern fills are named classes too (`race-line--0`, `pat-fill--teal`, and so on). To change how something looks, change its class in
  the CSS and it changes everywhere.
- `docs/assets/logo-mark-small.png` and `logo-mark-reversed-small.png`: the mark cropped to its outline, at 88px for the header (a browser downloads only the one that fits its light or dark mode). `logo-mark.png` (256px) is the image for link previews. The guide says never to put the mark on a brand fill, so it only ever sits on paper.
- `docs/assets/icons/`: the diamond used for prices (Minecraft's own 26.3 texture, from misode/mcmeta). `icons/nav/` holds the menu icons: 8x8 pixel art in the style of the game's village map marker, which is the Home icon itself. The other four (the filled map, Steve, a diamond, the book and quill for the editor) are drawn by `tools/draw_nav_icons.py`; change a grid there and run it to redraw them. All are shown at a whole multiple so the pixels stay square.
- `docs/js/pattern.js` draws the hero frieze from the four building blocks (square, quarter disc, leaf, corner cut).
- Player heads are shown square (to keep the pixel grid) with `image-rendering: pixelated`. The guide lists round corners for avatars, but square heads suit Minecraft's grid; change `.face` in `brand.css` if you prefer round.

## How the code is laid out

Plain HTML, CSS and ES modules. There is no build step and no framework; Leaflet is the only library (from a CDN).

| File                                                                                 | Job                                                                                                                                                                                      |
| ------------------------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `docs/js/ui.js`                                                                      | Site paths (works from any base URL), DOM and SVG helpers, `getJSON`, bars, player faces, number and time formatting                                                                     |
| `docs/js/widgets.js`                                                                 | Pieces the pages share: the row of chips (tabs or a filter), the stat tile and the hour chart                                                                                            |
| `docs/js/data.js`                                                                    | Loads `data/stats.json`, the stats summary (see Data files)                                                                                                                              |
| `docs/js/map-core.js`                                                                | The world map: the explored-world tiles, spawn pin and map buttons (`createBaseMap`), plus borders and shops (`createWorldMap`). Shared by the home preview, the Map page and the editor |
| `docs/js/nav.js`                                                                     | The menu: on a phone it folds out from the menu button, one row per page with its icon and name; from 768px the menu sits in the header, icons with names                                |
| `docs/js/map-search.js`                                                              | The search box over a full-screen map, used by the Map page and the editor                                                                                                               |
| `docs/js/shops-core.js`                                                              | Items, prices and the item search behind the Shops page and map search                                                                                                                   |
| `docs/js/badges-core.js`                                                             | The badge tiers, a badge's pixel icon and loading `data/badges.json`, shared by the Badges and Players pages                                                                             |
| `docs/js/race.js`, `pattern.js`                                                      | The advancement race chart and the brand pattern                                                                                                                                         |
| `docs/js/home.js`, `map-page.js`, `players.js`, `player.js`, `shops.js`, `editor.js` | One per page                                                                                                                                                                             |

**The header** (skip link, logo and menu) is the same on every page and is written in one place,
`tools/sync_header.py`. Change the menu there and run it; it rewrites the header in every page.
The menu has four entries: Home, Map, Players and News. Map and Players hold two pages each, switched by a row of tabs
under the header (`SECTIONS`): Map and Shops, Players and Badges. A player page sits under Players without a tab of its own.

**Tokens.** Colours, spacing (`--space-*`) and type sizes (`--text-*`, in rem so they follow the reader's font size) are
custom properties at the top of `docs/assets/brand.css`; the other stylesheets use those instead of raw values.

Code style: `.prettierrc.json` (JavaScript, CSS, HTML), `ruff.toml` (Python) and `.editorconfig`. Run `npx prettier --write docs` and
`ruff format tools && ruff check tools` before committing.

**Versions in links.** Every link to a stylesheet, script or image carries a version (`site.css?v=1a2b3c4d`), a hash of the
file. GitHub Pages lets browsers keep files for 10 minutes; without versions a browser can mix a new page with an old
stylesheet or icon. After changing anything in `docs/` (and after formatting), run `python3 tools/stamp_versions.py`.
It only touches links whose file changed. Run prettier and the stamp twice: a version can make a line long enough for prettier to wrap it.

## Data files

| File                                                                   | Written by                | Holds                                                                                                                                                                                                                                                                                                                                                             |
| ---------------------------------------------------------------------- | ------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `docs/data/voxel-sessions.csv`, `voxel-hourly.csv`, `voxel-events.csv` | `tools/build_stats.py`    | Play sessions, minutes per hour, and deaths, advancements and chat counts (never message text)                                                                                                                                                                                                                                                                    |
| `docs/data/badges.json`                                                | `tools/build_badges.py`   | The Badges page: every VoxelBadges badge with its tier requirements, and who holds which tier (from `plugins/VoxelBadges` on the server)                                                                                                                                                                                                                          |
| `docs/data/meta.json`                                                  | `tools/build_stats.py`    | When the data was last built, shown as "Updated X ago"                                                                                                                                                                                                                                                                                                            |
| `docs/data/stats.json`                                                 | `tools/compute_stats.mjs` | Every number the site shows, worked out from the CSVs above (about 30 KB). The site only downloads this file, never the CSVs. After editing `adjust.json`, run `node tools/compute_stats.mjs`                                                                                                                                                                     |
| `docs/data/players.json` and `docs/faces/*.png`                        | `tools/fetch_faces.py`    | The roster (name and UUID) and each player's head                                                                                                                                                                                                                                                                                                                 |
| `docs/data/adjust.json`                                                | by hand                   | Minutes taken off a player's played time: `afkMinutes` (light teal) and `adminMinutes` (yellow). Only the player's own page shows the split; elsewhere the time is active time                                                                                                                                                                                    |
| `docs/borders.json`                                                    | the editor                | Borders: `points`, `label`, `color`, `hideLabel`, and `owners` (Minecraft names)                                                                                                                                                                                                                                                                                  |
| `docs/markers.json`                                                    | by hand                   | Single points on the map, like the Stronghold: `label`, `x`, `z` and `icon` (an 8x8 pixel icon in `MARKER_ICONS`, `docs/js/map-core.js`). Shown as just their icon at every zoom, like the spawn pin; the name is for the map search                                                                                                                              |
| `docs/shops.json`                                                      | the editor                | Shops: `x`, `z`, `points`, `label`, `owners` (Minecraft names; older files have one `owner`, which still works), `added` (when it was placed), `icon` (a 16x16 PNG as a `data:` URL) and `products`                                                                                                                                                               |
| `docs/data/items.json`                                                 | `tools/build_items.py`    | Every Minecraft 26.3 item with its English name and recipes, and every enchantment, for the item pickers and item search                                                                                                                                                                                                                                          |
| `docs/data/friends.json`                                               | by hand                   | Who knows who: `people` (real `name`, `label` shown as the player name, `mc` for the face and playtime, `via`: who brought them in, `me` is the centre), `groups` (`withMe` puts the centre in it, `outline` draws a dashed line) and `rels` (`couple`, `married`, `siblings`). Drawn by `docs/js/friends-core.js`, shown on the homepage by `docs/js/friends.js` |
| `docs/news.json`                                                       | by hand                   | Extra news items, mainly events with a countdown (below)                                                                                                                                                                                                                                                                                                          |

## Shops, products and item search

Each shop can have its own **icon**: 16x16 pixel art, drawn at 2x or 3x so the pixels stay square. It shows wherever shops are
listed (the Shops page, search results, homepage news, player pages), never on the map itself, where shops are their outlines.
A shop without one gets the general shop icon. In the editor, click a shop and use **Upload PNG** (or drop the file on the square).
16x16 is stored as is; a bigger square image that is a multiple of 16 (32, 64...) is scaled down pixel for pixel.

**Products** are Minecraft items, picked from the game's own list: the item, how many, and optionally a price (an amount and
what it is paid in, Diamond unless you pick another item). In `shops.json` a line is
`{ "item": "oak_log", "amount": 64, "price": 2, "priceItem": "diamond" }`. No price shows as "Ask".

**Groups.** A product line can have a `group` (the editor's Group field, like "Logs"). Lines in the same group with the same amount show on the Shops page as one row, "32× Logs · 10 kinds", which opens to list every kind. Their prices may differ: the row then shows the range ("Enchanted books · 4 kinds, 3–5 diamonds") and opening it lists each kind with its own price. Search still finds each kind on its own, and names the group when several of its kinds match.

**Kinds of lines.** Each line in a shop is one of three kinds, picked per line in the editor:

- **Item**: a Minecraft item, `{ "item": "oak_log", "amount": 32, "price": 1, "priceItem": "diamond" }`. An enchanted book
  names its enchantment, and optionally the level: `{ "item": "enchanted_book", "enchant": "mending", "price": 5 }` shows as
  "Enchanted Book: Mending". In the editor, type the enchantment ("Mending", "Efficiency V" or "Efficiency 5") or pick
  "Enchanted Book: …" from the list. The enchantments and their highest levels come from the game's data (`enchants` in
  `docs/data/items.json`). Search finds a book by its enchantment ("mending").
- **Other**: something for sale that isn't an item, like a Happy Ghast, `{ "name": "Happy Ghast", "amount": 1, "price": 4 }`.
- **Service**: free text, like `{ "service": "Delivery" }`.

What a shop is follows from its lines: only items or other products makes it a **Shop**, only services a **Service**, and both a
**Shop & service** (The Flying Dutchman). The Shops page filter shows a mixed shop under both Shops and Services, and search
matches the text of other products and services.

**Search** (Map page and Shops page) finds shops by name and by what they sell, and it knows recipes: someone looking for
oak planks finds the shop that sells oak logs ("Sells Oak Log, which crafts into Oak Planks"), and sticks find it too, one step
further. It follows crafting, furnaces, the stonecutter and smithing, from the game's own recipe files. The ranking: the shop's
name, then selling the item itself, then a part of it, then a part of a part. The code is `findShops` in `docs/js/shops-core.js`.

The item data is `docs/data/items.json`, built from the official 26.3 game data (as extracted by
[misode/mcmeta](https://github.com/misode/mcmeta)). After a Minecraft update, rebuild it with the new version and commit:

```bash
python3 tools/build_items.py 26.4
```

## Advancement points

Advancements are scored the way the server's advancement datapack scores them, by kind: a task is worth 1 point, a goal 3, a challenge 5,
and "How Did We Get Here?" 10. Each advancement counts once per player. The log says which kind each one is, and the site adds the
points up for the homepage leaderboard (the Advancements tab) and the Advancements card on each player page. The numbers live in one place,
`ADV_POINTS` and `POINTS_BY_NAME` at the top of `tools/compute_stats.mjs`; add a name to `POINTS_BY_NAME` to give any single advancement its own value.

With the Advancements tab open, the homepage also draws the **advancement race**: each of the top five players' running point total, one step per advancement, from launch to the latest data. The five lines differ in colour and pattern, with a legend underneath. Each player page has the same graph in its Advancements card: that player's line is the bold rust one, drawn against the four leaders (the chart code is `docs/js/race.js`).

## News

The homepage news section needs no upkeep. It builds itself from the data:

- **Achievements.** The latest challenges and goals (the advancements the game itself calls big), from the last 30 days.
- **New shops.** Any shop in `shops.json` with an `added` date from the last 21 days. The editor stamps `added` when you place a shop.
- **Your own items,** in `docs/news.json`:

```json
{
  "items": [
    {
      "type": "event",
      "title": "Harvest hunt",
      "body": "Find the hidden pumpkins before sunset.",
      "at": "2026-11-01T19:00:00+01:00",
      "pin": true
    },
    { "type": "note", "title": "Server back up", "body": "We moved to a faster host.", "date": "2026-10-20" }
  ]
}
```

An `event` shows a live countdown to `at` (write it with a UTC offset, or `Z`). The featured card is the first item with `"pin": true`, otherwise the
nearest upcoming event, otherwise the newest item. An event disappears a day after it starts. Other `type` values: `note`, `achievement`, `shop`.

## Villager News

The weekly news show lives at `/news/` (in the site menu): the newest edition big, older ones below. Every edition has its own link,
`/news/<slug>/`, that plays it full screen like a slide show (arrow keys, click or swipe; `#slide-3` opens page 3;
Discord shows the title and summary as a preview). `/villager-news/` sends people to the first edition.

**Writing an edition** happens in the news editor at `/news/editor/` (not linked anywhere on the site and kept out of search engines: share the link with whoever writes the paper):

- **Pages:** add one from a layout (cover, breaking news, event, two shops, list with icons, rules, new arrival,
  photo, weather, sign-off, blank), duplicate, delete, or drag the thumbnails to reorder. _Save as template_ keeps
  a page as your own layout (in that browser).
- **On a page:** the sign text, the villager (pick one, mirror, resize, drag it on the slide, scroll on it to resize, or upload or
  drop your own picture of any size: see-through edges are cropped off and it lands in the corner at villager size), slide or fade in, news bar on or off, and the content blocks: headline, paragraph, big line, columns,
  callout, icon list, rules list and image. Icons come straight from the site's shops and badges, or upload one.
  Text takes `**bold**`, `*italic*` and the 16 Minecraft colours (`{gold}…{/}`, or select text and press the A button);
  a whole block can get a colour too. Click anything on the slide to edit it; a page that is too full turns red.
- **Edition tab:** title, edition name (the cover badge), date, link name and a summary. **News bar tab:** the
  label and the headlines, one per line.
- Work is kept as a draft in the browser, with undo (Ctrl+Z). **Play** shows the draft full screen.

**Publishing:** _Publish_ downloads `<slug>.json`. Upload it to `docs/news/editions/` (on GitHub: Add file, Upload
files). The _Build news_ workflow (`.github/workflows/news.yml`) then runs `tools/build_news.py`, which writes the
edition's page and `docs/news/editions.json`, and commits that; a minute later it is live. Replacing a file updates
the edition; deleting it removes its page. Run `python3 tools/build_news.py && python3 tools/stamp_versions.py`
yourself to do the same locally. Images uploaded in the editor are stored inside the JSON, scaled down.

The slides are drawn in the browser from the JSON (`docs/news/assets/news.js`, shared by the viewer, the archive
and the editor). The villager pictures, the quartz wall, the font and the intro jingle are in `docs/news/assets/`.
To offer another villager, add its PNG to `docs/news/assets/villagers/` and a line to `VILLAGERS` in `news.js`.

## Live stats

`.github/workflows/stats.yml` keeps the stats current without a server of your own. Every 15 minutes or so it downloads the server's
`logs/` folder over SFTP, runs `tools/build_stats.py` and `tools/fetch_faces.py`, and commits the new `docs/data` and
`docs/faces`; GitHub Pages then republishes. GitHub starts scheduled jobs a few minutes late and sometimes skips one, so
"live" means within the hour. The page shows "Updated X min ago" and re-reads the data every five minutes while it is open.

Set it up once:

1. In the Logic Servers panel open your server, then **Settings, SFTP Details**. Note the address, port and username. For least privilege, create a **subuser** on the server who can only read files, and use that account's password.
2. In the GitHub repo open **Settings, Secrets and variables, Actions** and add these repository secrets: `SFTP_HOST`, `SFTP_USER`, `SFTP_PASSWORD`. Optional: `SFTP_PORT` (default 2022), `SFTP_LOG_DIR` (default `logs`), `SFTP_KEY` (a private key, instead of the password), and `SFTP_HOST_FINGERPRINT`. The server's host key is already pinned in the workflows; if the server ever gets a new key, the job stops with "Host key mismatch" and prints the new value, which you then put in the workflows or in that secret.
3. Open the **Actions** tab, choose **Update stats**, and press **Run workflow**. Until the secrets exist the job does nothing and says so.

Things worth knowing:

- Keep the server's old `logs/*.log.gz` files. The script rebuilds from the whole history every run, so deleted logs would drop out of the stats.
- Raw logs are never committed (they contain chat). Only the derived CSVs are.
- It makes roughly 24 small commits a day, because `meta.json` changes every run.
- Days before `2026-10-01` were testing and are ignored (`LAUNCH` in `tools/compute_stats.mjs`). Mathi_Craft's time counts in full, as it did on the original dashboard.
- You can always run it by hand: `python3 tools/build_stats.py path/to/logs docs/data && node tools/compute_stats.mjs && python3 tools/fetch_faces.py docs/data docs/faces`, then commit.

## AFK time

The playtime datapack keeps two lifetime counters per player (active and AFK seconds). Every run, `tools/sync_logs.py` downloads the world's
`scoreboard.dat` (`SFTP_SCOREBOARD` if it is not at `world/data/minecraft/scoreboard.dat`) and `tools/read_scoreboard.py` writes
`docs/data/afk.json` (latest numbers) and `docs/data/afk-history.csv` (a row whenever someone's numbers change). The site subtracts AFK time from
played time, shows it as the light-teal part of "Time online" on the player page, and leaves it out of a session's length for the Marathon label.
`docs/data/adjust.json` holds hand-entered AFK/admin minutes for the time before the datapack.

`tools/push_playtimeboard.py` writes the same AFK minutes into PlaytimeBoard's `adjust-minutes` list on the server (SFTP, `SFTP_PLAYTIMEBOARD` if the
config is elsewhere; only that block is touched, and the old file is kept as `config.yml.voxel-bak`). The plugin reads its config only on
`/playtimeboard reload`, so add a panel schedule (Schedules, new, every hour at minute 55, task "Send command": `playtimeboard reload`).

## Players, faces and places

A player page shows their base and shop when the map data says who owns them. In the editor, click a border and add its
**Owners** (the Minecraft names, picked from the roster; a couple can share one), or click a shop and set its **Owner**.
Export `borders.json` and `shops.json` and commit them as usual. A new player appears on the site automatically at the next stats
update, with a letter tile until their head has been fetched.

## The explored world (real map tiles)

The map shows the real, built world, drawn from the server's region files, not the seed. Everything
that has been explored is on the map; builds are readable close to where people live.

**It updates itself every night.** The `Update map` GitHub Action (`.github/workflows/map.yml`) runs at
04:17 Dutch time. Over the same SFTP connection as the stats it lists the Overworld's region files on the
server, in **`world/dimensions/minecraft/overworld/region/`** (707 regions, about 4.7 GB, in October 2026), and
downloads only the region files whose size or time changed since the last render
(`tools/world/sync_world.py`), redraws those, and commits the tiles that changed. A skipped night is caught
up the next time, because it compares with the last render, not with the clock. The render cache (every
region's drawing) is kept between runs with GitHub's Actions cache; the first run, or one after the cache
expired (7 days without a run), downloads and draws the whole world once. Run it by hand from the Actions
tab; tick "Download and redraw every region" to start over. If fewer than 95% of the regions can be drawn,
it stops and leaves the map as it was. That folder is set in `map.yml` (`SFTP_REGION_DIR`); if the server
ever moves the world, change it there or set a secret with the same name, which wins.

To render by hand from a world backup (the `.tar` from the panel) instead:

```
python3 tools/world/render_world.py ~/Downloads/archive-….tar
```

It reads the regions straight out of the tar (nothing is unpacked), draws a top-down view with shading,
biome tints and water depth, and writes `docs/tiles/` (WebP tiles plus `manifest.json`). Commit the
tiles and push. Only changed regions are redone; the cache lives in `~/.cache/voxel-world`.

- Full detail (1 and 2 blocks per pixel) is drawn around every border, shop and the spawn, `--margin`
  blocks beyond them (default 768). The rest of the explored world is drawn from 4 blocks per pixel and
  out, and the map scales those tiles up when you zoom in. `--detail all` renders everything at full
  detail (about six times the size, roughly 125 MB).
- Block colours are in `tools/world/colors.json` (see `tools/world/NOTICE.md` for where they come from).
  Blocks it doesn't know are drawn grey and listed at the end of the run.
- Each update commits only the tiles that changed (a night without building makes no commit), but tiles that do change add to the repo's history over time.

## The map

**Two worlds.** The menu at the top left switches between the Overworld and The End (`map/?dim=end`). The End is drawn
from `world/dimensions/minecraft/the_end/region/` into `docs/tiles-end/`, once a week (Monday night) by the
`Update End map` action (`.github/workflows/end-map.yml`), at full detail since it is small. Borders, shops and markers
are Overworld only. The End shows a small elytra icon at every End ship whose elytra is gone: the same action reads the item
frames from the End's `entities/` folder (`tools/world/end_ships.py` → `docs/data/end-ships.json`). Searching from the End opens the result on the Overworld map. The worlds are listed in `DIMENSIONS`
(`docs/js/map-core.js`).

Drag, scroll, pinch or double-tap to zoom smoothly (`zoomSnap: 0`). The Map page has search, a spawn button, zoom buttons and a readout of the
position (under the cursor on a desktop, at the centre on a phone). The item list and roster behind search load when the search first opens. Search finds borders, shops and players. Deep links:
`map/?find=Shopping%20District` jumps to a border or shop, and `map/?x=-700&z=38&zoom=12` centres on a point (the player pages use this).

Shop icons only appear once you have zoomed in past `SHOP_MAX_BPP = 3` blocks per pixel (`docs/js/map-core.js`); zoomed further out they would
only be fixed-size clutter on top of much larger areas. A border with **Show label on map** turned off keeps its name (still searchable) but
drops both the label and the fill, leaving just the outline, so it can mark an area without covering what is inside it, like the Shopping
District around its shops. The seed and spawn point are in `docs/js/ui.js` (`SEED`, `SPAWN`).

### The editor

`docs/editor.html` is the one place to change borders and shops. The map under it is the real explored world, so you can trace borders around builds. **Draw border** places corners on whole blocks, with straight
horizontal and vertical lines only (each corner keeps the previous corner's x or z; the shape is closed with one extra corner if needed). Double-click,
Enter, clicking the first corner or **Finish shape** ends it; Escape or **Undo point** steps back). Finishing a border opens a small editor for its name, colour, label
visibility and owners; clicking a border later reopens it. **Draw shop outline** works the same way, over the shop's building: the outline (orange with a dark edge) leaves the build visible
underneath, and finishing it asks for a name and owners (a shop can have several, like a border). Ticking **Spoiler wall** in a shop's editor fills its outline solid black (`"spoiler": true`), so what is behind it can't be seen. Such a shop counts as still being built: it stays on the map and on its owners' pages, but is left off the Shops page and the homepage news until the wall comes down. Shops in `shops.json` that are only a point (`x`, `z`) keep their small icon until you redraw
them; an outline is stored as `points`, with `x`, `z` set to its middle. The two drawing tools switch each other off. The tools are a strip of icon buttons on the left (hover one for its name, or press **?**);
**Clear all borders** (the bin) needs a second click within three seconds to confirm. There is no "clear all shops": delete shops one by one.
A shop's editor also holds its icon and products (see Shops, products and item search).

While you work, the editor autosaves to your browser's `localStorage` as a backup; that never reaches the site. The real files are
`docs/borders.json` and `docs/shops.json`: press **Export borders.json** or **Export shops.json** (the border and shop icons with a download arrow), replace the file in `docs/` with the download,
and commit. There is no backend, so a visitor who finds `editor.html` can draw in their own browser but cannot change what anyone else sees.

## Static image (`generate.sh`)

```bash
./generate.sh <seed> [radius_in_blocks]
```

Builds the `seedmap` C tool (first run only), generates a biome map centered
on the world spawn, converts it to PNG, and writes a self-contained HTML
viewer to `output/seed_<seed>.html`. Open that file directly in a browser —
drag to pan, scroll to zoom _within the generated image_, and the
legend/spawn marker are baked in from the generation run. Re-running for a
different seed or radius doesn't touch any other seed's output.

## Resource pack (custom textures)

The server's resource pack lives in `resourcepack/` and is served to players from GitHub Pages, so the Minecraft
server itself does no work for it: it only sends players the link, and each game downloads the pack from GitHub once.

- `resourcepack/` is the pack itself, laid out as Minecraft reads it (`pack.mcmeta`, `assets/...`).
- `tools/build_resourcepack.py` zips it to `docs/resourcepack/Voxel-pack.zip` and writes the SHA1 to
  `docs/resourcepack/sha1.txt`. The zip is deterministic, so the SHA1 only changes when the pack does.
  The workflow `.github/workflows/resourcepack.yml` runs it on every push that touches `resourcepack/`.
- On the server, `server.properties` points at the pack (restart after changing it):

  ```
  resource-pack=https://mathijsboogaert.github.io/Voxel/resourcepack/Voxel-pack.zip
  require-resource-pack=false
  ```

  There is deliberately no `resource-pack-sha1`: without it the game downloads the pack again on every join (a few
  KB, from GitHub), so a pushed change reaches players on their next join with nothing to change on the server.
  `sha1.txt` is there in case you ever want to pin a version instead.

Custom textures only apply to items tagged for them, so normal items stay vanilla, and players without the pack
see the normal item with its custom name. The pattern, using the pepernoten as the example:

1. Texture: `assets/voxel/textures/item/pepernoot.png` (16x16).
2. Model: `assets/voxel/models/item/pepernoot.json` (`item/generated` with that texture).
3. The vanilla item's definition, `assets/minecraft/items/cookie.json`, picks the model by the item's
   `custom_model_data` string (`pepernoot`) and falls back to the normal cookie. A new texture for a cookie is
   one more case there; a texture for another item gets its own `assets/minecraft/items/<item>.json` like it.
4. In game, while holding the items:

   ```
   /item modify entity @s weapon.mainhand {function:"minecraft:set_components",components:{"minecraft:item_name":"Pepernoten","minecraft:custom_model_data":{strings:["pepernoot"]},"minecraft:lore":[{text:"Van Sint & Piet",color:"gold",italic:false}]}}
   ```

| Tag (`custom_model_data`) | Item   | Name       |
| ------------------------- | ------ | ---------- |
| `pepernoot`               | cookie | Pepernoten |

## Notes / limitations

- **Minecraft version** (`generate.sh`): generates with `MC_NEWEST`, which this vendored
  fork defines as `MC_26_3` (Java Edition 26.3, "Wilderness Bound", released
  2026-09-15) — includes the new Dappled Forest biome. If a future Minecraft
  version changes biome generation again, re-vendor a newer `xpple/cubiomes`
  checkout the same way (see below) to stay current.
- **Borders and shops have no real backend yet**: `docs/borders.json` and
  `docs/shops.json` are static files that ship with the site, so anyone who
  opens it can _see_ them, but nobody (including you, once hosted) can edit
  them live — publishing a change means re-exporting and committing. Making
  it "everyone can see, only I can edit" _live_ needs a real backend that holds a secret
  server-side (a password or token checked before accepting writes) —
  putting that secret in this page's JavaScript wouldn't work, since a
  static site's source is fully visible to anyone who opens dev tools.
  [Supabase](https://supabase.com) (free Postgres + auth + row-level
  security) is a good fit if/when that's wanted: the page would read
  borders directly from it (public, no login) and only accept writes from
  a logged-in admin session, enforced by Supabase itself, not by client
  trust.

## Updating the vendored cubiomes

```bash
git clone --depth 1 https://github.com/xpple/cubiomes.git /tmp/cubiomes-xpple
rm -rf vendor/cubiomes
mkdir -p vendor/cubiomes
cd /tmp/cubiomes-xpple
cp -r *.c *.h tables features loot ~/path/to/seed-viewer/vendor/cubiomes/
rm -f ~/path/to/seed-viewer/vendor/cubiomes/tests.c
cd ~/path/to/seed-viewer
make clean && make   # native CLI tool
```

The build picks up every `.c` file under `vendor/cubiomes`
automatically (they build the fork's structure/loot code too, since that's
how its source tree is wired together, even though this tool only calls the
biome/spawn functions).

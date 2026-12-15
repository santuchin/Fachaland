# Social

Chat formatting, RGB hex name colors, persistent nicknames (chat, TAB, overhead nametag), and clickable Discord links for **Paper 26.3** (Java 25).

## Features

- **Clean chat format:** `BoldColoredNick message` (without `< >` brackets), assigning a vibrant random RGB hex color on first join.
- **Clickable Discord:** Clicking a player's name in chat opens `https://discord.com/users/<id>` (if a numeric Discord User ID is set) or copies their Discord username to the clipboard.
- **Global nicknames:** Applies across chat (bold), TAB list (non-bold, preserving `Skin` TAB heads), and overhead `TextDisplay` nametags (non-bold, hidden in limbo/spectator).
- **Per-player localization:** `plugins/Social/lang/en.yml` and `lang/es.yml`.

## Commands

- `/social color <hex>` — Set your name color using a 6-digit RGB hex value (e.g. `#FF55AA` or `FF55AA`).
- `/social nick <nickname>` — Set your display nickname across chat, TAB, and overhead nametag.
- `/social discord <id|username|clear>` — Link your Discord User ID or username.

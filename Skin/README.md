# Skin

Lightweight offline-mode skin, official Mojang cape, and TAB-head restorer for **Paper 26.3** (Java 25).

## How it works

- During `AsyncPlayerPreLoginEvent`, Skin applies either the player's saved custom skin (`plugins/Skin/skins.json`) or fetches their username's Mojang profile and signed `textures` property (including any equipped official Mojang cape).
- On join (and whenever a skin changes live), Skin prepends Minecraft 26.3's native `ObjectContents.playerHead()` sprite (with hat layer) to `player.playerListName(...)` so vanilla clients render player heads in TAB even in `online-mode=false`.
- Supports per-player localization via `plugins/Skin/lang/en.yml`, `lang/es.yml`, or any custom `<locale>.yml`.

## Single Command: `/skin`

- `/skin <mojang_name|png_url>` — Apply a Mojang player's skin (and official cape) or a direct `.png` skin URL (signed via MineSkin API v2) to yourself. Running it again refreshes the skin.
- `/skin <mojang_name|png_url> <player>` — Set another online player's skin (`skin.admin` / op).

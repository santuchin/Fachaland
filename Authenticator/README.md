# Authenticator

Zero-leak isolated authentication plugin for **Paper 26.3** (Java 25).

## Key Features

- **Total isolation before authentication**:
  - Intercepts `AsyncPlayerSpawnLocationEvent` to spawn unauthenticated players directly into a dedicated `THE_END` void world (`authenticator_limbo` at `10000.5, 64, 10000.5`, with `DragonBattle` neutralized and `CreatureSpawnEvent` cancelled), without sending real-world chunks, coordinates, mobs, or day/night cycles.
  - `SPECTATOR` mode + configurable `BLINDNESS` (`limbo.blindness: true` by default) for a pitch-black, HUD-free login screen.
  - Zero-chat authentication flow: instructions appear in Title/Subtitle, the countdown timer uses a BossBar, and validation/error feedback appears in the ActionBar.
  - Empty `TAB` list, bidirectional player hiding, suppressed unauthenticated join/quit/chat/advancement messages, and optional server list player hiding (`hide-server-list-players: true`).
  - Native vanilla translatable join/quit messages are preserved and delivered once the player authenticates (or disconnects while authenticated).
  - **Zero hints**: empty command tree (`PlayerCommandSendEvent`) and cancelled tab completion (`AsyncTabCompleteEvent` / `TabCompleteEvent`).
  - All commands blocked before authentication (`PlayerCommandPreprocessEvent`) and filtered from server console/logs (`LogFilter`).
- **Cryptographic & anti-abuse security**:
  - **Argon2id** password hashing (via shaded & relocated Password4j) on bounded async threads.
  - Offline-mode case-spoofing protection, live duplicate session blocking, max accounts per IP, max concurrent unauthenticated sessions per IP, and progressive brute-force lockouts persisted in SQLite WAL.
- **Atomic state restoration**:
  - Saves inventory, armor, offhand, health, absorption, hunger, XP, exact potion effects, velocity/momentum, fall distance, elytra gliding (`isGliding`), swimming (`isSwimming`), fire/freeze/air ticks, and mounts/vehicles (NBT-serialized for solo mounts, UUID-linked for shared vehicles).
  - Crash protection: unauthenticated limbo state never overwrites a player's saved survival snapshot.

## Server Requirements

- **Paper 26.3** (or a compatible fork such as Purpur 26.3)
- **Java 25**
- In `server.properties`:
  ```properties
  online-mode=false
  enforce-secure-profile=false
  ```

## Installation

1. Build or copy `build/libs/Authenticator-1.0.0.jar` into your Paper server's `plugins/` folder.
2. Start the server to generate `plugins/Authenticator/config.yml`, `plugins/Authenticator/lang/en.yml`, `plugins/Authenticator/lang/es.yml`, and `plugins/Authenticator/authenticator.db`.

## Localization (`lang/`)

- Supports per-player localization via `language.per-player: true` (using the player's Minecraft client locale, e.g. `es_AR` -> `lang/es_ar.yml` -> `lang/es.yml` -> `language.default`).
- Admins can edit `lang/en.yml`, `lang/es.yml`, or add any new `<locale>.yml` file.

## Single Command: `/auth`

- `/auth change-password <current> <new> <confirm>` — Change your own password (authenticated players only).
- `/auth change-user-password <player> <new> <confirm>` — Reset a player's password and clear their lockout (`authenticator.admin` / console).
- `/auth remove <player>` — Remove a player's account; if currently online and authenticated, saves their survival snapshot before kicking (`authenticator.admin` / console).

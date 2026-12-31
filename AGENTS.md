# AGENTS.md — BhopPlugin (Bhop-Paper-Plugin)

Guidance for AI coding agents working in this repository.

## Project

**BhopPlugin** is a small, dependency-free Paper (Minecraft) plugin that rewards well-timed jumps with momentum-based horizontal speed. Repository: `https://github.com/CowJuice69/Bhop-Paper-Plugin` (owner `CowJuice69`, default branch `master`). License: MIT. Current version: `1.3.0` in `pom.xml` (tags `v1.0.0`, `v1.1.0`).

## Stack and layout

- Java 21, Maven (`pom.xml`), Paper API `1.21.11-R0.1-SNAPSHOT` (`provided` scope). No other dependencies, no shaded libs, no database.
- `src/main/java/org/bhop/bhopPlugin/BhopPlugin.java` — the whole plugin (single class, extends `JavaPlugin`, implements `Listener`).
- `src/main/resources/config.yml` — user config (`bhop.speed-boost`, `bhop.max-speed`, `bhop.ground-grace-millis`, `bhop.debug`).
- `src/main/resources/plugin.yml` — name, main class, api-version `1.21`, command `bhopreload`, permissions `bhop.use` (default false) and `bhop.reload` (default op). Version comes from Maven filtering (`'${project.version}'`).
- `README.md` — user-facing documentation (features, quick start, commands/permissions, config, FAQ, upgrade notes).

## Behaviour that must be preserved

- **Opt-in:** only players with `bhop.use` get the boost; nobody gets it by default.
- **Fairness:** jumping builds momentum (`speed-boost` multiplier, cap `max-speed` blocks/tick); the plugin never slows a player who is already faster than the boosted value; small horizontal speeds are ignored.
- **Jump timing:** `PlayerJumpEvent` fires before jump velocity is applied, so the boost is scheduled one tick later (`runTaskLater(..., 1L)`); re-check online/permission/blocked state in the delayed task.
- **Ground grace:** staying on the ground longer than `ground-grace-millis` resets accumulated momentum; `0` keeps momentum only for same-tick jumps. `player.isOnGround()` is deprecated but intentionally used (client-predicted movement; keep the existing comment and `@SuppressWarnings("deprecation")`).
- **Blocked states:** no boost while in water/lava, flying, gliding or inside a vehicle; momentum is cleared in those states and on quit (`PlayerQuitEvent`).
- **Config validation:** invalid values log a warning and fall back to defaults (`speed-boost >= 1.0`, `max-speed > 0`, `ground-grace-millis >= 0` clamped to 0). `/bhopreload` reloads config live and requires `bhop.reload` (RED deny / GREEN success Adventure messages); it ignores `ignoreCancelled` per existing handlers.
- State maps are keyed by `UUID`, cleaned on quit/disable; debug logging is opt-in via `bhop.debug` and uses `String.format(Locale.ROOT, ...)` for numbers.

## Build and test

```powershell
mvn clean package          # default goal is clean package; produces target/BhopPlugin-<version>.jar
```

- There are no automated tests in this repo and no CI workflow; verify changes by compiling with Maven (`mvn -q clean package`) and by reasoning about the Paper event semantics above. If you add a test harness, keep the plugin dependency-free for the server.
- Do not commit `target/` (ignored) or `.idea/`.
- When releasing a new version (only when asked): bump `<version>` in `pom.xml`, update version references in `README.md` (quick start jar name, upgrade notes), commit, tag `vX.Y.Z`, push, and create a GitHub release with `BhopPlugin-<version>.jar` attached.

## Conventions

- Keep everything in the existing single-class style unless a refactor is clearly needed; 4-space indentation, Java 21, English identifiers/comments/messages.
- No new runtime dependencies (the plugin's selling point is "zero dependencies, drop the jar in `plugins/`").
- README is English with marketing-style sections and emojis; keep it in sync with config keys, commands, permissions and defaults (`speed-boost: 1.28`, `max-speed: 4.5`, `ground-grace-millis: 500`, `debug: false`).
- MIT license; do not copy code from incompatible projects.

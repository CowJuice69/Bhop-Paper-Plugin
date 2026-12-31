<div align="center">

# 🐇 BhopPlugin

### Smooth, momentum-based bunny hopping for Paper servers — lightweight, fair and easy to tune.

[![Release](https://img.shields.io/github/v/release/CowJuice69/Bhop-Paper-Plugin?style=for-the-badge&label=release)](https://github.com/CowJuice69/Bhop-Paper-Plugin/releases)
[![Paper 1.21+](https://img.shields.io/badge/Paper-1.21%2B-30b96b?style=for-the-badge)](https://papermc.io)
[![Java 21+](https://img.shields.io/badge/Java-21%2B-e86f2a?style=for-the-badge&logo=openjdk&logoColor=white)](https://adoptium.net)
[![License: MIT](https://img.shields.io/badge/license-MIT-3b82f6?style=for-the-badge)](LICENSE)

[**⬇️ Download latest release**](https://github.com/CowJuice69/Bhop-Paper-Plugin/releases) · [**🐛 Report an issue**](https://github.com/CowJuice69/Bhop-Paper-Plugin/issues) · [**☕ Support on Ko-fi**](https://ko-fi.com/cowjuice69)

</div>

---

**BhopPlugin** is a small, dependency-free Paper plugin that rewards well-timed jumps with extra speed. Each hop builds on your current momentum up to a configurable cap, so bunny hopping feels fluid without turning players into rockets.

No database, no bloat, one command, a handful of settings.

## ✨ Why use it

- **Feels like classic bhop** — momentum builds on consecutive jumps and carries across the ground for a short grace period.
- **Easy to balance** — tune the speed boost, maximum speed and ground grace in one small config file.
- **Fair by design** — players are never slowed down when they are already faster than the boosted speed.
- **Safe in every situation** — momentum is cleared in water/lava, while flying, gliding, riding a vehicle or standing still too long.
- **Permission-based** — bhop is opt-in via `bhop.use` (nobody gets it by default).
- **Zero dependencies** — just drop the jar into a Paper 1.21+ (or Folia) server.
- **Optional update notice** — checks GitHub Releases asynchronously and only tells you when a newer version exists; it never downloads or installs anything.

## 🚀 Quick start

1. **Download** [`BhopPlugin-1.2.0.jar`](https://github.com/CowJuice69/Bhop-Paper-Plugin/releases) from the Releases page.
2. **Drop it** into your server's `plugins/` folder and restart the server.
3. **Give permission** to the players (or rank) that should be allowed to bhop:

   ```text
   /lp group default permission set bhop.use true
   ```

   With LuckPerms, that is the whole setup. Without LuckPerms, grant `bhop.use` through your permissions plugin.

4. *(Optional)* Edit `plugins/BhopPlugin/config.yml` and run `/bhopreload` to apply changes without restarting.

> **Upgrading from 1.2.0 or older?** Existing versions have no update check, so updating to a version that includes the notice must be done by hand once: replace the old jar in `plugins/` with the new one and restart the server. After that, notices are informational only — updating still means replacing the jar yourself. Old config files do not need an edit: `update-check` defaults to `true` when the key is missing.
>
> **Upgrading from 1.1.0?** Replace `BhopPlugin-1.1.0.jar` with `BhopPlugin-1.2.0.jar` in `plugins/` and restart the server. Your config and permissions are kept.
>
> **Upgrading from 1.0.0?** Replace the old jar and restart. Your config is kept; the new `ground-grace-millis` option falls back to `500` ms until you add it to your config.

## 🎮 Commands & permissions

| Command | What it does | Permission | Default |
|---|---|---|---|
| `/bhopreload` | Reloads `config.yml` without restarting the server | `bhop.reload` | OP |

| Permission | What it allows | Default |
|---|---|---|
| `bhop.use` | Lets a player build momentum while bunny hopping | `false` |
| `bhop.reload` | Lets a player run `/bhopreload` | `op` |
| `bhop.update` | Tells the player once on join when a newer BhopPlugin version is available | `op` |

## ⚙️ Configuration

The default `config.yml`:

```yaml
# Check GitHub Releases for a newer version on enable and every 12 hours.
# When a newer version exists, one console line is logged and players with
# bhop.update are told once on join. Set to false to turn this off completely.
update-check: true

bhop:
  # Multiplier applied to the player's horizontal speed on each jump.
  # Higher values = faster acceleration. Recommended: 1.1 - 1.5
  speed-boost: 1.28

  # Maximum horizontal speed a player can reach (in blocks/tick).
  # Vanilla sprint speed is roughly 0.28. Default cap is ~16x that.
  max-speed: 4.5

  # How long (in milliseconds) a player may stay on the ground between jumps
  # before their accumulated momentum is forgotten.
  # Set to 0 to only keep momentum when jumping again in the same tick.
  ground-grace-millis: 500

  # Enable debug logging in console (for development only).
  debug: false
```

| Option | Default | What it does |
|---|---|---|
| `update-check` | `true` | Checks GitHub Releases for a newer version (on enable and every 12 hours), logs one console line and tells players with `bhop.update` once on join. Set to `false` to disable the check and notices completely. Old config files without this key use `true`. |
| `speed-boost` | `1.28` | How much speed is added on each jump. Try `1.1`–`1.5`; `1.0` means no boost. |
| `max-speed` | `4.5` | Hard ceiling for horizontal speed (blocks/tick). Lower it to keep bhop subtle. |
| `ground-grace-millis` | `500` | How long players can touch the ground between hops and keep momentum. `0` = same-tick jumps only. |
| `debug` | `false` | Logs boost/reset events to the console — handy while tuning. |

Invalid values (for example a `speed-boost` below `1.0` or a negative grace period) are logged as warnings and replaced with safe defaults, so a typo will not break the plugin.

## 🔔 Update notice

When `update-check: true` (the default, including for old config files that do not contain the key), BhopPlugin only **announces** a newer version — it never downloads or installs anything.

- **When it checks:** asynchronously on enable and then every 12 hours. `/bhopreload` applies a changed `update-check` value live (`true` starts the checks, `false` cancels them and clears any cached notice). Disabling the plugin cancels the scheduled tasks.
- **What it reports:** one console line when a newer release is found, and one chat message on join to players who have `bhop.update` (default `op`, same naming style as `bhop.use` and `bhop.reload`). The join message never performs a network request; it only uses the cached result.
- **Safe version selection:** drafts and unparsable tags are ignored; all valid releases, including pre-releases, are compared as semantic versions with numeric ordering (`1.10.0` > `1.9.0`, `1.2.0` > `1.2.0-beta.1`) and the highest is chosen, never just the first API item. Pre-releases are labelled `(pre-release)`. Only the strictly validated version tag is shown, and the link is built from the fixed release-page URL plus that tag; URLs and other text from the response are never used.
- **Minimal request:** one HTTPS GET to `https://api.github.com/repos/CowJuice69/Bhop-Paper-Plugin/releases?per_page=20` using Java's built-in `HttpClient` (no new dependencies), with a 5 second timeout, a 512 KiB response cap, no redirects, the generic User-Agent `BhopPlugin-update-check` and no user or machine data. Automatic check failures are silent.
- **Thread-safe on Paper and Folia:** the HTTP request and parsing run on the async scheduler; the console log and cached notice are updated on the global region thread, and the join message is sent on the player's region thread. `plugin.yml` declares `folia-supported: true`.
- **Existing versions must be updated by hand once.** Releases up to 1.2.0 do not include the update check, so installing a version with this notice is a manual one-time jar replacement. After that, notices are informational only and updating remains manual.

## 🧠 How it works

When a player with `bhop.use` jumps, their stored horizontal speed is multiplied by `speed-boost` and capped at `max-speed`. The new speed is applied one tick after the jump, keeping the player's direction and vertical velocity. If the player is already moving faster than the target speed, they are **not** slowed down.

Momentum is lost when the player:

- is in water or lava, is flying, gliding or riding a vehicle;
- stays on the ground longer than `ground-grace-millis` without jumping (500 ms by default — enough for quick consecutive hops);
- stops moving horizontally (for example against a wall or after letting go of the movement keys).

The plugin uses Paper's `PlayerJumpEvent`, so it only loads on **Paper 1.21+** (not Spigot or Bukkit).

## 📋 Requirements

- **Paper 1.21+** (or a fork that keeps the Paper API, such as Purpur or Folia; `plugin.yml` sets `folia-supported: true` and the scheduler usage is Folia-safe)
- **Java 21+**

## 📦 Installation

1. Download the latest `.jar` from the [Releases](https://github.com/CowJuice69/Bhop-Paper-Plugin/releases) page.
2. Place it in your server's `plugins/` folder.
3. Restart the server.
4. Edit `plugins/BhopPlugin/config.yml` if you want to tune it.

### Building from source

```bash
mvn clean package
```

The jar is written to `target/BhopPlugin-1.2.0.jar`. Requires JDK 21 and Maven.

## ❓ FAQ

**Do I need to give `bhop.use` to everyone?** Yes — it is `false` by default, so players cannot bhop until you grant it or change the default in `plugin.yml` / your permissions plugin.

**Does bhop work on Spigot or Fabric?** No. It relies on Paper's `PlayerJumpEvent`; use Paper (or a Paper-compatible fork) 1.21+.

**Can players lose speed because of the plugin?** No. Momentum is only ever kept or added; the plugin never slows a player below their current speed.

**What happens in water, while flying or riding a vehicle?** Momentum is reset, so bhop cannot be abused in those situations.

**Can I change the settings without restarting?** Yes — edit the config and run `/bhopreload`.

## 🛠️ Troubleshooting

- **Players cannot bhop** → check that they have the `bhop.use` permission (it is off by default) and that the server is running Paper 1.21+.
- **`/bhopreload` says no permission** → the sender needs `bhop.reload` (OP by default).
- **The boost feels too strong/weak** → adjust `speed-boost` between `1.1` and `1.5`, or lower `max-speed`.
- **Settings did not apply** → make sure you ran `/bhopreload`, and check the console for warnings about invalid values.

## 📄 License

MIT — see [LICENSE](LICENSE).

<div align="center">

If BhopPlugin is useful on your server, you can support development on Ko-fi:

[![Support me on Ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/cowjuice69)

</div>

## Credits

Created and maintained by [CowJuice69](https://github.com/CowJuice69). Bug fixes and code review with help from [Claude](https://claude.com) (Anthropic).

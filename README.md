![Downloads](https://img.shields.io/github/downloads/CowJuice69/Bhop-Paper-Plugin/total?label=downloads)
![Stars](https://img.shields.io/github/stars/CowJuice69/Bhop-Paper-Plugin?label=stars)
![Issues](https://img.shields.io/github/issues/CowJuice69/Bhop-Paper-Plugin?label=issues)
![License](https://img.shields.io/github/license/CowJuice69/Bhop-Paper-Plugin?label=license)

# BhopPlugin

A lightweight bunny hop plugin for Paper servers that preserves and amplifies player momentum across jumps.

## Features

- Smooth momentum accumulation on consecutive jumps
- Configurable speed boost, speed cap and ground grace period
- Permission-based access control
- Momentum resets in water/lava, while flying, gliding or riding a vehicle, or after standing on the ground for too long
- No external dependencies

## Requirements

- Paper 1.21+ (uses the Paper-only `PlayerJumpEvent`)
- Java 21+

## Installation

1. Download the latest `.jar` from the releases page
2. Drop it into your server's `plugins/` folder
3. Restart the server
4. Configure `plugins/BhopPlugin/config.yml` to your liking

### Building from source

```bash
mvn clean package
```

The plugin jar is written to `target/BhopPlugin-1.1.0.jar`.

## Configuration

```yaml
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

Invalid values (for example a `speed-boost` below `1.0` or a negative grace period) are logged as warnings and replaced with safe defaults.

## Permissions

| Permission | Description | Default |
|---|---|---|
| `bhop.use` | Allows the player to use bhop | `false` |
| `bhop.reload` | Allows reloading the config | `op` |

To give all players access via LuckPerms:
```
/lp group default permission set bhop.use true
```

## Commands

| Command | Description | Permission |
|---|---|---|
| `/bhopreload` | Reloads the plugin config | `bhop.reload` |

## How it works

When a player with `bhop.use` jumps, their current stored speed is multiplied by `speed-boost` and capped at `max-speed`. This new speed is applied to their horizontal velocity one tick after the jump, preserving direction and vertical velocity. The player is never slowed down if their current speed is already higher than the target.

Momentum is lost when:

- the player is in water or lava, flying, gliding or riding a vehicle
- the player stays on the ground for longer than `ground-grace-millis` without jumping (default 500 ms, allowing quick consecutive hops)

## License

MIT

[![Support me on Ko-fi](https://ko-fi.com/img/githubbutton_sm.svg)](https://ko-fi.com/cowjuice69)

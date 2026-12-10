# Quick Admin

**Quick Admin** is a server-sided Minecraft mod for Fabric that adds useful administration and player utility commands. It makes managing your server easier with simple commands for banning players, teleporting, and managing homes.

** FTB Releases are for the Feed The Beast Modpacks. **
## Features

- **Player Administration** – Ban players with a specified duration and reason.
- **Random Teleport (RTP)** – Teleport to a random location.
- **Home System** – Set, teleport to, and list your saved homes.
- **Server-Sided** – Only needs to be installed on the server.

## Commands

| Command | Description |
|---|---|
| `/quickadmin ban <player> <time> <reason>` | Ban a player for a specified duration. |
| `/rtp` | Teleport to a random location. |
| `/sethome <name>` | Save your current location as a home. |
| `/home <name>` | Teleport to a saved home. |
| `/listhome` | List all your saved homes. |

## Ban Time Formats

Supported time units:

- `min` – Minutes
- `day` – Days
- `week` – Weeks

**Example:**
```text
/quickadmin ban Steve 7day Griefing
```

## Installation

1. Install [Fabric Loader](https://fabricmc.net/use/).
2. Download the Quick Admin mod.
3. Place the `.jar` file into your server's `mods` folder.
4. Start your server.

## Requirements

- Minecraft
- Fabric Loader
- Fabric API (if required by your version)

## Notes

- Quick Admin is designed for dedicated Minecraft servers.
- Commands are intended to make server administration easier.
- Players may need appropriate permissions to use certain commands.

---

**Made with ❤️ for Minecraft Fabric servers.**

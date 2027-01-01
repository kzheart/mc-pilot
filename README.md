# MC Pilot

Automated testing and real-client automation for Minecraft plugins and mods — drive a genuine Minecraft client from the CLI, simulate natural player behavior, record native footage, and verify server state.

[![npm](https://img.shields.io/npm/v/%40kzheart_%2Fmc-pilot?style=flat-square&label=npm)](https://www.npmjs.com/package/@kzheart_/mc-pilot)
[![node](https://img.shields.io/badge/node-%3E%3D20-brightgreen?style=flat-square)](package.json)
[![license](https://img.shields.io/badge/license-MIT-blue?style=flat-square)](LICENSE)

Unlike protocol-level bots, MC Pilot runs inside a real Minecraft client. GUIs, resource packs, scoreboards, villager trades, combat, and shader-rendered frames behave exactly as a player sees them. Every command speaks JSON by default, making it directly usable by CI scripts and AI coding agents.

## Highlights

- **Real client, zero server intrusion** — test Paper, Spigot, Fabric, Forge, and NeoForge servers as-is.
- **AI-agent native** — structured JSON output, machine-readable `mct schema`, and a bundled Coding Agent Skill.
- **Natural first-person motion** — frame-smooth camera kinematics, continuous movement, decoupled look/walk tracks, and vanilla crosshair-verified interaction (`mct motion`).
- **Native framebuffer recording** — game-owned H.264 MP4 capture directly from Minecraft's render target, compatible with shaders (`mct record`).
- **Broad version matrix** — Minecraft `1.12.2` – `26.2` across Fabric, Forge, and NeoForge, plus multi-client and Velocity/BungeeCord proxy topologies.

## Install

Requires **Node.js ≥ 20** and a **Java runtime** matching your target Minecraft version (Java 8 for 1.12.2, Java 17 for 1.18–1.20, Java 21 for 1.21.x, Java 25+ for 26.x).

```bash
npm install -g @kzheart_/mc-pilot
```

## Quick Start

```bash
# 1. Initialize a project in your plugin directory (creates mct.json and run/)
mct init --name my-plugin

# 2. Place your server jar and plugin under run/<server-name>/
mkdir -p run/paper-1.21.11/plugins
cp /path/to/paper.jar run/paper-1.21.11/paper.jar
cp build/libs/my-plugin.jar run/paper-1.21.11/plugins/

# 3. Create a client instance and wire the profile in mct.json
mct client create fabric-1.21.11 --version 1.21.11

# 4. Launch server + client and wait until in-world
mct up --eula

# 5. Drive the player and assert state
mct chat command "gamemode creative"
mct move to 100 64 100
mct block break 100 65 100
mct inventory get
mct screenshot --output ./check.png

# 6. Shut down cleanly
mct down
```

## AI Agent Integration

Install the bundled `mc-pilot` Skill into Claude Code, Codex, Cursor, Gemini CLI, Windsurf, Copilot, or OpenCode:

```bash
mct skill install
```

Agents can inspect the full CLI and WebSocket protocol at runtime:

```bash
mct schema   # machine-readable actions, queries, params, and error codes
mct info     # active project, profile, and state directories
```

## Natural Motion & Video Recording

### First-person motion (`mct motion`)

Run smooth, multi-track first-person sequences without per-step round-trip pauses:

```bash
mct motion play shot.json --style casual --trace trace.json
mct motion status
mct motion stop
```

```json
{
  "timeoutMs": 6000,
  "steps": [
    {
      "parallel": [
        { "action": "hold", "keys": ["forward"], "durationMs": 850 },
        { "action": "look", "target": { "kind": "entity", "entityId": 42, "anchor": "eyes" }, "durationMs": 550 }
      ]
    },
    {
      "action": "use",
      "target": { "kind": "entity", "entityId": 42, "anchor": "eyes" },
      "expect": "containerOpen",
      "timeoutMs": 1500
    }
  ]
}
```

### Native recording (`mct record`)

Capture H.264 MP4 directly from Minecraft's native framebuffer (requires local `ffmpeg` with `libx264`):

```bash
mct record doctor
mct record start demo --fps 60 --client <client>
# run actions or mct motion play ...
mct record stop --client <client>
mct record view demo --client <client> --probe
```

## Command Overview

All commands output JSON by default (`--human` for formatted text). Run `mct <command> --help` for flags.

| Area | Commands |
|---|---|
| **Project & runtime** | `init` `up` `down` `use` `info` `schema` `cache` `skill` |
| **Instances** | `server` (`start`/`stop`/`status`/`exec`) · `client` (`search`/`create`/`launch`/`stop`/`wait-ready`/`reconnect`) |
| **Movement & motion** | `motion` (`play`/`status`/`stop`) · `move` `look` `position` `rotation` |
| **World & combat** | `block` `entity` `combat` `input` |
| **UI & items** | `chat` `gui` `inventory` `craft` `recipe` `anvil` `enchant` `trade` `sign` `book` `hud` `resourcepack` |
| **Observation** | `status` `screen` `screenshot` `image` `record` `events` `wait` `wait-log` |

Global flags: `--project <id>`, `--profile <name>`, `--client <name>`, `--human`.

Runnable multi-client, GUI, WorldGuard, and Velocity/BungeeCord proxy examples live in [`examples/`](examples/).

## Supported Versions

Run `mct client search` to view the full buildable catalog.

| Minecraft | Fabric | Forge | NeoForge |
|---|:-:|:-:|:-:|
| 1.12.2 | — | ✅ | — |
| 1.18.2 | ✅ | ✅ | — |
| 1.20.1 – 1.20.4 | ✅ | ✅ | ✅ |
| 1.21.1 – 1.21.11 | ✅ | ✅ | ✅ |
| 26.1 – 26.2 | ✅ | ✅ | ✅ |

> `mct motion` supports all modern Yarn (`1.18.2`–`1.21.11`) and official (`26.1`–`26.2`) variants; Forge `1.12.2` reports `MOTION_UNSUPPORTED` explicitly.

## Development

```bash
git clone https://github.com/kzheart/mc-pilot.git
cd mc-pilot
npm ci

npm run test:cli        # protocol contract + CLI unit tests
npm run test:e2e        # CLI system E2E tests

cd client-mod && ./gradlew build          # modern client mod variants
cd client-mod/legacy && ./gradlew build   # Forge 1.12.2 (Java 8)
```

## License

[MIT](LICENSE)

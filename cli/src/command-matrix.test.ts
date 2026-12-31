import { execFile } from "node:child_process";
import assert from "node:assert/strict";
import { mkdir, mkdtemp, rm, writeFile } from "node:fs/promises";
import net from "node:net";
import os from "node:os";
import path from "node:path";
import process from "node:process";
import test from "node:test";
import { promisify } from "node:util";

import type { Command } from "commander";
import { WebSocketServer } from "ws";

import { buildProgram } from "./index.js";
import { createDefaultProjectFile } from "./util/project.js";

const execFileAsync = promisify(execFile);

async function writeProjectConfig(
  _mctHome: string,
  projectDir: string,
  overrides: Record<string, unknown>,
) {
  const base = createDefaultProjectFile(String(overrides.project ?? "test"));
  const projectFile = {
    ...base,
    ...overrides,
    timeout: overrides.timeout
      ? { ...base.timeout, ...(overrides.timeout as object) }
      : base.timeout,
  };
  await mkdir(projectDir, { recursive: true });
  await writeFile(
    path.join(projectDir, "mct.json"),
    JSON.stringify(projectFile, null, 2),
    "utf8",
  );
}

interface RequestCase {
  leaf: string;
  argv: string[];
  action: string;
  params: Record<string, unknown>;
}

interface CliResult {
  success: boolean;
  data: unknown;
}

const NON_REQUEST_LEAF_COMMANDS = [
  "cache clean",
  "client create",
  "client search",
  "client launch",
  "client list",
  "client stop",
  "client wait-ready",
  "down",
  "events clear",
  "events list",
  "events path",
  "events tail",
  "events wait",
  "gui click-title",
  "init",
  "schema",
  "record doctor",
  "record view",
  "server exec",
  "server start",
  "server status",
  "server stop",
  "skill install",
  "skill status",
  "skill sync",
  "image bbox",
  "image locate-template",
  "info",
  "up",
  "use",
  "wait-log",
];

const MOTION_PLAN = {
  runId: "matrix",
  steps: [{ action: "wait", durationMs: 50 }],
};

const REQUEST_CASES: RequestCase[] = [
  {
    leaf: "motion play",
    argv: ["motion", "play", "motion.json"],
    action: "motion.play",
    params: {
      ...MOTION_PLAN,
      style: "casual",
      timeoutMs: 15000,
      recordTrace: false,
    },
  },
  {
    leaf: "motion status",
    argv: ["motion", "status"],
    action: "motion.status",
    params: {},
  },
  {
    leaf: "motion stop",
    argv: ["motion", "stop", "matrix"],
    action: "motion.stop",
    params: { runId: "matrix" },
  },
  {
    leaf: "record start",
    argv: ["record", "start", "session"],
    action: "recording.start",
    params: {
      name: "session",
      width: 1920,
      height: 1080,
      fps: 30,
      maxDurationSeconds: 1800,
    },
  },
  {
    leaf: "record stop",
    argv: ["record", "stop"],
    action: "recording.stop",
    params: {},
  },
  {
    leaf: "record status",
    argv: ["record", "status"],
    action: "recording.status",
    params: {},
  },
  {
    leaf: "record list",
    argv: ["record", "list"],
    action: "recording.list",
    params: {},
  },

  {
    leaf: "anvil",
    argv: ["anvil", "--input-slot", "2", "--rename", "Renamed"],
    action: "craft.anvil",
    params: { inputSlot: 2, rename: "Renamed" },
  },
  {
    leaf: "block break",
    argv: ["block", "break", "1", "64", "2"],
    action: "block.break",
    params: { x: 1, y: 64, z: 2 },
  },
  {
    leaf: "block get",
    argv: ["block", "get", "1", "64", "2"],
    action: "block.get",
    params: { x: 1, y: 64, z: 2 },
  },
  {
    leaf: "block interact",
    argv: ["block", "interact", "1", "64", "2"],
    action: "block.interact",
    params: { x: 1, y: 64, z: 2 },
  },
  {
    leaf: "block place",
    argv: ["block", "place", "1", "64", "2", "--face", "up"],
    action: "block.place",
    params: { x: 1, y: 64, z: 2, face: "up" },
  },
  {
    leaf: "book read",
    argv: ["book", "read"],
    action: "book.read",
    params: {},
  },
  {
    leaf: "book sign",
    argv: ["book", "sign", "--title", "Guide", "--author", "Bot"],
    action: "book.sign",
    params: { title: "Guide", author: "Bot" },
  },
  {
    leaf: "book write",
    argv: ["book", "write", "--pages", "Page1", "Page2"],
    action: "book.write",
    params: { pages: ["Page1", "Page2"] },
  },
  {
    leaf: "chat clear",
    argv: ["chat", "clear"],
    action: "chat.clear",
    params: {},
  },
  {
    leaf: "chat command",
    argv: ["chat", "command", "/spawn", "--via", "client"],
    action: "chat.command",
    params: { command: "/spawn" },
  },
  {
    leaf: "chat history",
    argv: [
      "chat",
      "history",
      "--last",
      "5",
      "--match",
      "Joined",
      "--wait",
      "2",
    ],
    action: "chat.history",
    params: { last: 5, match: "Joined", wait: 2 },
  },
  {
    leaf: "chat last",
    argv: ["chat", "last", "--match", "Ready", "--wait", "2"],
    action: "chat.last",
    params: { match: "Ready", wait: 2 },
  },
  {
    leaf: "chat send",
    argv: ["chat", "send", "hello matrix"],
    action: "chat.send",
    params: { message: "hello matrix" },
  },
  {
    leaf: "chat wait",
    argv: ["chat", "wait", "--match", "Joined", "--timeout", "7"],
    action: "chat.wait",
    params: { match: "Joined", timeout: 7 },
  },
  {
    leaf: "client reconnect",
    argv: ["client", "reconnect", "--address", "127.0.0.1:25565"],
    action: "client.reconnect",
    params: { address: "127.0.0.1:25565" },
  },
  {
    leaf: "client respawn",
    argv: ["client", "respawn"],
    action: "client.respawn",
    params: {},
  },
  {
    leaf: "craft",
    argv: [
      "craft",
      "--recipe",
      '{"slots":["oak_planks",null,null,"oak_planks",null,null,null,null,null]}',
    ],
    action: "craft.craft",
    params: {
      recipe: [
        ["oak_planks", null, null],
        ["oak_planks", null, null],
        [null, null, null],
      ],
    },
  },
  {
    leaf: "combat chase",
    argv: ["combat", "chase", "--id", "77", "--timeout", "30"],
    action: "combat.chase",
    params: { filter: { id: 77 }, timeout: 30 },
  },
  {
    leaf: "combat clear",
    argv: [
      "combat",
      "clear",
      "--type",
      "minecraft:zombie",
      "--radius",
      "12",
      "--timeout",
      "45",
    ],
    action: "combat.clear",
    params: { type: "minecraft:zombie", radius: 12, timeout: 45 },
  },
  {
    leaf: "combat engage",
    argv: ["combat", "engage", "--name", "Boss", "--timeout", "90"],
    action: "combat.engage",
    params: { filter: { name: "Boss" }, timeout: 90 },
  },
  {
    leaf: "combat kill",
    argv: [
      "combat",
      "kill",
      "--nearest",
      "--type",
      "zombie",
      "--timeout",
      "30",
    ],
    action: "combat.kill",
    params: { filter: { nearest: true, type: "zombie" }, timeout: 30 },
  },
  {
    leaf: "combat pickup",
    argv: ["combat", "pickup", "--radius", "5", "--timeout", "8"],
    action: "combat.pickup",
    params: { radius: 5, timeout: 8 },
  },
  {
    leaf: "enchant",
    argv: ["enchant", "--option", "1"],
    action: "craft.enchant",
    params: { option: 1 },
  },
  {
    leaf: "entity attack",
    argv: ["entity", "attack", "--type", "minecraft:zombie"],
    action: "entity.attack",
    params: { filter: { type: "minecraft:zombie" } },
  },
  {
    leaf: "entity dismount",
    argv: ["entity", "dismount"],
    action: "entity.dismount",
    params: {},
  },
  {
    leaf: "entity info",
    argv: ["entity", "info", "--id", "42"],
    action: "entity.info",
    params: { id: 42 },
  },
  {
    leaf: "entity interact",
    argv: ["entity", "interact", "--name", "Villager"],
    action: "entity.interact",
    params: { filter: { name: "Villager" } },
  },
  {
    leaf: "entity list",
    argv: ["entity", "list", "--radius", "16"],
    action: "entity.list",
    params: { radius: 16 },
  },
  {
    leaf: "entity mount",
    argv: ["entity", "mount", "--nearest", "--max-distance", "8"],
    action: "entity.mount",
    params: { filter: { nearest: true, maxDistance: 8 } },
  },
  {
    leaf: "entity steer",
    argv: ["entity", "steer", "--forward", "--left", "--jump", "--sneak"],
    action: "entity.steer",
    params: { forward: 1, sideways: 1, jump: true, sneak: true },
  },
  {
    leaf: "gui click",
    argv: ["gui", "click", "13", "--button", "right", "--key", "2"],
    action: "gui.click",
    params: { slot: 13, button: "number-2", key: 2 },
  },
  {
    leaf: "gui close",
    argv: ["gui", "close"],
    action: "gui.close",
    params: {},
  },
  {
    leaf: "gui drag",
    argv: ["gui", "drag", "--slots", "1,2,5", "--button", "left"],
    action: "gui.drag",
    params: { slots: [1, 2, 5], button: "left" },
  },
  {
    leaf: "gui info",
    argv: ["gui", "info"],
    action: "gui.info",
    params: {},
  },
  {
    leaf: "gui layout",
    argv: ["gui", "layout"],
    action: "gui.layout",
    params: {},
  },
  {
    leaf: "gui screenshot",
    argv: ["gui", "screenshot", "--output", "/tmp/gui.png"],
    action: "gui.screenshot",
    params: { output: "/tmp/gui.png" },
  },
  {
    leaf: "gui slot",
    argv: ["gui", "slot", "9"],
    action: "gui.slot",
    params: { slot: 9 },
  },
  {
    leaf: "gui snapshot",
    argv: ["gui", "snapshot"],
    action: "gui.snapshot",
    params: {},
  },
  {
    leaf: "gui wait-open",
    argv: ["gui", "wait-open", "--timeout", "6"],
    action: "gui.wait-open",
    params: { timeout: 6 },
  },
  {
    leaf: "gui wait-update",
    argv: ["gui", "wait-update", "--timeout", "6"],
    action: "gui.wait-update",
    params: { timeout: 6 },
  },
  {
    leaf: "hud actionbar",
    argv: ["hud", "actionbar"],
    action: "hud.actionbar",
    params: {},
  },
  {
    leaf: "hud bossbar",
    argv: ["hud", "bossbar"],
    action: "hud.bossbar",
    params: {},
  },
  {
    leaf: "hud nametag",
    argv: ["hud", "nametag", "--player", "Steve"],
    action: "hud.nametag",
    params: { player: "Steve" },
  },
  {
    leaf: "hud scoreboard",
    argv: ["hud", "scoreboard"],
    action: "hud.scoreboard",
    params: {},
  },
  {
    leaf: "hud tab",
    argv: ["hud", "tab"],
    action: "hud.tab",
    params: {},
  },
  {
    leaf: "hud title",
    argv: ["hud", "title"],
    action: "hud.title",
    params: {},
  },
  {
    leaf: "inventory drop",
    argv: ["inventory", "drop", "--all"],
    action: "inventory.drop",
    params: { all: true },
  },
  {
    leaf: "input click",
    argv: [
      "input",
      "click",
      "400",
      "300",
      "--button",
      "right",
      "--modifiers",
      "ctrl,shift",
    ],
    action: "input.click",
    params: { x: 400, y: 300, button: "right", modifiers: ["ctrl", "shift"] },
  },
  {
    leaf: "input double-click",
    argv: ["input", "double-click", "400", "300", "--button", "left"],
    action: "input.double-click",
    params: { x: 400, y: 300, button: "left" },
  },
  {
    leaf: "input drag",
    argv: ["input", "drag", "100", "120", "220", "300", "--button", "left"],
    action: "input.drag",
    params: { fromX: 100, fromY: 120, toX: 220, toY: 300, button: "left" },
  },
  {
    leaf: "input key combo",
    argv: ["input", "key", "combo", "ctrl", "a"],
    action: "input.key-combo",
    params: { keys: ["ctrl", "a"] },
  },
  {
    leaf: "input key down",
    argv: ["input", "key", "down", "shift"],
    action: "input.key-down",
    params: { key: "shift" },
  },
  {
    leaf: "input key hold",
    argv: ["input", "key", "hold", "w", "--duration", "1500"],
    action: "input.key-hold",
    params: { key: "w", duration: 1500 },
  },
  {
    leaf: "input key press",
    argv: ["input", "key", "press", "space"],
    action: "input.key-press",
    params: { key: "space" },
  },
  {
    leaf: "input key up",
    argv: ["input", "key", "up", "shift"],
    action: "input.key-up",
    params: { key: "shift" },
  },
  {
    leaf: "input keys-down",
    argv: ["input", "keys-down"],
    action: "input.keys-down",
    params: {},
  },
  {
    leaf: "input mouse-move",
    argv: ["input", "mouse-move", "640", "360"],
    action: "input.mouse-move",
    params: { x: 640, y: 360 },
  },
  {
    leaf: "input mouse-pos",
    argv: ["input", "mouse-pos"],
    action: "input.mouse-pos",
    params: {},
  },
  {
    leaf: "input scroll",
    argv: ["input", "scroll", "640", "360", "--delta", "-3"],
    action: "input.scroll",
    params: { x: 640, y: 360, delta: -3 },
  },
  {
    leaf: "input type",
    argv: ["input", "type", "hello world"],
    action: "input.type",
    params: { text: "hello world" },
  },
  {
    leaf: "inventory get",
    argv: ["inventory", "get", "--type", "minecraft:dirt", "--wait", "2"],
    action: "inventory.get",
    params: { type: "minecraft:dirt", wait: 2 },
  },
  {
    leaf: "inventory held",
    argv: ["inventory", "held", "--not-type", "minecraft:air", "--wait", "2"],
    action: "inventory.held",
    params: { notType: "minecraft:air", wait: 2 },
  },
  {
    leaf: "inventory hotbar",
    argv: ["inventory", "hotbar", "4"],
    action: "inventory.hotbar",
    params: { slot: 4 },
  },
  {
    leaf: "inventory slot",
    argv: [
      "inventory",
      "slot",
      "7",
      "--type",
      "minecraft:writable_book",
      "--wait",
      "2",
    ],
    action: "inventory.slot",
    params: { slot: 7, type: "minecraft:writable_book", wait: 2 },
  },
  {
    leaf: "inventory swap-hands",
    argv: ["inventory", "swap-hands"],
    action: "inventory.swap-hands",
    params: {},
  },
  {
    leaf: "inventory use",
    argv: ["inventory", "use"],
    action: "inventory.use",
    params: {},
  },
  {
    leaf: "look at",
    argv: ["look", "at", "1", "65", "2"],
    action: "look.at",
    params: { x: 1, y: 65, z: 2 },
  },
  {
    leaf: "look entity",
    argv: ["look", "entity", "--id", "77"],
    action: "look.entity",
    params: { filter: { id: 77 } },
  },
  {
    leaf: "look set",
    argv: ["look", "set", "--yaw", "90", "--pitch", "-15"],
    action: "look.set",
    params: { yaw: 90, pitch: -15 },
  },
  {
    leaf: "move back",
    argv: ["move", "back", "2"],
    action: "move.direction",
    params: { direction: "back", blocks: 2 },
  },
  {
    leaf: "move forward",
    argv: ["move", "forward", "3"],
    action: "move.direction",
    params: { direction: "forward", blocks: 3 },
  },
  {
    leaf: "move jump",
    argv: ["move", "jump"],
    action: "move.jump",
    params: {},
  },
  {
    leaf: "move left",
    argv: ["move", "left", "1"],
    action: "move.direction",
    params: { direction: "left", blocks: 1 },
  },
  {
    leaf: "move right",
    argv: ["move", "right", "4"],
    action: "move.direction",
    params: { direction: "right", blocks: 4 },
  },
  {
    leaf: "move sneak",
    argv: ["move", "sneak", "on"],
    action: "move.sneak",
    params: { enabled: true },
  },
  {
    leaf: "move sprint",
    argv: ["move", "sprint", "off"],
    action: "move.sprint",
    params: { enabled: false },
  },
  {
    leaf: "move to",
    argv: ["move", "to", "1", "64", "2"],
    action: "move.to",
    params: { x: 1, y: 64, z: 2 },
  },
  {
    leaf: "position get",
    argv: ["position", "get"],
    action: "position.get",
    params: {},
  },
  {
    leaf: "recipe craft-table",
    argv: [
      "recipe",
      "craft-table",
      "--recipe",
      '[[null,"diamond",null],[null,"stick",null],[null,"stick",null]]',
    ],
    action: "craft.craft",
    params: {
      recipe: [
        [null, "diamond", null],
        [null, "stick", null],
        [null, "stick", null],
      ],
    },
  },
  {
    leaf: "resourcepack accept",
    argv: ["resourcepack", "accept"],
    action: "resourcepack.accept",
    params: {},
  },
  {
    leaf: "resourcepack reject",
    argv: ["resourcepack", "reject"],
    action: "resourcepack.reject",
    params: {},
  },
  {
    leaf: "resourcepack status",
    argv: ["resourcepack", "status"],
    action: "resourcepack.status",
    params: {},
  },
  {
    leaf: "rotation get",
    argv: ["rotation", "get"],
    action: "rotation.get",
    params: {},
  },
  {
    leaf: "screen size",
    argv: ["screen", "size"],
    action: "screen.size",
    params: {},
  },
  {
    leaf: "screenshot",
    argv: [
      "screenshot",
      "--output",
      "/tmp/full.png",
      "--region",
      "1,2,3,4",
      "--gui",
    ],
    action: "capture.screenshot",
    params: { output: "/tmp/full.png", region: "1,2,3,4", gui: true },
  },
  {
    leaf: "sign edit",
    argv: ["sign", "edit", "1", "64", "2", "--lines", "a", "b", "c", "d"],
    action: "sign.edit",
    params: { x: 1, y: 64, z: 2, lines: ["a", "b", "c", "d"] },
  },
  {
    leaf: "sign read",
    argv: ["sign", "read", "1", "64", "2"],
    action: "sign.read",
    params: { x: 1, y: 64, z: 2 },
  },
  {
    leaf: "status all",
    argv: ["status", "all"],
    action: "status.all",
    params: {},
  },
  {
    leaf: "status effects",
    argv: ["status", "effects"],
    action: "status.effects",
    params: {},
  },
  {
    leaf: "status experience",
    argv: ["status", "experience"],
    action: "status.experience",
    params: {},
  },
  {
    leaf: "status gamemode",
    argv: ["status", "gamemode"],
    action: "status.gamemode",
    params: {},
  },
  {
    leaf: "status health",
    argv: ["status", "health"],
    action: "status.health",
    params: {},
  },
  {
    leaf: "status world",
    argv: ["status", "world"],
    action: "status.world",
    params: {},
  },
  {
    leaf: "trade",
    argv: ["trade", "--index", "3"],
    action: "craft.trade",
    params: { index: 3 },
  },
  {
    leaf: "wait",
    argv: [
      "wait",
      "2",
      "--ticks",
      "40",
      "--until-health-above",
      "18",
      "--until-gui-open",
      "--until-on-ground",
      "--timeout",
      "8",
    ],
    action: "wait.perform",
    params: {
      seconds: 2,
      ticks: 40,
      untilHealthAbove: 18,
      untilGuiOpen: true,
      untilOnGround: true,
      timeout: 8,
    },
  },
];

function collectLeafCommands(
  command: Command,
  parents: string[] = [],
): string[] {
  if (command.commands.length === 0) {
    return [parents.join(" ")];
  }

  return command.commands.flatMap((child) =>
    collectLeafCommands(child, [...parents, child.name()]),
  );
}

async function getFreePort() {
  return new Promise<number>((resolve, reject) => {
    const server = net.createServer();

    server.once("error", reject);
    server.listen(0, "127.0.0.1", () => {
      const address = server.address();
      if (!address || typeof address === "string") {
        reject(new Error("Unable to allocate a free port"));
        return;
      }

      const { port } = address;
      server.close((error) => {
        if (error) {
          reject(error);
          return;
        }
        resolve(port);
      });
    });
  });
}

async function createRequestTestHarness(options?: {
  timeoutDefault?: number;
  responseDelayMs?: number;
}) {
  const cwd = process.cwd();
  const tempDir = await mkdtemp(path.join(os.tmpdir(), "mct-cli-matrix-"));
  const globalStateDir = path.join(tempDir, "mct-home", "state");
  const wsPort = await getFreePort();
  const responseDelayMs = options?.responseDelayMs ?? 0;
  const server = new WebSocketServer({ port: wsPort });

  server.on("connection", (socket) => {
    socket.on("message", (raw) => {
      const request = JSON.parse(raw.toString()) as {
        id: string;
        action: string;
        params: Record<string, unknown>;
      };

      setTimeout(() => {
        socket.send(
          JSON.stringify({
            id: request.id,
            success: true,
            data: {
              echoedAction: request.action,
              params: request.params,
            },
          }),
        );
      }, responseDelayMs);
    });
  });

  // Write global client state
  await mkdir(globalStateDir, { recursive: true });
  await writeFile(
    path.join(globalStateDir, "clients.json"),
    JSON.stringify(
      {
        defaultClient: "bot",
        clients: {
          bot: {
            name: "bot",
            wsPort,
            pid: process.pid,
            startedAt: new Date().toISOString(),
            logPath: path.join(globalStateDir, "bot.log"),
            instanceDir: path.join(tempDir, "clients", "bot"),
          },
        },
      },
      null,
      2,
    ),
    "utf8",
  );

  // Write project file with timeout config
  const projectDir = path.join(tempDir, "project");
  await mkdir(projectDir, { recursive: true });
  await writeFile(
    path.join(projectDir, "motion.json"),
    JSON.stringify(MOTION_PLAN),
  );
  await writeProjectConfig(path.join(tempDir, "mct-home"), projectDir, {
    project: "test",
    profiles: {},
    timeout: {
      serverReady: 5,
      clientReady: 5,
      default: options?.timeoutDefault ?? 5,
    },
  });

  return {
    async runCli(args: string[]) {
      const { stdout } = await execFileAsync(
        process.execPath,
        [path.join(cwd, "dist/index.js"), ...args],
        {
          cwd: projectDir,
          env: {
            ...process.env,
            MCT_HOME: path.join(tempDir, "mct-home"),
          },
        },
      );

      return JSON.parse(stdout) as CliResult;
    },
    async cleanup() {
      await new Promise<void>((resolve, reject) => {
        server.close((error) => {
          if (error) {
            reject(error);
            return;
          }
          resolve();
        });
      });
      await rm(tempDir, { recursive: true, force: true });
    },
  };
}

test("CLI leaf commands are fully covered by automated tests", () => {
  const actualLeafCommands = collectLeafCommands(buildProgram()).sort();
  const coveredLeafCommands = [
    ...NON_REQUEST_LEAF_COMMANDS,
    ...REQUEST_CASES.map((entry) => entry.leaf),
  ].sort();

  assert.deepEqual(coveredLeafCommands, actualLeafCommands);
});

test("CLI request commands route every leaf command to the expected action and params", async (t) => {
  const harness = await createRequestTestHarness();

  try {
    for (const entry of REQUEST_CASES) {
      await t.test(entry.leaf, async () => {
        const result = await harness.runCli(entry.argv);
        assert.equal(result.success, true);
        const echo = (
          entry.action.startsWith("motion.")
            ? result.data
            : (result.data as { data: unknown }).data
        ) as { echoedAction: string; params: Record<string, unknown> };
        assert.equal(echo.echoedAction, entry.action);
        assert.deepEqual(echo.params, entry.params);
      });
    }
  } finally {
    await harness.cleanup();
  }
});

test("GUI number key overrides the default left click", async () => {
  const harness = await createRequestTestHarness();
  try {
    const result = await harness.runCli(["gui", "click", "13", "--key", "2"]);
    assert.equal(result.success, true);
    assert.deepEqual(
      (result.data as { data: { params: unknown } }).data.params,
      { slot: 13, button: "number-2", key: 2 },
    );
  } finally {
    await harness.cleanup();
  }
});

test("CLI request commands honor explicit timeout overrides", async () => {
  const harness = await createRequestTestHarness({
    timeoutDefault: 1,
    responseDelayMs: 1500,
  });

  try {
    const chatWait = await harness.runCli([
      "chat",
      "wait",
      "--match",
      "Joined",
      "--timeout",
      "2",
    ]);
    assert.equal(chatWait.success, true);
    assert.equal(
      (chatWait.data as { data: { echoedAction: string } }).data.echoedAction,
      "chat.wait",
    );

    const waitResult = await harness.runCli(["wait", "2"]);
    assert.equal(waitResult.success, true);
    assert.equal(
      (waitResult.data as { data: { echoedAction: string } }).data.echoedAction,
      "wait.perform",
    );
  } finally {
    await harness.cleanup();
  }
});

test("client reconnect supports explicit resource-pack policies", async () => {
  const harness = await createRequestTestHarness();
  try {
    for (const policy of ["accept", "prompt", "reject"]) {
      const result = await harness.runCli([
        "client",
        "reconnect",
        "--address",
        "localhost:25565",
        "--resource-pack",
        policy,
      ]);
      assert.equal(result.success, true);
      assert.deepEqual(
        (result.data as { data: { params: unknown } }).data.params,
        {
          address: "localhost:25565",
          resourcePackPolicy: policy,
        },
      );
    }
  } finally {
    await harness.cleanup();
  }
});

test("resource-pack flags preserve absence and validate all supported client commands", async () => {
  for (const commandName of ["create", "launch", "reconnect"]) {
    const program = buildProgram();
    const client = program.commands.find(
      (command) => command.name() === "client",
    )!;
    const command = client.commands.find(
      (child) => child.name() === commandName,
    )!;
    command.exitOverride().configureOutput({ writeErr: () => {} });
    command.action(() => {});
    const positional = commandName === "reconnect" ? [] : ["bot"];
    await command.parseAsync(positional, { from: "user" });
    assert.equal(command.opts().resourcePack, undefined);
    await assert.rejects(
      command.parseAsync([...positional, "--resource-pack", "always"], {
        from: "user",
      }),
      /Allowed choices/,
    );
  }
});

test("native recording launch options belong only to client create and launch", async () => {
  for (const name of ["create", "launch"]) {
    const client = buildProgram().commands.find(
      (command) => command.name() === "client",
    )!;
    const command = client.commands.find((command) => command.name() === name)!;
    for (const option of ["width", "height", "recordFfmpeg"]) {
      assert.ok(
        command.options.some((entry) => entry.attributeName() === option),
      );
    }
  }
  for (const [flag, value] of [
    ["--width", "1920"],
    ["--height", "1080"],
    ["--record-ffmpeg", "/path/to/ffmpeg"],
  ]) {
    const client = buildProgram().commands.find(
      (command) => command.name() === "client",
    )!;
    const reconnect = client.commands.find(
      (command) => command.name() === "reconnect",
    )!;
    let called = false;
    reconnect
      .exitOverride()
      .configureOutput({ writeErr: () => {} })
      .action(() => {
        called = true;
      });
    await assert.rejects(
      reconnect.parseAsync([flag, value], { from: "user" }),
      /unknown option/,
    );
    assert.equal(called, false);
  }
});

test("client create rejects invalid recording launch config before downloading or checking Java", async () => {
  const root = await mkdtemp(
    path.join(os.tmpdir(), "mct-invalid-client-config-"),
  );
  try {
    for (const options of [
      ["--width", "1920"],
      ["--height", "0", "--width", "1920"],
      ["--width", "NaN", "--height", "1080"],
      ["--record-ffmpeg", "   "],
    ]) {
      await assert.rejects(
        execFileAsync(
          process.execPath,
          [
            path.join(process.cwd(), "dist/index.js"),
            "client",
            "create",
            "invalid",
            "--java",
            path.join(root, "missing-java"),
            ...options,
          ],
          {
            cwd: root,
            env: { ...process.env, MCT_HOME: path.join(root, "home") },
          },
        ),
        (error: unknown) => {
          const response = JSON.parse((error as { stderr: string }).stderr);
          assert.equal(response.error.code, "INVALID_PARAMS");
          return true;
        },
      );
    }
  } finally {
    await rm(root, { recursive: true, force: true });
  }
});

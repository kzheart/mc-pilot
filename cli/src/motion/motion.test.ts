import assert from "node:assert/strict";
import { spawn, spawnSync } from "node:child_process";
import { once } from "node:events";
import { mkdir, mkdtemp, readFile, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import test, { type TestContext } from "node:test";
import { fileURLToPath } from "node:url";
import { WebSocketServer, type WebSocket } from "ws";
import { MctError } from "../util/errors.js";
import { validateMotionPlan } from "./plan.js";
import { checkMotionResponse } from "./request.js";

const hold = { action: "hold", keys: ["forward", "sprint"], durationMs: 200 };
const wait = { action: "wait", durationMs: 80 };
const look = {
  action: "look",
  target: { kind: "angles", yaw: 179, pitch: -10 },
};
const use = {
  action: "use",
  target: { kind: "entity", entityId: 3, anchor: "eyes" },
  expect: "containerOpen",
};
const cursor = {
  action: "cursor",
  to: { slot: 3 },
  click: "right",
  dwellMs: 0,
};
const walk = {
  action: "walk",
  waypoints: [{ x: 1, y: 2, z: 3 }],
  sprint: true,
};
const plan = {
  steps: [{ parallel: [look, hold, wait, wait] }, walk, use, cursor],
};
const invalid = { code: "MOTION_INVALID_PLAN", exitCode: 4 };

test("all tracks, legal parallel groups, styles, defaults and explicit ids", () => {
  const parsed = validateMotionPlan(plan);
  assert.match(parsed.runId, /^[0-9a-f-]{36}$/);
  assert.equal(parsed.style, "casual");
  assert.equal(parsed.timeoutMs, 15000);
  assert.equal(parsed.recordTrace, false);
  assert.deepEqual(parsed.steps, plan.steps);
  for (const style of ["casual", "explore", "combat", "showcase"]) {
    const p = validateMotionPlan(
      { ...plan, runId: "run", style: "explore", timeoutMs: 100 },
      { style, trace: "a" },
    );
    assert.equal(p.style, style);
    assert.equal(p.runId, "run");
    assert.equal(p.recordTrace, true);
  }
  validateMotionPlan({
    steps: [
      { ...use, target: { kind: "block", x: -1, y: 2, z: 0 } },
      { ...look, target: { kind: "point", x: 2.2, y: 3, z: 4 } },
      { ...cursor, to: { x: 0, y: 1 } },
    ],
  });
});

test("reject malformed plans, unknown fields, nonfinite values and out-of-bounds numbers", () => {
  for (const value of [
    null,
    [],
    {},
    { steps: [] },
    { steps: Array(65).fill(wait) },
    ...[
      { runId: " " },
      { runId: "x".repeat(129) },
      { style: "unknown" },
      { timeoutMs: 99 },
      { timeoutMs: 120001 },
      { stallAbortMs: 0 },
      { recordTrace: 1 },
      { abortOnManualInput: null },
      { extra: true },
    ].map((extra) => ({ ...plan, ...extra })),
  ]) {
    assert.throws(() => validateMotionPlan(value), invalid);
  }
  for (const step of [
    {},
    { action: "jump" },
    { parallel: [] },
    { parallel: [wait], action: "wait" },
    { parallel: [{ parallel: [wait] }] },
    { parallel: Array(65).fill(wait) },
    { ...look, target: use.target, follow: "false" },
    { ...look, target: { kind: "angles", pitch: 0, yaw: Infinity } },
    { ...look, target: { kind: "entity", entityId: 1, anchor: "head" } },
    { ...hold, keys: ["left", "right"] },
    { ...hold, keys: ["forward", "back"] },
    { ...hold, keys: ["jump", "jump"] },
    { ...hold, keys: ["w"] },
    { ...hold, keys: [] },
    { ...wait, durationMs: 0 },
    { ...wait, durationMs: 1.5 },
    { ...wait, durationMs: 120001 },
    { ...walk, waypoints: [] },
    { ...walk, waypoints: Array(1025).fill(walk.waypoints[0]) },
    { ...walk, arriveRadius: 0 },
    { ...use, maxReach: -1 },
    { ...use, confirmTicks: 0 },
    { ...use, expect: "screenClose" },
    { ...use, target: look.target },
    { ...use, target: { kind: "block", x: 1.2, y: 2, z: 3 } },
    { ...cursor, to: { slot: -1 } },
    { ...cursor, to: { slot: 1, x: 0 } },
    { ...cursor, to: { x: -1, y: 0 } },
    { ...cursor, click: "double" },
  ]) {
    assert.throws(() => validateMotionPlan({ steps: [step] }), invalid);
  }
});

test("parallel rejects duplicate tracks including micro-tracking and walk versus hold", () => {
  for (const parallel of [
    [look, look],
    [hold, walk],
    [use, use],
    [cursor, cursor],
    [look, { ...use, microTrack: true }],
  ]) {
    assert.throws(
      () => validateMotionPlan({ steps: [{ parallel }] }),
      /conflicting track/,
    );
  }
  validateMotionPlan({ steps: [{ parallel: [look, hold, use] }] });
});

test("client errors retain diagnostics and do not corrupt successful stop/status reports", () => {
  const details = {
    message: "miss",
    interactionTriggered: true,
    completedSteps: 1,
    runId: "a",
  };
  for (const [code, exitCode] of [
    ["MOTION_INVALID_PLAN", 4],
    ["MOTION_EXPECTATION_TIMEOUT", 2],
    ["MOTION_ABORTED", 3],
    ["MOTION_UNSUPPORTED", 3],
  ]) {
    for (const error of [code, { code, message: "ignored" }]) {
      assert.throws(
        () =>
          checkMotionResponse(
            { success: false, error, details },
            "motion.play",
          ),
        (e) =>
          e instanceof MctError &&
          e.code === code &&
          e.exitCode === exitCode &&
          e.message === "miss" &&
          e.details === details,
      );
    }
  }
  assert.throws(
    () =>
      checkMotionResponse(
        { success: false, error: "INVALID_ACTION" },
        "motion.status",
      ),
    { code: "MOTION_UNSUPPORTED" },
  );
  assert.throws(() => checkMotionResponse(null, "motion.status"), {
    code: "INTERNAL_ERROR",
  });
  const data = { state: "aborted", code: "MOTION_ABORTED" };
  assert.throws(
    () => checkMotionResponse({ success: true, data }, "motion.play"),
    { code: "MOTION_ABORTED" },
  );
  assert.equal(
    checkMotionResponse({ success: true, data }, "motion.status"),
    data,
  );
  assert.equal(
    checkMotionResponse({ success: true, data }, "motion.stop"),
    data,
  );
});

const cli = fileURLToPath(new URL("../index.js", import.meta.url));
async function setup(t: TestContext) {
  const cwd = await mkdtemp(path.join(tmpdir(), "mct-motion-"));
  t.after(() => rm(cwd, { recursive: true, force: true }));
  await writeFile(path.join(cwd, "plan.json"), JSON.stringify(plan));
  return { cwd, env: { ...process.env, MCT_HOME: cwd } };
}

test("dry-run reads file or stdin offline with global client option and validates overrides", async (t) => {
  const opts = await setup(t);
  const run = (file: string, ...args: string[]) =>
    spawnSync(
      process.execPath,
      [cli, "motion", "play", file, "--dry-run", "--client", "absent", ...args],
      { ...opts, input: JSON.stringify(plan), encoding: "utf8" },
    );
  for (const file of ["-", "plan.json"]) {
    const result = run(file, "--style", "showcase", "--trace", "ignored.json");
    assert.equal(result.status, 0, result.stderr);
    const { data } = JSON.parse(result.stdout);
    assert.equal(data.dryRun, true);
    assert.equal(data.totalSteps, 4);
    assert.equal(data.totalActions, 7);
    assert.equal(data.style, "showcase");
    assert.equal(data.recordTrace, true);
  }
  await assert.rejects(readFile(path.join(opts.cwd, "ignored.json")), {
    code: "ENOENT",
  });
  assert.equal(run("-", "--style", "bad").status, 4);
  assert.equal(run("-", "--timeout", "0").status, 4);
});

async function serverFixture(t: TestContext) {
  const opts = await setup(t);
  const server = new WebSocketServer({ host: "127.0.0.1", port: 0 });
  await once(server, "listening");
  t.after(() => {
    for (const ws of server.clients) ws.terminate();
    server.close();
  });
  const address = server.address();
  assert.ok(address && typeof address === "object");
  await mkdir(path.join(opts.cwd, "state"));
  await writeFile(
    path.join(opts.cwd, "state", "clients.json"),
    JSON.stringify({
      clients: { test: { pid: process.pid, wsPort: address.port } },
    }),
  );
  function start(...args: string[]) {
    const child = spawn(
      process.execPath,
      [cli, "motion", ...args, "--client", "test"],
      { ...opts, timeout: 8000 },
    );
    let stdout = "",
      stderr = "";
    child.stdout.on("data", (chunk) => {
      stdout += chunk;
    });
    child.stderr.on("data", (chunk) => {
      stderr += chunk;
    });
    const result = once(child, "close").then(([code]) => ({
      code,
      stdout,
      stderr,
    }));
    t.after(() => {
      if (child.exitCode === null) child.kill("SIGKILL");
    });
    return { child, result };
  }
  return { server, start, cwd: opts.cwd };
}

test("CLI sends play/status/stop over sockets, exports compact traces and exits on mod failures", async (t) => {
  const { server, start, cwd } = await serverFixture(t);
  const requests: Array<{
    action: string;
    params: Record<string, unknown>;
    timeoutMs: number;
  }> = [];
  const trace = [{ kind: "frame", elapsedMs: 5 }];
  server.on("connection", (ws) =>
    ws.on("message", (data) => {
      const request = JSON.parse(data.toString());
      requests.push(request);
      const result =
        request.params.runId === "fail"
          ? {
              success: false,
              error: "MOTION_ABORTED",
              details: { abortReason: "STOPPED" },
            }
          : {
              success: true,
              data:
                request.action === "motion.play"
                  ? { state: "completed", trace }
                  : { active: false },
            };
      ws.send(JSON.stringify({ id: request.id, ...result }));
    }),
  );
  const played = await start(
    "play",
    "plan.json",
    "--trace",
    "trace.json",
    "--timeout",
    "8",
  ).result;
  assert.equal(played.code, 0, played.stderr);
  assert.deepEqual(JSON.parse(played.stdout).data, {
    state: "completed",
    traceFile: "trace.json",
    traceSamples: 1,
  });
  assert.deepEqual(
    JSON.parse(await readFile(path.join(cwd, "trace.json"), "utf8")),
    trace,
  );
  assert.equal(requests[0].timeoutMs, 8000);
  assert.equal(requests[0].params.recordTrace, true);
  assert.equal(typeof requests[0].params.runId, "string");
  for (const args of [["status"], ["stop"], ["stop", "abc"]])
    assert.equal((await start(...args).result).code, 0);
  assert.deepEqual(
    requests.slice(1).map((r) => [r.action, r.params]),
    [
      ["motion.status", {}],
      ["motion.stop", {}],
      ["motion.stop", { runId: "abc" }],
    ],
  );
  const failed = await start("stop", "fail").result;
  assert.equal(failed.code, 3);
  assert.equal(JSON.parse(failed.stderr).error.details.abortReason, "STOPPED");
});

for (const signal of ["SIGINT", "SIGTERM"] as const) {
  test(signal +
    " closes play and sends a targeted stop over a second connection", {
    skip: process.platform === "win32",
  }, async (t) => {
    const { server, start } = await serverFixture(t);
    let play: WebSocket | undefined,
      runId: string | undefined,
      stopped = false;
    const { child, result } = start("play", "plan.json");
    server.on("connection", (ws) =>
      ws.on("message", (data) => {
        const request = JSON.parse(data.toString());
        if (request.action === "motion.play") {
          play = ws;
          runId = request.params.runId;
          child.kill(signal);
        } else {
          assert.notEqual(ws, play);
          assert.equal(request.action, "motion.stop");
          assert.deepEqual(request.params, { runId });
          stopped = true;
          ws.send(
            JSON.stringify({
              id: request.id,
              success: true,
              data: { active: false },
            }),
          );
        }
      }),
    );
    const exit = await result;
    assert.equal(exit.code, signal === "SIGINT" ? 130 : 143, exit.stderr);
    assert.equal(stopped, true);
    assert.equal(play?.readyState, 3);
    assert.equal(JSON.parse(exit.stderr).error.code, "MOTION_ABORTED");
  });
}

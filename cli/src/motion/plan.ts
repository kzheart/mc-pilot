import { randomUUID } from "node:crypto";
import { MctError } from "../util/errors.js";

type Fields = Record<string, unknown>;
type Validator = (value: unknown, path: string) => void;
const intMax = 2147483647;

function invalid(path: string, reason: string): never {
  throw new MctError(
    { code: "MOTION_INVALID_PLAN", message: `${path} ${reason}` },
    4,
  );
}

function object(value: unknown, path: string): Fields {
  if (!value || typeof value !== "object" || Array.isArray(value))
    invalid(path, "must be an object");
  return value as Fields;
}

// A trailing ? marks an optional field. Reject unknown fields just like MotionPlanParser.
function fields(
  value: unknown,
  path: string,
  schema: Record<string, Validator>,
) {
  const data = object(value, path);
  for (const key of Object.keys(data)) {
    if (
      (!Object.hasOwn(schema, key) && !Object.hasOwn(schema, `${key}?`)) ||
      key.endsWith("?")
    )
      invalid(path, `has unknown field ${key}`);
  }
  for (const [field, validate] of Object.entries(schema)) {
    const optional = field.endsWith("?");
    const key = optional ? field.slice(0, -1) : field;
    if (!optional || Object.hasOwn(data, key))
      validate(data[key], `${path}.${key}`);
  }
}

function list(value: unknown, path: string, max: number): unknown[] {
  if (!Array.isArray(value) || !value.length || value.length > max)
    invalid(path, `must contain 1..${max} entries`);
  return value;
}

const choice =
  (...choices: string[]): Validator =>
  (value, path) => {
    if (typeof value !== "string" || !choices.includes(value))
      invalid(path, `must be one of ${choices.join(", ")}`);
  };
const bool: Validator = (v, p) => {
  if (typeof v !== "boolean") invalid(p, "must be boolean");
};
const finite: Validator = (v, p) => {
  if (!Number.isFinite(v)) invalid(p, "must be a finite number");
};
const positive: Validator = (v, p) => {
  finite(v, p);
  if (Number(v) <= 0) invalid(p, "must be positive");
};
const scaled: Validator = (v, p) => {
  finite(v, p);
  if (Number(v) < 0) invalid(p, "must be nonnegative");
};
const integer =
  (min: number, max: number): Validator =>
  (v, p) => {
    if (!Number.isInteger(v) || Number(v) < min || Number(v) > max)
      invalid(p, `must be an integer in ${min}..${max}`);
  };
const duration = integer(1, 120000);
const coordinate = integer(-2147483648, intMax);
const point = { x: finite, y: finite, z: finite };
const style = choice("casual", "explore", "combat", "showcase");

export function validateRunId(value: unknown): string {
  if (typeof value !== "string" || !value.trim() || value.length > 128)
    invalid("runId", "must be a nonblank string of at most 128 characters");
  return value;
}

function target(use: boolean): Validator {
  return (v, p) => {
    const kind = object(v, p).kind;
    if (kind === "entity")
      return fields(v, p, {
        kind: choice("entity"),
        entityId: coordinate,
        "anchor?": choice("eyes", "center", "feet"),
      });
    if (use)
      return fields(v, p, {
        kind: choice("block"),
        x: coordinate,
        y: coordinate,
        z: coordinate,
      });
    if (kind === "angles")
      return fields(v, p, {
        kind: choice("angles"),
        yaw: finite,
        pitch: finite,
      });
    fields(v, p, { kind: choice("point"), ...point });
  };
}

const keys: Validator = (v, p) => {
  const names = list(v, p, 7);
  const key = choice(
    "forward",
    "back",
    "left",
    "right",
    "jump",
    "sneak",
    "sprint",
  );
  for (const name of names) key(name, p);
  if (new Set(names).size !== names.length)
    invalid(p, "contains duplicate movement keys");
  if (
    (names.includes("forward") && names.includes("back")) ||
    (names.includes("left") && names.includes("right"))
  )
    invalid(p, "contains opposing movement keys");
};

function tracks(value: unknown, path: string): string[] {
  const entry = object(value, path);
  const action = entry.action;
  if (typeof action !== "string") invalid(path, "requires an action");
  const validate = (schema: Record<string, Validator>) =>
    fields(entry, path, { action: choice(action), ...schema });
  switch (action) {
    case "look":
      validate({
        target: target(false),
        "durationMs?": duration,
        "holdUntilStageEnd?": bool,
        "follow?": bool,
      });
      return ["camera"];
    case "hold":
      validate({ keys, durationMs: duration });
      return ["movement"];
    case "wait":
      validate({ durationMs: duration });
      return [];
    case "walk":
      validate({
        waypoints: (v, p) =>
          list(v, p, 1024).forEach((item, i) => {
            fields(item, `${p}[${i}]`, point);
          }),
        "sprint?": bool,
        "slowdownDistance?": positive,
        "arriveRadius?": positive,
        "stallTimeoutMs?": duration,
        "maxDurationMs?": duration,
      });
      return ["movement"];
    case "use":
      validate({
        target: target(true),
        "confirmTicks?": integer(1, intMax),
        "expect?": choice("none", "screenOpen", "containerOpen"),
        "timeoutMs?": duration,
        "maxReach?": positive,
        "microTrack?": bool,
      });
      return entry.microTrack ? ["interaction", "camera"] : ["interaction"];
    case "cursor":
      validate({
        to: (v, p) =>
          fields(
            v,
            p,
            Object.hasOwn(object(v, p), "slot")
              ? { slot: integer(0, intMax) }
              : { x: scaled, y: scaled },
          ),
        "durationMs?": duration,
        "dwellMs?": integer(0, 120000),
        "click?": choice("none", "left", "right", "middle"),
        "expect?": choice("none", "screenClose"),
      });
      return ["cursor"];
    default:
      invalid(path, `has unknown action ${action}`);
  }
}

function steps(value: unknown, path: string) {
  list(value, path, 64).forEach((step, i) => {
    const p = `${path}[${i}]`;
    if (!Object.hasOwn(object(step, p), "parallel")) {
      tracks(step, p);
      return;
    }
    fields(step, p, {
      parallel: (actions, group) => {
        const claimed = new Set<string>();
        list(actions, group, 64).forEach((action, j) => {
          for (const track of tracks(action, `${group}[${j}]`)) {
            if (claimed.has(track))
              invalid(group, `has conflicting track ${track}`);
            claimed.add(track);
          }
        });
      },
    });
  });
}

export function validateMotionPlan(
  value: unknown,
  options: { style?: string; trace?: string } = {},
) {
  const plan = object(value, "plan");
  fields(plan, "plan", {
    "runId?": validateRunId,
    "style?": style,
    "timeoutMs?": integer(100, 120000),
    "stallAbortMs?": duration,
    "abortOnManualInput?": bool,
    "recordTrace?": bool,
    steps,
  });
  if (options.style !== undefined) style(options.style, "--style");
  return {
    ...plan,
    runId: (plan.runId as string | undefined) ?? randomUUID(),
    style: options.style ?? (plan.style as string | undefined) ?? "casual",
    timeoutMs: (plan.timeoutMs as number | undefined) ?? 15000,
    recordTrace: options.trace !== undefined || plan.recordTrace === true,
    steps: plan.steps as Fields[],
  };
}

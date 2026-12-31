import { writeFile } from "node:fs/promises";
import { WebSocketClient } from "../client/WebSocketClient.js";
import { MctError } from "../util/errors.js";
import type { validateMotionPlan } from "./plan.js";

type Data = Record<string, unknown>;

function record(value: unknown): Data | undefined {
  return value && typeof value === "object" && !Array.isArray(value)
    ? (value as Data)
    : undefined;
}

export function checkMotionResponse(value: unknown, action: string): Data {
  const response = record(value);
  const data = record(response?.data);
  if (
    !response ||
    typeof response.success !== "boolean" ||
    (response.success && !data)
  ) {
    throw new MctError({
      code: "INTERNAL_ERROR",
      message: "Invalid motion response from the client mod",
    });
  }
  // stop/status can legitimately return the previous aborted report.
  if (
    response.success &&
    data &&
    !(action === "motion.play" && data.state === "aborted")
  )
    return data;
  const error = record(response.error);
  const details = response.success
    ? data
    : (record(response.details) ?? record(error?.details));
  const text = typeof response.error === "string" ? response.error : undefined;
  const code = String(
    error?.code ?? text?.split(":")[0] ?? details?.code ?? "MOTION_ABORTED",
  );
  const message = String(details?.message ?? error?.message ?? text ?? code);
  if (
    ["INVALID_ACTION", "UNKNOWN_ACTION", "UNSUPPORTED_ACTION"].includes(code)
  ) {
    throw new MctError(
      {
        code: "MOTION_UNSUPPORTED",
        message: "The running client mod does not support motion",
        details,
      },
      3,
    );
  }
  const exitCode =
    code === "TIMEOUT" || code === "MOTION_EXPECTATION_TIMEOUT"
      ? 2
      : code === "MOTION_INVALID_PLAN" || code === "INVALID_PARAMS"
        ? 4
        : 3;
  throw new MctError({ code, message, details }, exitCode);
}

export async function playMotion(
  url: string,
  plan: ReturnType<typeof validateMotionPlan>,
  timeout: number,
  traceFile?: string,
) {
  const controller = new AbortController();
  let stopping: Promise<unknown> | undefined;
  let interrupted: NodeJS.Signals | undefined;
  function stop(signal: NodeJS.Signals) {
    if (interrupted) return;
    interrupted = signal;
    // Resolve the port once. A changed default client must never receive this stop.
    stopping = new WebSocketClient(url)
      .send("motion.stop", { runId: plan.runId }, 2)
      .catch(() => undefined);
    controller.abort();
  }
  process.on("SIGINT", stop);
  process.on("SIGTERM", stop);
  let response: unknown;
  try {
    response = await new WebSocketClient(url).send(
      "motion.play",
      plan,
      timeout,
      controller.signal,
    );
  } catch (failure) {
    if (!interrupted) throw failure;
    await stopping;
    throw new MctError(
      {
        code: "MOTION_ABORTED",
        message: `Motion interrupted by ${interrupted}`,
        details: { runId: plan.runId, resultUnknown: true },
      },
      interrupted === "SIGINT" ? 130 : 143,
    );
  } finally {
    process.off("SIGINT", stop);
    process.off("SIGTERM", stop);
  }
  const report = checkMotionResponse(response, "motion.play");
  if (!traceFile) return report;
  const { trace, ...summary } = report;
  if (!Array.isArray(trace))
    throw new MctError({
      code: "INTERNAL_ERROR",
      message: "The client returned no motion trace",
      details: summary,
    });
  try {
    await writeFile(traceFile, `${JSON.stringify(trace)}\n`, "utf8");
  } catch (error) {
    throw new MctError({
      code: "INTERNAL_ERROR",
      message: `Motion completed but trace export failed: ${String(error)}`,
      details: summary,
    });
  }
  return { ...summary, traceFile, traceSamples: trace.length };
}

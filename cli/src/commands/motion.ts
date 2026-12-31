import { Command } from "commander";
import { readFile } from "node:fs/promises";
import { text } from "node:stream/consumers";

import { ClientInstanceManager } from "../instance/ClientInstanceManager.js";
import { validateMotionPlan, validateRunId } from "../motion/plan.js";
import { checkMotionResponse, playMotion } from "../motion/request.js";
import { wrapCommand } from "../util/command.js";
import { invalidParams } from "../util/errors.js";
import {
  parseJson,
  resolvePreferredClientName,
  sendClientRequest,
} from "./request-helpers.js";

interface PlayOptions {
  style?: string;
  dryRun?: boolean;
  trace?: string;
  timeout?: number;
}

export function createMotionCommand() {
  const command = new Command("motion").description(
    "Play frame- and tick-driven motion plans",
  );
  command
    .command("play <file>")
    .description("Play a JSON plan from a file or - for stdin")
    .option(
      "--style <style>",
      "Override camera style (casual, explore, combat, showcase)",
    )
    .option(
      "--dry-run",
      "Validate and summarize without connecting to a client",
    )
    .option("--trace <outputPath>", "Save the returned trace as JSON")
    .option(
      "--timeout <seconds>",
      "Request timeout (default plan timeout plus 10 seconds)",
      Number,
    )
    .action(
      wrapCommand<PlayOptions>(
        async (context, { args, options, globalOptions }) => {
          const file = args[0]!;
          const body =
            file === "-"
              ? await text(process.stdin)
              : await readFile(file, "utf8");
          const plan = validateMotionPlan(
            parseJson(body, "Motion plan"),
            options,
          );
          const timeout = options.timeout ?? plan.timeoutMs / 1000 + 10;
          if (!Number.isFinite(timeout) || timeout <= 0 || timeout > 86400)
            throw invalidParams(
              "--timeout must be positive and no greater than 86400 seconds",
            );
          if (options.trace !== undefined && !options.trace.trim())
            throw invalidParams("--trace requires a path");
          if (options.dryRun) {
            return {
              dryRun: true,
              runId: plan.runId,
              style: plan.style,
              timeoutMs: plan.timeoutMs,
              recordTrace: plan.recordTrace,
              totalSteps: plan.steps.length,
              totalActions: plan.steps.reduce(
                (sum, step) =>
                  sum +
                  (Array.isArray(step.parallel) ? step.parallel.length : 1),
                0,
              ),
            };
          }
          const name = resolvePreferredClientName(context, globalOptions);
          const client = await new ClientInstanceManager(
            context.globalState,
          ).getClient(name);
          return playMotion(
            `ws://127.0.0.1:${client.wsPort}`,
            plan,
            timeout,
            options.trace,
          );
        },
      ),
    );
  for (const op of ["status", "stop"]) {
    command
      .command(op === "status" ? "status" : "stop [runId]")
      .description(
        op === "status"
          ? "Read motion capability and current or last run"
          : "Stop the active run, optionally only if runId matches",
      )
      .action(
        wrapCommand(async (context, { args, globalOptions }) => {
          const action = `motion.${op}`;
          const params =
            args[0] === undefined ? {} : { runId: validateRunId(args[0]) };
          const response = await sendClientRequest(
            context,
            resolvePreferredClientName(context, globalOptions),
            action,
            params,
          );
          return checkMotionResponse(response, action);
        }),
      );
  }
  return command;
}

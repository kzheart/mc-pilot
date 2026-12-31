import { Command } from "commander";

import { wrapCommand } from "../util/command.js";
import type { CommandContext } from "../util/context.js";
import { invalidParams } from "../util/errors.js";
import {
  resolveScreenshotOutputPath,
  sendClientRequest,
} from "./request-helpers.js";

async function captureWithRetry(
  context: CommandContext,
  clientName: string | undefined,
  params: Record<string, unknown>,
  options: { timeout?: number; retries?: number },
) {
  const timeout = options.timeout ?? Math.max(30, context.timeout("default"));
  const retries = options.retries ?? 1;
  if (!Number.isSafeInteger(retries) || retries < 0) {
    throw invalidParams("Retry count must be a non-negative integer");
  }

  for (let attempt = 0; ; attempt++) {
    try {
      return await sendClientRequest(
        context,
        clientName,
        "capture.screenshot",
        params,
        timeout,
      );
    } catch (error) {
      // Preserve the transport error, including its exit code and request diagnostics.
      if (attempt >= retries) throw error;
      await new Promise((resolve) => setTimeout(resolve, 500));
    }
  }
}

export function createScreenshotCommand() {
  return new Command("screenshot")
    .description("Take a screenshot")
    .option(
      "--output <path>",
      "Output file path (default: project screenshot directory)",
    )
    .option("--region <region>", "Capture a sub-region, format: x,y,w,h")
    .option("--gui", "Capture the current GUI screen")
    .option(
      "--timeout <seconds>",
      "Screenshot response timeout in seconds (default 30)",
      Number,
    )
    .option(
      "--retries <count>",
      "Retry count after timeout/failure (default 1)",
      Number,
    )
    .action(
      wrapCommand(
        async (
          context,
          {
            options,
            globalOptions,
          }: {
            options: {
              output?: string;
              region?: string;
              gui?: boolean;
              timeout?: number;
              retries?: number;
            };
            globalOptions: { client?: string };
          },
        ) => {
          return captureWithRetry(
            context,
            globalOptions.client ?? context.activeProfile?.clients[0],
            {
              output: resolveScreenshotOutputPath(
                context,
                options.output,
                "screenshot",
              ),
              region: options.region,
              gui: Boolean(options.gui),
            },
            {
              timeout: options.timeout,
              retries: options.retries,
            },
          );
        },
      ),
    );
}

import { readFileSync } from "node:fs";
import { access, mkdir, rm } from "node:fs/promises";
import path from "node:path";
import process from "node:process";

import { MctError } from "../../util/errors.js";
import { CacheManager } from "../CacheManager.js";
import { copyFileIfMissing, downloadFile } from "../DownloadUtils.js";
import { proxyAwareFetch } from "../HttpClient.js";
import { detectJava } from "../JavaDetector.js";
import {
  findVariantByVersionAndLoader,
  getDefaultVariant,
  getModArtifactFileName,
  loadModVariantCatalog,
} from "../ModVariantCatalog.js";
import type { LoaderType, ModVariant } from "../types.js";
import { prepareManagedClientRuntime } from "./FabricRuntimeDownloader.js";
import { readModJarVersion } from "./ModJarVersion.js";

const GITHUB_RELEASE_BASE_URL =
  process.env.MCT_MOD_DOWNLOAD_BASE_URL ||
  "https://github.com/kzheart/mc-pilot/releases/download";

/**
 * Every release builds the mod jars from the same commit as the CLI, so this
 * CLI's own release hosts the jars matching its catalog's modVersion.
 */
const DEFAULT_MOD_RELEASE_TAG = `v${
  (
    JSON.parse(
      readFileSync(new URL("../../../package.json", import.meta.url), "utf8"),
    ) as { version: string }
  ).version
}`;

async function hasExpectedModVersion(jarPath: string, variant: ModVariant) {
  return (
    variant.modVersion === undefined ||
    (await readModJarVersion(jarPath)) === variant.modVersion
  );
}

export interface DownloadClientOptions {
  loader?: LoaderType;
  version?: string;
  forgeVersion?: string;
  dir?: string;
  name?: string;
  wsPort?: number;
  server?: string;
  instanceDir?: string;
  metaDir?: string;
  librariesDir?: string;
  assetsDir?: string;
  nativesDir?: string;
  java?: string;
}

export interface DownloadClientDependencies {
  cacheManager?: CacheManager;
  detectJavaImpl?: typeof detectJava;
  fetchImpl?: typeof fetch;
  prepareManagedRuntimeImpl?: typeof prepareManagedClientRuntime;
}

function ensureSupportedVariant(variant: ModVariant) {
  if (variant.support !== "ready" && variant.support !== "configured") {
    throw new MctError(
      {
        code: "VARIANT_NOT_BUILDABLE",
        message: `Variant ${variant.id} is not buildable yet`,
        details: {
          support: variant.support,
          validation: variant.validation,
        },
      },
      4,
    );
  }

  if (
    variant.loader === "fabric" &&
    (!variant.fabricLoaderVersion ||
      (!variant.yarnMappings && variant.mappings !== "mojang"))
  ) {
    throw new MctError(
      {
        code: "VARIANT_NOT_BUILDABLE",
        message: `Variant ${variant.id} is not buildable yet`,
        details: {
          support: variant.support,
          validation: variant.validation,
        },
      },
      4,
    );
  }

  if (variant.loader === "forge" && !variant.forgeVersion) {
    throw new MctError(
      {
        code: "VARIANT_NOT_BUILDABLE",
        message: `Variant ${variant.id} is not buildable yet`,
        details: {
          support: variant.support,
          validation: variant.validation,
        },
      },
      4,
    );
  }

  if (variant.loader === "neoforge" && !variant.neoforgeVersion) {
    throw new MctError(
      {
        code: "VARIANT_NOT_BUILDABLE",
        message: `Variant ${variant.id} is not buildable yet`,
        details: {
          support: variant.support,
          validation: variant.validation,
        },
      },
      4,
    );
  }

  if (
    variant.loader !== "fabric" &&
    variant.loader !== "forge" &&
    variant.loader !== "neoforge"
  ) {
    throw new MctError(
      {
        code: "UNSUPPORTED_LOADER",
        message: `Loader ${variant.loader} is not implemented yet`,
      },
      4,
    );
  }
}

async function artifactExists(file: string) {
  try {
    await access(file);
    return true;
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code === "ENOENT") return false;
    throw error;
  }
}

export async function resolveArtifact(
  cwd: string,
  variant: ModVariant,
  cacheManager: CacheManager,
  fetchImpl: typeof fetch = proxyAwareFetch,
) {
  const artifactFileName = getModArtifactFileName(variant);
  const gradleModule =
    variant.gradleModule ?? `version-${variant.minecraftVersion}`;
  const buildArtifactPath = variant.gradleBuild
    ? path.join(
        cwd,
        "client-mod",
        variant.gradleBuild,
        gradleModule,
        "build",
        "libs",
        artifactFileName,
      )
    : path.join(
        cwd,
        "client-mod",
        gradleModule,
        "build",
        "libs",
        artifactFileName,
      );
  const cacheArtifactPath = cacheManager.getModFile(artifactFileName);

  // 1. Check local build artifact
  if (await artifactExists(buildArtifactPath)) {
    await copyFileIfMissing(buildArtifactPath, cacheArtifactPath);
    return {
      sourcePath: buildArtifactPath,
      cachePath: cacheArtifactPath,
      artifactFileName,
      source: "local-build" as const,
    };
  }

  // 2. Check cache; jars cached by an older CLI share the file name.
  if (
    (await artifactExists(cacheArtifactPath)) &&
    (await hasExpectedModVersion(cacheArtifactPath, variant))
  ) {
    return {
      sourcePath: cacheArtifactPath,
      cachePath: cacheArtifactPath,
      artifactFileName,
      source: "cache" as const,
    };
  }

  // 3. Download from GitHub Releases
  const releaseTag =
    variant.releaseTag ??
    process.env.MCT_MOD_RELEASE_TAG ??
    DEFAULT_MOD_RELEASE_TAG;
  const downloadUrl = `${GITHUB_RELEASE_BASE_URL}/${releaseTag}/${artifactFileName}`;

  try {
    await downloadFile(downloadUrl, cacheArtifactPath, fetchImpl);
  } catch (error) {
    // Filesystem errors from the atomic cache write are not missing releases.
    if (error instanceof Error && "path" in error) throw error;
    throw new MctError(
      {
        code: "ARTIFACT_NOT_FOUND",
        message: `Could not find mod artifact for ${variant.id}. Tried local build, cache, and GitHub Releases.`,
        details: {
          localBuild: buildArtifactPath,
          cache: cacheArtifactPath,
          downloadUrl,
          releaseTag,
          ...(error instanceof MctError &&
          error.details &&
          typeof error.details === "object" &&
          "status" in error.details
            ? { downloadStatus: error.details.status }
            : {}),
          downloadError: error instanceof Error ? error.message : String(error),
        },
      },
      4,
    );
  }

  const actual = await readModJarVersion(cacheArtifactPath);
  if (variant.modVersion !== undefined && actual !== variant.modVersion) {
    await rm(cacheArtifactPath, { force: true });
    throw new MctError(
      {
        code: "ARTIFACT_VERSION_MISMATCH",
        message: `Release ${releaseTag} does not host mod ${variant.modVersion} for ${variant.id}`,
        details: {
          downloadUrl,
          releaseTag,
          expected: variant.modVersion,
          actual: actual ?? null,
        },
      },
      4,
    );
  }
  return {
    sourcePath: cacheArtifactPath,
    cachePath: cacheArtifactPath,
    artifactFileName,
    source: "github-release" as const,
  };
}

interface ClientLaunchRuntimePaths {
  instanceDir: string;
  metaDir: string;
  librariesDir: string;
  assetsDir: string;
  nativesDir?: string;
}

function resolveLaunchRuntimePaths(
  cwd: string,
  options: DownloadClientOptions,
): ClientLaunchRuntimePaths | undefined {
  const runtimePaths = {
    instanceDir: options.instanceDir,
    metaDir: options.metaDir,
    librariesDir: options.librariesDir,
    assetsDir: options.assetsDir,
    nativesDir: options.nativesDir,
  };
  const requiredEntries = Object.entries({
    instanceDir: runtimePaths.instanceDir,
    metaDir: runtimePaths.metaDir,
    librariesDir: runtimePaths.librariesDir,
    assetsDir: runtimePaths.assetsDir,
  });
  const providedRequired = requiredEntries.filter(([, value]) =>
    Boolean(value),
  );

  if (providedRequired.length === 0) {
    return undefined;
  }

  const missing = requiredEntries
    .filter(([, value]) => !value)
    .map(([key]) => key);

  if (missing.length > 0) {
    throw new MctError(
      {
        code: "INVALID_PARAMS",
        message: "Client runtime directories must be configured together",
        details: {
          missing,
        },
      },
      4,
    );
  }

  return {
    instanceDir: path.resolve(cwd, runtimePaths.instanceDir!),
    metaDir: path.resolve(cwd, runtimePaths.metaDir!),
    librariesDir: path.resolve(cwd, runtimePaths.librariesDir!),
    assetsDir: path.resolve(cwd, runtimePaths.assetsDir!),
    ...(runtimePaths.nativesDir
      ? {
          nativesDir: path.resolve(cwd, runtimePaths.nativesDir),
        }
      : {}),
  };
}

function buildLaunchArgs(
  runtimePaths: ClientLaunchRuntimePaths,
  variant: ModVariant,
) {
  if (variant.loader !== "fabric") {
    throw new MctError(
      {
        code: "INVALID_PARAMS",
        message: `Custom runtime directories are not supported for ${variant.loader} clients yet`,
      },
      4,
    );
  }

  return [
    "--instance-dir",
    runtimePaths.instanceDir,
    "--meta-dir",
    runtimePaths.metaDir,
    "--libraries-dir",
    runtimePaths.librariesDir,
    "--assets-dir",
    runtimePaths.assetsDir,
    ...(runtimePaths.nativesDir
      ? ["--natives-dir", runtimePaths.nativesDir]
      : []),
    "--minecraft-version",
    variant.minecraftVersion,
    "--fabric-loader-version",
    variant.fabricLoaderVersion ?? "0.16.14",
  ];
}

function buildManagedLaunchArgs(
  runtimeRootDir: string,
  versionId: string,
  gameDir: string,
) {
  return [
    "--runtime-root",
    runtimeRootDir,
    "--version-id",
    versionId,
    "--game-dir",
    gameDir,
  ];
}

async function ensureJavaReady(
  variant: ModVariant,
  detectJavaImpl: typeof detectJava,
  command?: string,
) {
  const result = await detectJavaImpl(command ?? "java");
  const requiredVersion = variant.javaVersion ?? 17;

  if (!result.available) {
    throw new MctError(
      {
        code: "JAVA_NOT_FOUND",
        message: `Java ${requiredVersion}+ is required for ${variant.id}`,
        details: {
          command: result.command,
        },
      },
      4,
    );
  }

  if ((result.majorVersion ?? 0) < requiredVersion) {
    throw new MctError(
      {
        code: "JAVA_VERSION_TOO_LOW",
        message: `Java ${requiredVersion}+ is required for ${variant.id}`,
        details: {
          detected: result.majorVersion,
          command: result.command,
        },
      },
      4,
    );
  }

  if (
    variant.javaVersionMax !== undefined &&
    (result.majorVersion ?? 0) > variant.javaVersionMax
  ) {
    throw new MctError(
      {
        code: "JAVA_VERSION_UNSUPPORTED",
        message: `Java ${requiredVersion}-${variant.javaVersionMax} is required for ${variant.id}`,
        details: {
          detected: result.majorVersion,
          command: result.command,
        },
      },
      4,
    );
  }

  return result;
}

export async function downloadClientModToDir(
  cwd: string,
  targetDir: string,
  options: DownloadClientOptions,
  dependencies: DownloadClientDependencies = {},
) {
  const loader = options.loader ?? "fabric";
  const cacheManager = dependencies.cacheManager ?? new CacheManager();
  const detectJavaImpl = dependencies.detectJavaImpl ?? detectJava;
  const fetchImpl = dependencies.fetchImpl ?? proxyAwareFetch;
  const prepareManagedRuntimeImpl =
    dependencies.prepareManagedRuntimeImpl ?? prepareManagedClientRuntime;
  const catalog = await loadModVariantCatalog();
  const catalogVariant = options.version
    ? findVariantByVersionAndLoader(catalog, options.version, loader)
    : loader === "fabric"
      ? getDefaultVariant(catalog)
      : undefined;

  if (!catalogVariant) {
    throw new MctError(
      {
        code: "VARIANT_NOT_FOUND",
        message: `No mod variant found for ${options.version ?? "default"} / ${loader}`,
      },
      4,
    );
  }

  if (options.forgeVersion && loader !== "forge") {
    throw new MctError(
      {
        code: "INVALID_PARAMS",
        message: "--forge-version can only be used with --loader forge",
      },
      4,
    );
  }

  if (
    options.forgeVersion &&
    !catalogVariant.forgeVersions?.includes(options.forgeVersion)
  ) {
    throw new MctError(
      {
        code: "UNSUPPORTED_LOADER_VERSION",
        message: `Forge ${options.forgeVersion} is not supported for Minecraft ${catalogVariant.minecraftVersion}`,
        details: {
          supportedVersions: catalogVariant.forgeVersions ?? [
            catalogVariant.forgeVersion,
          ],
        },
      },
      4,
    );
  }

  const variant: ModVariant = options.forgeVersion
    ? { ...catalogVariant, forgeVersion: options.forgeVersion }
    : catalogVariant;

  ensureSupportedVariant(variant);
  const java = await ensureJavaReady(variant, detectJavaImpl, options.java);

  const artifact = await resolveArtifact(cwd, variant, cacheManager, fetchImpl);
  const minecraftDir = path.join(targetDir, "minecraft");
  const modsDir = path.join(minecraftDir, "mods");
  await mkdir(minecraftDir, { recursive: true });
  await mkdir(modsDir, { recursive: true });
  const targetJarPath = path.join(modsDir, artifact.artifactFileName);
  await copyFileIfMissing(artifact.sourcePath, targetJarPath);

  const runtimePaths = resolveLaunchRuntimePaths(cwd, options);
  const managedRuntime = runtimePaths
    ? undefined
    : await prepareManagedRuntimeImpl(
        variant,
        {
          runtimeRootDir: path.join(
            cacheManager.getRootDir(),
            "client",
            "runtime",
            variant.minecraftVersion,
          ),
          gameDir: minecraftDir,
        },
        { fetchImpl },
      );
  const generatedLaunchArgs = runtimePaths
    ? buildLaunchArgs(runtimePaths, variant)
    : buildManagedLaunchArgs(
        managedRuntime!.runtimeRootDir,
        managedRuntime!.versionId,
        managedRuntime!.gameDir,
      );

  return {
    downloaded: true,
    variant,
    variantId: variant.id,
    minecraftVersion: variant.minecraftVersion,
    loader: variant.loader,
    javaCommand: java.command,
    javaVersion: java.majorVersion,
    minecraftDir,
    modsDir,
    jar: targetJarPath,
    cachePath: artifact.cachePath,
    launchArgs: generatedLaunchArgs,
    runtimeRootDir: managedRuntime?.runtimeRootDir,
    runtimeVersionId: managedRuntime?.versionId,
  };
}

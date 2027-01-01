#!/usr/bin/env node
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const nativeDir = path.dirname(fileURLToPath(import.meta.url));
const isDebug = process.argv.includes("--debug");
const profile = isDebug ? "debug" : "release";

function resolveCargoBin() {
  const homeCargo = path.join(os.homedir(), ".cargo", "bin", process.platform === "win32" ? "cargo.exe" : "cargo");
  if (fs.existsSync(homeCargo)) return homeCargo;
  return "cargo";
}

const cargoBin = resolveCargoBin();
const cargoArgs = ["build", "-p", "apsis-napi"];
if (!isDebug) cargoArgs.push("--release");

console.log(`[apsis-native] running: ${cargoBin} ${cargoArgs.join(" ")}`);
const res = spawnSync(cargoBin, cargoArgs, {
  cwd: nativeDir,
  stdio: "inherit",
  env: {
    ...process.env,
    PATH: `${path.join(os.homedir(), ".cargo", "bin")}${path.delimiter}${process.env.PATH ?? ""}`,
  },
});

if (res.status !== 0) {
  process.exit(res.status ?? 1);
}

const libName =
  process.platform === "win32"
    ? "apsis_napi.dll"
    : process.platform === "darwin"
      ? "libapsis_napi.dylib"
      : "libapsis_napi.so";

const builtPath = path.join(nativeDir, "target", profile, libName);
if (!fs.existsSync(builtPath)) {
  console.error(`[apsis-native] expected compiled library not found: ${builtPath}`);
  process.exit(1);
}

const addonName = `apsis-native.${process.platform}-${process.arch}.node`;
const destPath = path.join(nativeDir, addonName);
fs.copyFileSync(builtPath, destPath);
const sizeKb = Math.round(fs.statSync(destPath).size / 1024);
console.log(`[apsis-native] built ${addonName} (${sizeKb} KB)`);

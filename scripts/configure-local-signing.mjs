import { existsSync, realpathSync } from "node:fs";
import { homedir } from "node:os";
import { join, relative, resolve, isAbsolute } from "node:path";
import { spawnSync } from "node:child_process";

// Only non-secret metadata is persisted. Passwords are requested for each build.
const args = process.argv.slice(2);
if (args.length > 2) throw new Error("Usage: npm run configure:signing -- [keystore-path] [key-alias]");
const keystorePath = resolve(args[0] || join(homedir(), ".local-music", "release.p12"));
const keyAlias = args[1] || "local-music";
if (!existsSync(keystorePath)) throw new Error(`Signing keystore was not found: ${keystorePath}`);
const relativePath = relative(realpathSync(process.cwd()), realpathSync(keystorePath));
if (!isAbsolute(relativePath) && relativePath !== ".." && !relativePath.startsWith(`..${process.platform === "win32" ? "\\" : "/"}`)) {
    throw new Error("Keep the signing keystore outside the repository, then configure its external path.");
}
function git(args, allowed = [0]) {
    const result = spawnSync("git", args, { stdio: "ignore", windowsHide: true });
    if (result.error || !allowed.includes(result.status)) throw new Error("Could not update local signing metadata.");
}
git(["config", "--local", "--replace-all", "localmusic.signing.keystorePath", keystorePath]);
git(["config", "--local", "--replace-all", "localmusic.signing.keyAlias", keyAlias]);
// Explicit reconfiguration removes the obsolete plaintext password without reading it.
git(["config", "--local", "--unset-all", "localmusic.signing.password"], [0, 5]);
console.log("Saved the external keystore path and alias. No password is stored.");
console.log("Builds accept signing environment variables or prompt for passwords in an interactive terminal.");

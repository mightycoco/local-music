import { existsSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { homedir, tmpdir } from "node:os";
import { basename, dirname, join, resolve } from "node:path";
import { spawnSync } from "node:child_process";
import { readHidden, signedBuildTasks } from "./signing-input.mjs";

function readMetadata(name, fallback = "") {
    const result = spawnSync("git", ["config", "--local", "--get", name], {
        encoding: "utf8", windowsHide: true,
    });
    return result.status === 0 ? result.stdout.trim() : fallback;
}

const temporaryRoot = resolve(tmpdir());
let temporaryDirectory;
try {
    const tasks = signedBuildTasks(process.argv.slice(2));
    const encoded = process.env.ANDROID_KEYSTORE_BASE64?.replace(/\s/g, "");
    let keystorePath = process.env.ANDROID_KEYSTORE_PATH || readMetadata(
        "localmusic.signing.keystorePath", join(homedir(), ".local-music", "release.p12"));
    if (encoded) {
        const bytes = Buffer.from(encoded, "base64");
        if (!bytes.length || bytes.toString("base64").replace(/=+$/, "") !== encoded.replace(/=+$/, "")) {
            throw new Error("ANDROID_KEYSTORE_BASE64 is not valid base64.");
        }
        temporaryDirectory = mkdtempSync(join(temporaryRoot, "local-music-signing-"));
        keystorePath = join(temporaryDirectory, "release.p12");
        writeFileSync(keystorePath, bytes, { mode: 0o600 });
    }
    keystorePath = resolve(keystorePath);
    if (!existsSync(keystorePath)) throw new Error("Signing keystore was not found. Run npm run configure:signing with its external path.");
    // Never read localmusic.signing.password. Legacy plaintext configuration is not used.
    const storePassword = process.env.ANDROID_KEYSTORE_PASSWORD || await readHidden("Keystore password: ");
    const keyPassword = process.env.ANDROID_KEY_PASSWORD || await readHidden("Key password (Enter uses keystore password): ", true) || storePassword;
    const alias = process.env.ANDROID_KEY_ALIAS || readMetadata("localmusic.signing.keyAlias", "local-music");
    console.log(`Building signed artifacts: ${tasks.join(", ")}. Gradle verifies the shared signing certificate before packaging.`);
    const result = spawnSync(process.platform === "win32" ? "gradlew.bat" : "./gradlew",
        ["testGithubDebugUnitTest", "testPlayDebugUnitTest", ...tasks], {
            env: { ...process.env, ANDROID_KEYSTORE_PATH: keystorePath,
                ANDROID_KEYSTORE_PASSWORD: storePassword, ANDROID_KEY_PASSWORD: keyPassword,
                ANDROID_KEY_ALIAS: alias },
            stdio: "inherit", shell: process.platform === "win32", windowsHide: true,
        });
    if (result.error) throw result.error;
    process.exitCode = result.status ?? 1;
} catch (error) {
    console.error(error.message);
    process.exitCode = 1;
} finally {
    if (temporaryDirectory) {
        const cleanupPath = resolve(temporaryDirectory);
        if (dirname(cleanupPath) !== temporaryRoot || !basename(cleanupPath).startsWith("local-music-signing-")) {
            throw new Error("Refusing to remove an unexpected signing temporary directory.");
        }
        rmSync(cleanupPath, { recursive: true, force: true });
    }
}

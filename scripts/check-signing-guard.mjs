import { spawnSync } from "node:child_process";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { basename, dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

// Opt-in integration check: runs Gradle, but never uses the app's signing key.
const repository = fileURLToPath(new URL("../", import.meta.url));
const windows = process.platform === "win32";
const environment = Object.fromEntries(Object.entries(process.env).filter(([name]) =>
    !/^ANDROID_(?:KEYSTORE_|KEY_)/i.test(name)));
const testPassword = "local-music-signing-guard-test-only";
const temporaryRoot = resolve(tmpdir());
const directory = mkdtempSync(join(temporaryRoot, "local-music-signing-guard-test-"));

function run(command, args, env, shell = false) {
    const result = spawnSync(command, args, {
        cwd: repository,
        env,
        shell,
        encoding: "utf8",
        windowsHide: true,
        timeout: 600_000,
        maxBuffer: 8 * 1024 * 1024,
    });
    if (result.error) throw new Error(`Could not run signing guard check: ${result.error.message}`);
    return { status: result.status, output: `${result.stdout || ""}${result.stderr || ""}` };
}

function expectGuardFailure(env, expected, description) {
    // Fixed task and arguments only; Windows needs a shell to invoke the batch wrapper.
    const result = run(windows ? "gradlew.bat" : "./gradlew", [
        ":app:verifyProductionSigningCertificate",
        "--dependency-verification", "strict",
        "--console=plain", "--no-daemon", "--no-configuration-cache",
    ], env, windows);
    if (result.status === 0 || !expected.test(result.output)) {
        throw new Error(`Signing guard did not reject ${description} as expected (exit ${result.status}).\n${result.output}`);
    }
    console.log(`PASS: signing guard rejects ${description}.`);
}

try {
    expectGuardFailure(environment,
        /Debug and release APKs for com\.localmusic\.player require ANDROID_KEYSTORE_PATH/,
        "missing signing credentials");

    const keystore = join(directory, "test-only.p12");
    const keytoolName = windows ? "keytool.exe" : "keytool";
    const keytool = environment.JAVA_HOME ? join(environment.JAVA_HOME, "bin", keytoolName) : keytoolName;
    const generated = run(keytool, [
        "-genkeypair", "-storetype", "PKCS12", "-keystore", keystore,
        "-alias", "guard-test", "-keyalg", "RSA", "-keysize", "2048",
        "-validity", "1", "-dname", "CN=Local Music Signing Guard Test", "-noprompt",
        "-storepass:env", "SIGNING_GUARD_TEST_PASSWORD",
        "-keypass:env", "SIGNING_GUARD_TEST_PASSWORD",
    ], { ...environment, SIGNING_GUARD_TEST_PASSWORD: testPassword });
    if (generated.status !== 0) throw new Error(`Could not generate the temporary test keystore.\n${generated.output}`);

    expectGuardFailure({
        ...environment,
        ANDROID_KEYSTORE_PATH: keystore,
        ANDROID_KEYSTORE_PASSWORD: testPassword,
        ANDROID_KEY_ALIAS: "guard-test",
        ANDROID_KEY_PASSWORD: testPassword,
    }, /Signing certificate mismatch/, "a different signing certificate");
} catch (error) {
    console.error(error.message);
    process.exitCode = 1;
} finally {
    const cleanupPath = resolve(directory);
    if (dirname(cleanupPath) !== temporaryRoot || !basename(cleanupPath).startsWith("local-music-signing-guard-test-")) {
        throw new Error("Refusing to remove an unexpected signing guard test directory.");
    }
    rmSync(cleanupPath, { recursive: true, force: true });
}

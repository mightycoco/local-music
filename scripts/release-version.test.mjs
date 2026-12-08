import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtempSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { basename, dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import test from "node:test";
import { bumpAndroidVersion } from "./release-version.mjs";

const source = 'android {\n    defaultConfig {\n        versionCode = 2\n        versionName = "0.1.7"\n    }\n}\n';

test("minor release increments minor, resets patch, and increments Android version code", () => {
    const result = bumpAndroidVersion(source, "minor");
    assert.equal(result.previousVersion, "0.1.7");
    assert.equal(result.version, "0.2.0");
    assert.equal(result.versionCode, 3);
    assert.equal(result.tag, "v0.2.0");
    assert.equal(result.source, source.replace("versionCode = 2", "versionCode = 3").replace('"0.1.7"', '"0.2.0"'));
});

test("major release increments major and resets minor and patch", () => {
    const result = bumpAndroidVersion(source.replace('"0.1.7"', '"12.9.6"'), "major");
    assert.equal(result.version, "13.0.0");
    assert.equal(result.versionCode, 3);
    assert.equal(result.tag, "v13.0.0");
});

test("preserves CRLF, whitespace, comments, and unrelated version-like text", () => {
    const formatted = '// versionName = "99.0.0"\r\nval label = "versionCode = 81"\r\n\tversionCode\t=\t8 // code\r\n\tversionName = "1.2.3"  // name $1\r\n';
    assert.equal(
        bumpAndroidVersion(formatted, "minor").source,
        formatted.replace("=\t8", "=\t9").replace('"1.2.3"', '"1.3.0"'),
    );
});

test("handles a Gradle file without a final newline", () => {
    assert.equal(bumpAndroidVersion('versionCode = 1\nversionName = "0.0.1"', "major").source,
        'versionCode = 2\nversionName = "1.0.0"');
});

test("rejects unsupported release types", () => {
    for (const value of ["patch", "Minor", "", undefined, "minor\ntag=bad"]) {
        assert.throws(() => bumpAndroidVersion(source, value), /Release type/);
    }
});

test("rejects missing and ambiguous assignments instead of guessing", () => {
    for (const name of ["versionCode", "versionName"]) {
        assert.throws(() => bumpAndroidVersion(source.replace(new RegExp(`^.*${name}.*\\n`, "m"), ""), "minor"), /exactly one/);
        assert.throws(() => bumpAndroidVersion(`${source}\n${name} = otherValue\n`, "minor"), /exactly one/);
    }
});

test("rejects nonliteral or malformed version names", () => {
    for (const value of ['"v1.2.3"', '"1.2"', '"01.2.3"', '"1.2.3-beta.1"', '"1.2.3" + suffix', 'providers.gradleProperty("version").get()']) {
        assert.throws(() => bumpAndroidVersion(source.replace('"0.1.7"', value), "minor"), /literal versionName/);
    }
});

test("rejects invalid Android version codes", () => {
    for (const value of ["0", "-1", "1.5", "2_000", "02", "2 + 1", "2100000000", "999999999999999999"]) {
        assert.throws(() => bumpAndroidVersion(source.replace("versionCode = 2", `versionCode = ${value}`), "minor"), /versionCode/);
    }
});

test("allows the highest publishable incremented Android version code", () => {
    assert.equal(bumpAndroidVersion(source.replace("versionCode = 2", "versionCode = 2099999999"), "minor").versionCode, 2100000000);
});

test("rejects unsafe version components and arithmetic overflow", () => {
    for (const [version, releaseType] of [["9007199254740992.0.0", "minor"], ["0.0.9007199254740992", "major"], ["9007199254740991.0.0", "major"], ["0.9007199254740991.0", "minor"]]) {
        assert.throws(() => bumpAndroidVersion(source.replace('"0.1.7"', `"${version}"`), releaseType), /integer/);
    }
});

function fixture(t, contents = source) {
    const temporaryRoot = resolve(tmpdir());
    const directory = mkdtempSync(join(temporaryRoot, "local-music-release-test-"));
    t.after(() => {
        // Limit recursive cleanup to the temporary directory allocated by this test.
        assert.equal(dirname(directory), temporaryRoot);
        assert.ok(basename(directory).startsWith("local-music-release-test-"));
        rmSync(directory, { recursive: true, force: true });
    });
    mkdirSync(join(directory, "app"));
    const gradlePath = join(directory, "app", "build.gradle.kts");
    const outputPath = join(directory, "outputs");
    writeFileSync(gradlePath, contents);
    writeFileSync(outputPath, "existing=value\n");
    return {
        gradlePath,
        outputPath,
        run: (...args) => spawnSync(process.execPath, [fileURLToPath(new URL("./release-version.mjs", import.meta.url)), ...args], {
            cwd: directory,
            env: { ...process.env, GITHUB_OUTPUT: outputPath },
            encoding: "utf8",
            windowsHide: true,
        }),
    };
}

test("CLI updates the checked-out file and appends workflow outputs", (t) => {
    const files = fixture(t);
    const result = files.run("minor");
    assert.equal(result.status, 0, result.stderr);
    assert.equal(readFileSync(files.gradlePath, "utf8"), bumpAndroidVersion(source, "minor").source);
    assert.equal(readFileSync(files.outputPath, "utf8"), "existing=value\nprevious_version=0.1.7\nversion=0.2.0\nversion_code=3\ntag=v0.2.0\n");
    assert.match(result.stdout, /0\.1\.7 -> 0\.2\.0/);
});

test("CLI leaves source and outputs untouched for invalid arguments", (t) => {
    const files = fixture(t);
    for (const args of [[], ["patch"], ["minor", "extra"]]) {
        const result = files.run(...args);
        assert.equal(result.status, 1);
        assert.equal(readFileSync(files.gradlePath, "utf8"), source);
        assert.equal(readFileSync(files.outputPath, "utf8"), "existing=value\n");
    }
});

test("CLI leaves malformed Gradle source untouched", (t) => {
    const malformed = source.replace('"0.1.7"', "versionFromElsewhere");
    const files = fixture(t, malformed);
    const result = files.run("major");
    assert.equal(result.status, 1);
    assert.equal(readFileSync(files.gradlePath, "utf8"), malformed);
    assert.equal(readFileSync(files.outputPath, "utf8"), "existing=value\n");
});

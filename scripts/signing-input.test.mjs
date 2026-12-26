import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { signedBuildTasks, readHidden } from "./signing-input.mjs";

test("defaults to the signed GitHub APK and maps the legacy release alias", () => {
    assert.deepEqual(signedBuildTasks([]), ["assembleGithubRelease"]);
    assert.deepEqual(signedBuildTasks(["assembleRelease"]), ["assembleGithubRelease"]);
});

test("accepts only signed GitHub debug and release APK tasks", () => {
    assert.deepEqual(signedBuildTasks(["assembleDebug"]), ["assembleGithubDebug"]);
    for (const prefix of ["", "app:", ":app:"]) {
        const tasks = ["assembleGithubDebug", "assembleGithubRelease"].map(task => prefix + task);
        assert.deepEqual(signedBuildTasks(tasks), tasks);
    }
});

test("APK commands select the signed GitHub release and debug build tasks", () => {
    const { scripts } = JSON.parse(readFileSync(new URL("../package.json", import.meta.url), "utf8"));
    assert.equal(scripts["build:apk"], "node scripts/build-local-release.mjs assembleGithubRelease");
    assert.equal(scripts["build:debug"], "node scripts/build-local-release.mjs assembleGithubDebug");
    assert.equal(scripts["build:release"], "node scripts/build-local-release.mjs assembleGithubRelease");
});

test("rejects shell metacharacters and unreviewed Gradle tasks", () => {
    for (const task of ["assembleRelease & echo secret", "$(whoami)", "bundleRelease", "assemblePlayRelease", "assemblePlayDebug", "assembleRelease;", "--init-script=evil", "help", "assembleRelease\nwhoami", "assembleGithubDebug\n", "assembleGithubDebug ", "assembleGithubDevelopment", "app:assembleGithubDebug;echo secret", "", null]) {
        assert.throws(() => signedBuildTasks([task]), /Choose/);
    }
});

test("unattended signing fails without prompting or reading Git credentials", async () => {
    if (!process.stdin.isTTY) await assert.rejects(readHidden(""), /environment/);
});

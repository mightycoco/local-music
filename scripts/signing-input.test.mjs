import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { signedBuildTasks, readHidden } from "./signing-input.mjs";

test("defaults bundles to Play and maps legacy release tasks", () => {
    assert.deepEqual(signedBuildTasks([]), ["bundlePlayRelease"]);
    assert.deepEqual(signedBuildTasks(["assembleRelease", "bundleRelease"]), ["assembleGithubRelease", "bundlePlayRelease"]);
});

test("accepts signed debug APK tasks for both flavors and maps the debug alias", () => {
    assert.deepEqual(signedBuildTasks(["assembleDebug"]), ["assembleGithubDebug"]);
    for (const prefix of ["", "app:", ":app:"]) {
        const tasks = ["assembleGithubDebug", "assemblePlayDebug"].map(task => prefix + task);
        assert.deepEqual(signedBuildTasks(tasks), tasks);
    }
});

test("APK commands select the signed GitHub release and debug build tasks", () => {
    const { scripts } = JSON.parse(readFileSync(new URL("../package.json", import.meta.url), "utf8"));
    assert.equal(scripts["build:apk"], "node scripts/build-local-aab.mjs assembleGithubRelease");
    assert.equal(scripts["build:debug"], "node scripts/build-local-aab.mjs assembleGithubDebug");
    assert.equal(scripts["build:aab"], "node scripts/build-local-aab.mjs");
});

test("rejects shell metacharacters and unreviewed Gradle tasks", () => {
    for (const task of ["assembleRelease & echo secret", "$(whoami)", "assembleRelease;", "--init-script=evil", "help", "assembleRelease\nwhoami", "assembleGithubDebug\n", "assembleGithubDebug ", "assembleGithubDevelopment", "app:assembleGithubDebug;echo secret", "", null]) {
        assert.throws(() => signedBuildTasks([task]), /Choose/);
    }
});

test("unattended signing fails without prompting or reading Git credentials", async () => {
    if (!process.stdin.isTTY) await assert.rejects(readHidden(""), /environment/);
});

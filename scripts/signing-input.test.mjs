import assert from "node:assert/strict";
import test from "node:test";
import { releaseTasks, readHidden } from "./signing-input.mjs";

test("defaults bundles to Play and maps legacy release tasks", () => {
    assert.deepEqual(releaseTasks([]), ["bundlePlayRelease"]);
    assert.deepEqual(releaseTasks(["assembleRelease", "bundleRelease"]), ["assembleGithubRelease", "bundlePlayRelease"]);
});

test("rejects shell metacharacters and unreviewed Gradle tasks", () => {
    for (const task of ["assembleRelease & echo secret", "$(whoami)", "assembleRelease;", "--init-script=evil", "help", "assembleRelease\nwhoami"]) {
        assert.throws(() => releaseTasks([task]), /Choose/);
    }
});

test("unattended signing fails without prompting or reading Git credentials", async () => {
    if (!process.stdin.isTTY) await assert.rejects(readHidden(""), /environment/);
});

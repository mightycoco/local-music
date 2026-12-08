import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { basename, dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import test from "node:test";
import { collectReleaseCommits, prependReleaseSection } from "./release-changelog.mjs";

const entry = { subject: "Improve Cast startup", shortHash: "abcdef1" };

test("adds the minor release below the title while preserving earlier sections", () => {
    const old = "# Changelog\n\n## 0.1.0 - Unreleased\n\n- Existing notes\n";
    assert.equal(prependReleaseSection(old, "0.2.0", "minor", [entry]),
        "# Changelog\n\n## 0.2.0 (minor release)\n\n- Improve Cast startup (abcdef1)\n\n## 0.1.0 - Unreleased\n\n- Existing notes\n");
});

test("preserves CRLF and BOM and labels major releases", () => {
    const old = "\uFEFF# Changelog\r\n\r\n## 0.1.0\r\n\r\n- Existing notes\r\n";
    const updated = prependReleaseSection(old, "1.0.0", "major", [entry]);
    assert.equal(updated, "\uFEFF# Changelog\r\n\r\n## 1.0.0 (major release)\r\n\r\n- Improve Cast startup (abcdef1)\r\n\r\n## 0.1.0\r\n\r\n- Existing notes\r\n");
});

test("supports a titleless file or a title without a final newline", () => {
    const section = "## 1.0.0 (major release)\n\n- Improve Cast startup (abcdef1)\n";
    assert.equal(prependReleaseSection("Old notes", "1.0.0", "major", [entry]), `${section}\nOld notes`);
    assert.equal(prependReleaseSection("# Changelog", "1.0.0", "major", [entry]), `# Changelog\n\n${section}`);
    assert.equal(prependReleaseSection("", "1.0.0", "major", [entry]), section);
});

test("represents an empty commit range without inventing check-ins", () => {
    assert.match(prependReleaseSection("# Changelog\n", "0.2.0", "minor", []), /- No new check-ins since the previous release\./);
});

test("escapes commit subjects as a single plain-text Markdown bullet", () => {
    const subject = "Fix [label](url) `code` <script> &copy; *bold* \\path\n## heading";
    const updated = prependReleaseSection("", "0.2.0", "minor", [{ ...entry, subject }]);
    assert.equal(updated, "## 0.2.0 (minor release)\n\n- Fix \\[label\\]\\(url\\) \\`code\\` &lt;script&gt; &amp;copy; \\*bold\\* \\\\path \\#\\# heading (abcdef1)\n");
});

test("rejects duplicate sections without confusing a longer version", () => {
    for (const heading of ["## 0.2.0 (minor release)", "## 0.2.0 - Unreleased", "## v0.2.0", "## 0.2.0\r\n"]) {
        assert.throws(() => prependReleaseSection(`${heading}\n\nOld notes`, "0.2.0", "minor", [entry]), /already contains/);
    }
    assert.match(prependReleaseSection("## 0.2.01\n", "0.2.0", "minor", [entry]), /^## 0\.2\.0 \(minor release\)/);
});

test("rejects malformed version and release type input", () => {
    for (const version of ["v1.0.0", "1.0", "01.0.0", "1.0.0-beta", "1.0.0\n## injected", "9007199254740992.0.0"]) {
        assert.throws(() => prependReleaseSection("", version, "minor", [entry]), /stable numeric/);
    }
    for (const releaseType of ["patch", "Minor", "", "minor\n## injected"]) {
        assert.throws(() => prependReleaseSection("", "1.0.0", releaseType, [entry]), /Release type/);
    }
});

function repository(t) {
    const temporaryRoot = resolve(tmpdir());
    const directory = mkdtempSync(join(temporaryRoot, "local-music-changelog-test-"));
    t.after(() => {
        assert.equal(dirname(directory), temporaryRoot);
        assert.ok(basename(directory).startsWith("local-music-changelog-test-"));
        rmSync(directory, { recursive: true, force: true });
    });
    function git(...args) {
        const result = spawnSync("git", args, { cwd: directory, encoding: "utf8", windowsHide: true });
        assert.equal(result.status, 0, `${args.join(" ")}: ${result.stderr}`);
        return result.stdout.trim();
    }
    git("init", "-b", "main");
    git("config", "user.name", "Release test");
    git("config", "user.email", "release-test@example.invalid");
    git("config", "commit.gpgsign", "false");
    git("config", "tag.gpgsign", "false");
    git("config", "core.autocrlf", "false");
    const changelogPath = join(directory, "CHANGELOG.md");
    writeFileSync(changelogPath, "# Changelog\n\n## 0.1.0\n\n- Old notes\n");
    git("add", "CHANGELOG.md");
    git("commit", "-m", "Initial history");
    function commit(subject) {
        git("commit", "--allow-empty", "-m", subject);
        return git("rev-parse", "HEAD");
    }
    return {
        directory,
        changelogPath,
        git,
        commit,
        run: (...args) => spawnSync(process.execPath, [fileURLToPath(new URL("./release-changelog.mjs", import.meta.url)), ...args], {
            cwd: directory,
            encoding: "utf8",
            windowsHide: true,
        }),
    };
}

test("CLI lists only commits since a lightweight release tag and preserves history", (t) => {
    const repo = repository(t);
    repo.git("tag", "v0.1.0");
    const first = repo.commit("Fix Cast start");
    const second = repo.commit("Fix Cast stop");
    const before = readFileSync(repo.changelogPath, "utf8");
    const result = repo.run("0.2.0", "minor");
    assert.equal(result.status, 0, result.stderr);
    const updated = readFileSync(repo.changelogPath, "utf8");
    assert.match(updated, /^# Changelog\n\n## 0\.2\.0 \(minor release\)/);
    assert.ok(updated.includes(`- Fix Cast start (${first.slice(0, 7)})`));
    assert.ok(updated.includes(`- Fix Cast stop (${second.slice(0, 7)})`));
    assert.ok(updated.indexOf("Fix Cast start") < updated.indexOf("Fix Cast stop"));
    assert.ok(!updated.includes("Initial history"));
    assert.ok(updated.endsWith(before.slice("# Changelog\n".length)));
    assert.equal(repo.git("rev-list", "--count", "HEAD"), "3", "generation must not create a commit");
});

test("peels annotated release tags and excludes their commits", (t) => {
    const repo = repository(t);
    repo.git("tag", "-a", "v0.1.0", "-m", "First release");
    repo.commit("Next change");
    const result = collectReleaseCommits(repo.directory);
    assert.equal(result.previousTag, "v0.1.0");
    assert.deepEqual(result.commits.map(commit => commit.subject), ["Next change"]);
});

test("ignores prerelease, unrelated, and merged side-branch tags", (t) => {
    const repo = repository(t);
    repo.git("tag", "v0.1.0");
    repo.git("switch", "-c", "feature");
    repo.commit("Side-branch change");
    repo.git("tag", "-a", "v9.0.0", "-m", "Off-main release");
    repo.git("switch", "main");
    repo.commit("Main change");
    repo.git("tag", "v0.2.0-beta.1");
    repo.git("tag", "build-999");
    repo.git("merge", "--no-ff", "feature", "-m", "Merge feature");
    const result = collectReleaseCommits(repo.directory);
    assert.equal(result.previousTag, "v0.1.0");
    assert.deepEqual(new Set(result.commits.map(commit => commit.subject)), new Set(["Side-branch change", "Main change", "Merge feature"]));
    assert.equal(result.commits.at(-1).subject, "Merge feature");
});

test("selects the nearest main-history release instead of the highest tag elsewhere", (t) => {
    const repo = repository(t);
    repo.git("tag", "v9.0.0");
    repo.commit("Second release");
    repo.git("tag", "v0.2.0");
    repo.commit("Newest change");
    const result = collectReleaseCommits(repo.directory);
    assert.equal(result.previousTag, "v0.2.0");
    assert.deepEqual(result.commits.map(commit => commit.subject), ["Newest change"]);
});

test("without a release tag includes all history in the first release", (t) => {
    const repo = repository(t);
    repo.commit("First feature");
    const result = collectReleaseCommits(repo.directory);
    assert.equal(result.previousTag, null);
    assert.deepEqual(result.commits.map(commit => commit.subject), ["Initial history", "First feature"]);
    const cli = repo.run("1.0.0", "major");
    assert.equal(cli.status, 0, cli.stderr);
    assert.match(readFileSync(repo.changelogPath, "utf8"), /## 1\.0\.0 \(major release\)/);
});

test("CLI invalid arguments and duplicate release leave changelog untouched", (t) => {
    const repo = repository(t);
    const before = readFileSync(repo.changelogPath, "utf8");
    for (const args of [[], ["0.2.0"], ["0.2.0", "patch"], ["bad", "minor"], ["0.2.0", "minor", "extra"], ["0.1.0", "minor"]]) {
        const result = repo.run(...args);
        assert.equal(result.status, 1, args.join(" "));
        assert.equal(readFileSync(repo.changelogPath, "utf8"), before);
    }
});

test("a release tag at HEAD yields an empty range", (t) => {
    const repo = repository(t);
    repo.git("tag", "v0.1.0");
    assert.deepEqual(collectReleaseCommits(repo.directory), { previousTag: "v0.1.0", commits: [] });
});

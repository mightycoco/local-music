import { spawnSync } from "node:child_process";
import { readFileSync, writeFileSync } from "node:fs";
import { resolve } from "node:path";
import { pathToFileURL } from "node:url";

const STABLE_VERSION = /^(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)$/;
const COMMIT_HASH = /^[0-9a-f]{40,64}$/;

function validateRelease(version, releaseType) {
    if (typeof version !== "string" || !STABLE_VERSION.test(version) ||
        version.split(".").some(value => !Number.isSafeInteger(Number(value)))) {
        throw new Error("Release version must be a stable numeric X.Y.Z version.");
    }
    if (releaseType !== "minor" && releaseType !== "major") {
        throw new Error('Release type must be "minor" or "major".');
    }
}

function git(cwd, args, allowFailure = false) {
    const result = spawnSync("git", args, {
        cwd,
        encoding: "utf8",
        windowsHide: true,
        maxBuffer: 16 * 1024 * 1024,
    });
    if (result.error) throw result.error;
    if (result.status !== 0) {
        if (allowFailure) return null;
        throw new Error(`git ${args[0]} failed: ${result.stderr.trim()}`);
    }
    return result.stdout;
}

/** Find the last stable release on main's history, then include every new check-in. */
export function collectReleaseCommits(cwd = process.cwd()) {
    if (git(cwd, ["rev-parse", "--is-shallow-repository"]).trim() === "true") {
        throw new Error("Release changelog generation requires full Git history and tags.");
    }
    const firstParents = git(cwd, ["rev-list", "--first-parent", "HEAD"]).trim().split("\n");
    const mainHistory = new Set(firstParents);
    const tagByCommit = new Map();
    const tags = git(cwd, ["tag", "--list", "--sort=-version:refname"]).trim().split("\n");
    for (const tag of tags) {
        if (!tag.startsWith("v") || !STABLE_VERSION.test(tag.slice(1))) continue;
        // Peel annotated (including nested annotated) tags; non-commit tags are irrelevant.
        const target = git(cwd, ["rev-parse", "--verify", `refs/tags/${tag}^{commit}`], true)?.trim();
        if (target && mainHistory.has(target) && !tagByCommit.has(target)) {
            tagByCommit.set(target, tag);
        }
    }
    const previousCommit = firstParents.find(commit => tagByCommit.has(commit));
    const previousTag = previousCommit ? tagByCommit.get(previousCommit) : null;
    const range = previousTag ? `refs/tags/${previousTag}..HEAD` : "HEAD";
    const output = git(cwd, ["log", "--reverse", "--topo-order", "-z", "--format=%H%x00%h%x00%s", range, "--"]);
    const fields = output.split("\0");
    if (fields.at(-1) === "") fields.pop();
    if (fields.length % 3 !== 0) throw new Error("Unexpected Git commit log format.");
    const commits = [];
    for (let index = 0; index < fields.length; index += 3) {
        const [hash, shortHash, subject] = fields.slice(index, index + 3);
        if (!COMMIT_HASH.test(hash) || !/^[0-9a-f]{4,64}$/.test(shortHash)) {
            throw new Error("Unexpected Git commit identifier.");
        }
        commits.push({ hash, shortHash, subject });
    }
    return { previousTag, commits };
}

function escapeSubject(subject) {
    return subject
        .replace(/[\u0000-\u001f\u007f]/g, " ")
        .replace(/&/g, "&amp;")
        .replace(/</g, "&lt;")
        .replace(/>/g, "&gt;")
        .replace(/[\\`*_{}\[\]()#+.!|~\-]/g, "\\$&");
}

/** Preserve the old changelog verbatim, adding the newest release immediately below its title. */
export function prependReleaseSection(source, version, releaseType, commits) {
    validateRelease(version, releaseType);
    if (typeof source !== "string") throw new TypeError("Changelog source must be a string.");
    const escapedVersion = version.replaceAll(".", "\\.");
    if (new RegExp(`^##[ \\t]+v?${escapedVersion}(?=[ \\t\\r\\n]|$)`, "m").test(source)) {
        throw new Error(`CHANGELOG.md already contains a section for ${version}.`);
    }
    const newline = source.match(/\r\n|\n/)?.[0] ?? "\n";
    const entries = commits.length ? commits.map(commit => {
        if (typeof commit.subject !== "string" || !/^[0-9a-f]{4,64}$/.test(commit.shortHash)) {
            throw new Error("Invalid changelog commit entry.");
        }
        return `- ${escapeSubject(commit.subject)} (${commit.shortHash})`;
    }).join(newline) : "- No new check-ins since the previous release.";
    const section = `## ${version} (${releaseType} release)${newline}${newline}${entries}${newline}`;
    const title = source.match(/^\uFEFF?#[ \t]+Changelog[ \t]*(?:\r\n|\n|$)/i)?.[0];
    if (!title) return source ? `${section}${newline}${source}` : section;
    const remainder = source.slice(title.length);
    const prefix = title.endsWith("\n") ? `${title}${newline}` : `${title}${newline}${newline}`;
    const separator = remainder && !remainder.startsWith(newline) ? newline : "";
    return `${prefix}${section}${separator}${remainder}`;
}

function main() {
    const args = process.argv.slice(2);
    if (args.length !== 2) throw new Error("Usage: node scripts/release-changelog.mjs <version> minor|major");
    const [version, releaseType] = args;
    validateRelease(version, releaseType);
    const changelogPath = resolve("CHANGELOG.md");
    const source = readFileSync(changelogPath, "utf8");
    const { previousTag, commits } = collectReleaseCommits();
    const updated = prependReleaseSection(source, version, releaseType, commits);
    writeFileSync(changelogPath, updated);
    console.log(`Added ${version} (${releaseType} release): ${commits.length} check-ins ${previousTag ? `since ${previousTag}` : "from the full history"}.`);
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
    try {
        main();
    } catch (error) {
        console.error(error.message);
        process.exitCode = 1;
    }
}

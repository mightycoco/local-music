import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { basename, dirname, join, resolve } from "node:path";
import test from "node:test";

const workflow = readFileSync(new URL("../.github/workflows/release.yml", import.meta.url), "utf8").replaceAll("\r\n", "\n");
const bash = process.platform === "win32"
    ? join(process.env.ProgramFiles || "C:/Program Files", "Git", "bin", "bash.exe")
    : "bash";
const metadata = {
    ARTIFACT_ID: "123456789",
    RELEASE_TAG: "v0.2.0",
    RELEASE_VERSION: "0.2.0",
    RELEASE_COMMIT: "a".repeat(40),
};

// Extract the actual inline commands so these tests exercise the workflow's guards.
function step(name) {
    const header = `      - name: ${name}\n`;
    const start = workflow.indexOf(header);
    assert.notEqual(start, -1, `Missing workflow step: ${name}`);
    const end = workflow.indexOf("\n      - name:", start + header.length);
    return workflow.slice(start, end < 0 ? undefined : end);
}

function commands(name) {
    const source = step(name);
    const marker = "        run: |\n";
    const start = source.indexOf(marker);
    assert.notEqual(start, -1, `Missing inline commands: ${name}`);
    return source.slice(start + marker.length).split("\n").map(line => {
        assert.ok(line === "" || line.startsWith("          "), `Unexpected script indentation: ${name}`);
        return line.slice(10);
    }).join("\n");
}

function fixture(t) {
    const temporaryRoot = resolve(tmpdir());
    const directory = mkdtempSync(join(temporaryRoot, "local-music-workflow-test-"));
    t.after(() => {
        assert.equal(dirname(directory), temporaryRoot);
        assert.ok(basename(directory).startsWith("local-music-workflow-test-"));
        rmSync(directory, { recursive: true, force: true });
    });
    return {
        directory,
        write(path, contents) {
            const destination = join(directory, path);
            mkdirSync(dirname(destination), { recursive: true });
            writeFileSync(destination, contents);
        },
        run(source, overrides = {}) {
            writeFileSync(join(directory, "test.sh"), source);
            const result = spawnSync(bash, ["--noprofile", "--norc", "-e", "-o", "pipefail", "test.sh"], {
                cwd: directory,
                encoding: "utf8",
                windowsHide: true,
                env: { ...process.env, ...metadata, ...overrides },
            });
            assert.ifError(result.error);
            return { ...result, output: result.stdout + result.stderr };
        },
    };
}

test("release jobs transfer an explicit artifact ID and flatten the selected download", () => {
    assert.match(workflow, /^\s+artifact_id: \$\{\{ steps\.upload_apk\.outputs\.artifact-id \}\}$/m);
    assert.match(step("Upload APK artifact"), /^\s+id: upload_apk$/m);
    const download = step("Download tested APK");
    assert.match(download, /^\s+artifact-ids: \$\{\{ needs\.build\.outputs\.artifact_id \}\}$/m);
    assert.match(download, /^\s+merge-multiple: true$/m);
    assert.match(download, /^\s+path: dist$/m);
    assert.doesNotMatch(download, /^\s+name:/m);
    assert.ok(workflow.indexOf(step("Validate release artifact")) < workflow.indexOf(download));
});

test("release artifact validation accepts complete release metadata", t => {
    const result = fixture(t).run(commands("Validate release artifact"));
    assert.equal(result.status, 0, result.output);
});

test("release artifact validation rejects omitted or invalid IDs before downloading all artifacts", t => {
    const runner = fixture(t);
    for (const ARTIFACT_ID of ["", "0", "-1", "abc", "12,34", "1\n2"]) {
        const result = runner.run(commands("Validate release artifact"), { ARTIFACT_ID });
        assert.notEqual(result.status, 0, `Accepted artifact ID ${JSON.stringify(ARTIFACT_ID)}`);
        assert.match(result.output, /::error::/);
        assert.match(result.output, /artifact/i);
    }
});

test("release artifact validation rejects inconsistent or malformed version and commit metadata", t => {
    const runner = fixture(t);
    for (const overrides of [
        { RELEASE_TAG: "v0.3.0" },
        { RELEASE_TAG: "0.2.0" },
        { RELEASE_TAG: "v0.2.0/../other" },
        { RELEASE_TAG: "v01.2.0", RELEASE_VERSION: "01.2.0" },
        { RELEASE_TAG: "v0.2.0-beta", RELEASE_VERSION: "0.2.0-beta" },
        { RELEASE_VERSION: "" },
        { RELEASE_COMMIT: "" },
        { RELEASE_COMMIT: "a".repeat(39) },
        { RELEASE_COMMIT: "a".repeat(41) },
        { RELEASE_COMMIT: "g".repeat(40) },
    ]) {
        const result = runner.run(commands("Validate release artifact"), overrides);
        assert.notEqual(result.status, 0, `Accepted metadata ${JSON.stringify(overrides)}`);
        assert.match(result.output, /::error::/);
    }
});

const publishMocks = `
git() {
  if [[ "$*" != "-C source rev-parse HEAD" ]]; then
    echo "Unexpected git call: $*" >&2
    return 90
  fi
  printf '%s\\n' "$RELEASE_COMMIT"
}
gh() {
  printf '%s\\n' "$*" >> gh-calls.txt
  case "$*" in
    *"--json isDraft"*) printf 'false\\n' ;;
    *"--json assets"*) printf 'true\\n' ;;
    *) echo "Unexpected gh call: $*" >&2; return 90 ;;
  esac
}
`;

function publish(runner) {
    return runner.run(publishMocks + commands("Publish APK on the versioned release"));
}

test("publication explains missing and empty APKs before contacting GitHub", t => {
    for (const contents of [undefined, ""]) {
        const runner = fixture(t);
        if (contents !== undefined) runner.write("dist/local-music-v0.2.0.apk", contents);
        const result = publish(runner);
        assert.notEqual(result.status, 0);
        assert.match(result.output, /::error::/);
        assert.match(result.output, /dist\/local-music-v0\.2\.0\.apk/);
        assert.equal(existsSync(join(runner.directory, "gh-calls.txt")), false);
    }
});

test("publication reports a nested APK instead of silently failing or publishing it", t => {
    const runner = fixture(t);
    const nestedPath = "dist/local-music-v0.2.0-apk-attempt-1/local-music-v0.2.0.apk";
    runner.write(nestedPath, "fixture APK");
    const result = publish(runner);
    assert.notEqual(result.status, 0);
    assert.match(result.output, /::error::/);
    assert.ok(result.output.includes(nestedPath), result.output);
    assert.equal(existsSync(join(runner.directory, "gh-calls.txt")), false);
});

test("publication accepts the top-level APK and leaves an existing published release unchanged", t => {
    const runner = fixture(t);
    runner.write("dist/local-music-v0.2.0.apk", "fixture APK");
    const result = publish(runner);
    assert.equal(result.status, 0, result.output);
    const calls = readFileSync(join(runner.directory, "gh-calls.txt"), "utf8");
    assert.match(calls, /release view v0\.2\.0 --json isDraft/);
    assert.match(calls, /release view v0\.2\.0 --json assets/);
    assert.doesNotMatch(calls, /release (?:create|upload|edit)/);
});

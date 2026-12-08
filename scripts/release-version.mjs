import { appendFileSync, readFileSync, writeFileSync } from "node:fs";
import { resolve } from "node:path";
import { pathToFileURL } from "node:url";

const MAX_ANDROID_VERSION_CODE = 2_100_000_000;
const VERSION_COMPONENT = "(?:0|[1-9][0-9]*)";

function readLiteral(source, name, valuePattern) {
    const assignments = [...source.matchAll(new RegExp(`^[ \\t]*${name}[ \\t]*=.*$`, "gm"))];
    if (assignments.length !== 1) {
        throw new Error(`Expected exactly one ${name} assignment in app/build.gradle.kts.`);
    }
    const pattern = new RegExp(
        `^([ \\t]*${name}[ \\t]*=[ \\t]*)(${valuePattern})([ \\t]*(?://[^\\r\\n]*)?\\r?)$`,
        "m",
    );
    const match = source.match(pattern);
    if (!match) {
        throw new Error(`Expected a literal ${name} in app/build.gradle.kts.`);
    }
    return { pattern, value: match[2] };
}

/** Update the two Android version literals without reformatting the Gradle file. */
export function bumpAndroidVersion(source, releaseType) {
    if (releaseType !== "minor" && releaseType !== "major") {
        throw new Error('Release type must be "minor" or "major".');
    }
    if (typeof source !== "string") {
        throw new TypeError("Gradle source must be a string.");
    }

    const name = readLiteral(source, "versionName", `"${VERSION_COMPONENT}\\.${VERSION_COMPONENT}\\.${VERSION_COMPONENT}"`);
    const code = readLiteral(source, "versionCode", VERSION_COMPONENT);
    const previousVersion = name.value.slice(1, -1);
    const components = previousVersion.split(".").map(Number);
    if (components.some((component) => !Number.isSafeInteger(component))) {
        throw new Error("Version components must be safe non-negative integers.");
    }
    const previousCode = Number(code.value);
    const versionCode = previousCode + 1;
    if (!Number.isSafeInteger(previousCode) || previousCode < 1 || versionCode > MAX_ANDROID_VERSION_CODE) {
        throw new Error(`Incremented versionCode must be between 1 and ${MAX_ANDROID_VERSION_CODE}.`);
    }

    const [major, minor] = components;
    const next = releaseType === "major" ? [major + 1, 0, 0] : [major, minor + 1, 0];
    if (next.some((component) => !Number.isSafeInteger(component))) {
        throw new Error("Incremented version component exceeds the safe integer limit.");
    }
    const version = next.join(".");
    return {
        source: source
            .replace(name.pattern, (_line, prefix, _value, suffix) => `${prefix}"${version}"${suffix}`)
            .replace(code.pattern, (_line, prefix, _value, suffix) => `${prefix}${versionCode}${suffix}`),
        previousVersion,
        version,
        versionCode,
        tag: `v${version}`,
    };
}

function main() {
    const args = process.argv.slice(2);
    if (args.length !== 1) {
        throw new Error("Usage: node scripts/release-version.mjs minor|major");
    }
    const gradlePath = resolve("app/build.gradle.kts");
    const result = bumpAndroidVersion(readFileSync(gradlePath, "utf8"), args[0]);
    writeFileSync(gradlePath, result.source);
    if (process.env.GITHUB_OUTPUT) {
        appendFileSync(
            process.env.GITHUB_OUTPUT,
            `previous_version=${result.previousVersion}\nversion=${result.version}\nversion_code=${result.versionCode}\ntag=${result.tag}\n`,
        );
    }
    console.log(`Version ${result.previousVersion} -> ${result.version} (versionCode ${result.versionCode}, tag ${result.tag})`);
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
    try {
        main();
    } catch (error) {
        console.error(error.message);
        process.exitCode = 1;
    }
}

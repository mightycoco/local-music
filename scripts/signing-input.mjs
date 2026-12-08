export function signedBuildTasks(args) {
    const aliases = new Map([
        ["assembleRelease", "assembleGithubRelease"],
        ["bundleRelease", "bundlePlayRelease"],
        ["assembleDebug", "assembleGithubDebug"],
    ]);
    const names = ["assembleGithubRelease", "assemblePlayRelease", "bundlePlayRelease", "assembleGithubDebug", "assemblePlayDebug"];
    const allowed = new Set(names.flatMap(name => [name, `app:${name}`, `:app:${name}`]));
    const tasks = args.length ? args.map(value => aliases.get(value) ?? value) : ["bundlePlayRelease"];
    if (tasks.some(value => !allowed.has(value))) {
        throw new Error(`Choose ${names.join(", ")}.`);
    }
    return tasks;
}

export async function readHidden(prompt, allowEmpty = false) {
    if (!process.stdin.isTTY || !process.stdout.isTTY) {
        throw new Error("Signing passwords are required in the environment for unattended builds. Plaintext Git configuration is no longer supported.");
    }
    process.stdout.write(prompt);
    const wasRaw = process.stdin.isRaw;
    process.stdin.setRawMode(true);
    process.stdin.resume();
    process.stdin.setEncoding("utf8");
    return new Promise((resolve, reject) => {
        let value = "";
        const finish = (error) => {
            process.stdin.removeListener("data", onData);
            process.stdin.setRawMode(wasRaw);
            process.stdin.pause();
            process.stdout.write("\n");
            if (error) reject(error);
            else if (!allowEmpty && !value) reject(new Error("The signing password cannot be empty."));
            else resolve(value);
        };
        const onData = chunk => {
            for (const character of chunk) {
                if (character === "\u0003") return finish(new Error("Build cancelled."));
                if (character === "\r" || character === "\n") return finish();
                if (character === "\u007f" || character === "\b") value = value.slice(0, -1);
                else if (character >= " ") value += character;
            }
        };
        process.stdin.on("data", onData);
    });
}

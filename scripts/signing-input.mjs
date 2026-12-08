export function releaseTasks(args) {
    const aliases = { assembleRelease: "assembleGithubRelease", bundleRelease: "bundlePlayRelease" };
    const tasks = args.length ? args.map(value => aliases[value] || value) : ["bundlePlayRelease"];
    if (tasks.some(value => !/^(?:app:|:app:)?(?:assembleGithubRelease|bundlePlayRelease|assemblePlayRelease)$/.test(value))) {
        throw new Error("Choose assembleGithubRelease, assemblePlayRelease, or bundlePlayRelease.");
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

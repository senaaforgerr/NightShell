package dev.nightshell.terminal.discord

import java.util.Locale

/**
 * Classifies what a terminal command is doing without keeping or publishing the command itself.
 * Only the resulting [CommandKind] leaves this object.
 */
object CommandClassifier {
    private val promptMarkers = listOf("$ ", "# ", "❯ ", "➜ ", "% ")
    private val segmentSeparators = Regex("""(?:&&|\|\||;|\|)""")
    private val whitespace = Regex("""\s+""")
    private val assignment = Regex("""[A-Za-z_][A-Za-z0-9_]*=.*""")
    private val wrappers = setOf(
        "sudo", "command", "builtin", "env", "time", "nohup", "exec", "nice", "ionice",
    )

    fun classify(line: String): CommandKind {
        val text = commandText(line) ?: return CommandKind.NONE
        var sawRun = false
        for (segment in text.split(segmentSeparators)) {
            when (classifySegment(segment)) {
                CommandKind.BUILD -> return CommandKind.BUILD
                CommandKind.RUN -> sawRun = true
                CommandKind.NONE -> Unit
            }
        }
        return if (sawRun) CommandKind.RUN else CommandKind.NONE
    }

    private fun commandText(line: String): String? {
        var text = line.trim()
        if (text.isEmpty()) return null
        var cut = -1
        for (marker in promptMarkers) {
            val index = text.indexOf(marker)
            if (index >= 0 && (cut < 0 || index < cut)) cut = index
        }
        if (cut >= 0) text = text.substring(cut + 2)
        return text.trim().ifEmpty { null }
    }

    private fun classifySegment(segment: String): CommandKind {
        val tokens = tokens(segment)
        if (tokens.isEmpty()) return CommandKind.NONE

        val rawCommand = tokens.first()
        val name = rawCommand.trim('\'', '"').substringAfterLast('/').lowercase(Locale.ROOT)
        val args = tokens.drop(1).map { it.trim('\'', '"').lowercase(Locale.ROOT) }

        if ((rawCommand.startsWith("./") || rawCommand.startsWith("../")) &&
            name !in setOf("gradlew", "mvnw")
        ) {
            return CommandKind.RUN
        }

        return when (name) {
            "make", "gmake", "ninja", "scons", "bazel", "buck", "xcodebuild",
            "cmake", "meson", "gradle", "gradlew", "mvn", "mvnw"
            -> CommandKind.BUILD

            "cargo" -> when (args.firstOrNull()) {
                "run" -> CommandKind.RUN
                "build", "check", "test", "clippy", "bench", "doc", "install" -> CommandKind.BUILD
                else -> CommandKind.NONE
            }

            "go" -> when (args.firstOrNull()) {
                "run" -> CommandKind.RUN
                "build", "test", "vet", "generate", "install" -> CommandKind.BUILD
                else -> CommandKind.NONE
            }

            "dotnet" -> when (args.firstOrNull()) {
                "run" -> CommandKind.RUN
                "build", "test", "publish", "pack", "restore" -> CommandKind.BUILD
                else -> CommandKind.NONE
            }

            "flutter", "dart" -> when (args.firstOrNull()) {
                "run" -> CommandKind.RUN
                "build", "test", "pub" -> CommandKind.BUILD
                else -> CommandKind.NONE
            }

            "swift" -> when (args.firstOrNull()) {
                "run" -> CommandKind.RUN
                "build", "test" -> CommandKind.BUILD
                else -> CommandKind.NONE
            }

            "zig" -> when (args.firstOrNull()) {
                "run" -> CommandKind.RUN
                "build", "build-exe", "build-lib", "test" -> CommandKind.BUILD
                else -> CommandKind.NONE
            }

            "npm", "pnpm", "yarn", "bun" -> classifyPackageManager(args)

            "node", "deno", "ts-node", "tsx", "nodemon", "bunx" -> CommandKind.RUN

            "vite" -> if (args.firstOrNull() == "build") CommandKind.BUILD else CommandKind.RUN
            "webpack", "rollup", "esbuild", "tsc" -> CommandKind.BUILD

            "python", "python3", "pypy", "pypy3", "ruby", "php", "perl", "lua", "luajit",
            "rscript", "julia", "java", "kotlin", "scala", "wine", "qemu", "qemu-system-x86_64"
            -> CommandKind.RUN

            "gcc", "g++", "cc", "c++", "clang", "clang++", "rustc", "kotlinc", "javac", "swiftc"
            -> CommandKind.BUILD

            "docker", "podman" -> when (args.firstOrNull()) {
                "build" -> CommandKind.BUILD
                "run", "up" -> CommandKind.RUN
                "compose" -> when (args.getOrNull(1)) {
                    "build" -> CommandKind.BUILD
                    "up", "run" -> CommandKind.RUN
                    else -> CommandKind.NONE
                }
                else -> CommandKind.NONE
            }

            "bash", "sh", "zsh", "fish", "dash" ->
                if (args.isNotEmpty()) CommandKind.RUN else CommandKind.NONE

            else -> CommandKind.NONE
        }
    }

    private fun classifyPackageManager(args: List<String>): CommandKind {
        if (args.isEmpty()) return CommandKind.NONE
        return when (args.first()) {
            "start", "dev", "serve" -> CommandKind.RUN
            "build", "test" -> CommandKind.BUILD
            "run" -> when (args.getOrNull(1)) {
                "build", "test" -> CommandKind.BUILD
                "dev", "start", "serve" -> CommandKind.RUN
                else -> CommandKind.NONE
            }
            else -> CommandKind.NONE
        }
    }

    private fun tokens(segment: String): List<String> {
        val parts = segment.trim().split(whitespace).filter { it.isNotEmpty() }
        var index = 0
        while (index < parts.size) {
            val token = parts[index].trim('\'', '"')
            if (token.startsWith("-") || token in wrappers || assignment.matches(token)) {
                index++
                continue
            }
            break
        }
        return parts.drop(index).map { it.trim('\'', '"') }.filter { it.isNotEmpty() }
    }
}

package dev.nightshell.terminal.discord

import org.junit.Assert.assertEquals
import org.junit.Test

class CommandClassifierTest {
    @Test
    fun `classifies build tools`() {
        assertEquals(CommandKind.BUILD, CommandClassifier.classify("make -j8"))
        assertEquals(CommandKind.BUILD, CommandClassifier.classify("cmake --build build"))
        assertEquals(CommandKind.BUILD, CommandClassifier.classify("./gradlew assembleDebug"))
        assertEquals(CommandKind.BUILD, CommandClassifier.classify("cargo build --release"))
        assertEquals(CommandKind.BUILD, CommandClassifier.classify("go test ./..."))
        assertEquals(CommandKind.BUILD, CommandClassifier.classify("npm run build"))
        assertEquals(CommandKind.BUILD, CommandClassifier.classify("docker compose build"))
    }

    @Test
    fun `classifies run commands`() {
        assertEquals(CommandKind.RUN, CommandClassifier.classify("./main"))
        assertEquals(CommandKind.RUN, CommandClassifier.classify("python3 app.py"))
        assertEquals(CommandKind.RUN, CommandClassifier.classify("cargo run"))
        assertEquals(CommandKind.RUN, CommandClassifier.classify("npm start"))
        assertEquals(CommandKind.RUN, CommandClassifier.classify("node server.js"))
        assertEquals(CommandKind.RUN, CommandClassifier.classify("docker compose up"))
    }

    @Test
    fun `ignores unrelated commands`() {
        assertEquals(CommandKind.NONE, CommandClassifier.classify("ls -la"))
        assertEquals(CommandKind.NONE, CommandClassifier.classify("git status"))
        assertEquals(CommandKind.NONE, CommandClassifier.classify("echo hello"))
        assertEquals(CommandKind.NONE, CommandClassifier.classify("cargo metadata"))
        assertEquals(CommandKind.NONE, CommandClassifier.classify(""))
    }

    @Test
    fun `strips common prompts`() {
        assertEquals(CommandKind.BUILD, CommandClassifier.classify("user@host:~/project$ make"))
        assertEquals(CommandKind.BUILD, CommandClassifier.classify("root@host:/# cargo build"))
        assertEquals(CommandKind.RUN, CommandClassifier.classify("➜ ./app"))
    }

    @Test
    fun `handles wrappers and environment assignments`() {
        assertEquals(CommandKind.BUILD, CommandClassifier.classify("sudo env CC=clang make"))
        assertEquals(CommandKind.RUN, CommandClassifier.classify("env DEBUG=1 ./server"))
    }

    @Test
    fun `compound commands keep the strongest classification`() {
        assertEquals(CommandKind.BUILD, CommandClassifier.classify("cd build && make"))
        assertEquals(CommandKind.BUILD, CommandClassifier.classify("npm test; ./app"))
        assertEquals(CommandKind.RUN, CommandClassifier.classify("ls && ./app"))
    }

    @Test
    fun `does not classify a path containing build as a build command`() {
        assertEquals(CommandKind.NONE, CommandClassifier.classify("cd build"))
        assertEquals(CommandKind.NONE, CommandClassifier.classify("cat build.log"))
    }
}

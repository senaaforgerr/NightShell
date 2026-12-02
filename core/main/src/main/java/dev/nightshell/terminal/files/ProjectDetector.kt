package dev.nightshell.terminal.files

import java.io.File
import java.util.LinkedHashMap

data class ProjectInfo(
    val framework: String,
    val manifest: String,
    val icon: String?
)

/**
 * Framework detection only reads project manifests. A file extension never decides a
 * framework, so "main.py" stays Python instead of being guessed as Flask.
 */
object ProjectDetector {

    private const val MAX_CACHE_ENTRIES = 256
    private const val MAX_PROJECT_CHILDREN = 4_000
    private const val MAX_MANIFEST_BYTES = 256 * 1024

    private data class Rule(val needle: String, val framework: String, val icon: String? = null)

    private data class ManifestSpec(
        val name: String,
        val suffix: Boolean,
        val language: String,
        val icon: String,
        val rules: List<Rule>
    )

    private data class CacheEntry(val modified: Long, val info: ProjectInfo?)

    private val cache = object : LinkedHashMap<String, CacheEntry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }
    private val cacheLock = Any()

    private val jsRules = listOf(
        Rule("react-native", "React Native", "react"),
        Rule("\"react\"", "React", "react"),
        Rule("react-dom", "React", "react"),
        Rule("\"vue\"", "Vue", "vue"),
        Rule("@angular/core", "Angular", "angular"),
        Rule("svelte", "Svelte", "svelte"),
        Rule("solid-js", "Solid"),
        Rule("preact", "Preact"),
        Rule("@builder.io/qwik", "Qwik"),
        Rule("ember-source", "Ember"),
        Rule("mithril", "Mithril"),
        Rule("backbone", "Backbone"),
        Rule("knockout", "Knockout"),
        Rule("alpinejs", "Alpine.js"),
        Rule("\"lit\"", "Lit"),
        Rule("htmx.org", "htmx"),
        Rule("@hotwired/stimulus", "Stimulus"),
        Rule("jquery", "jQuery"),
        Rule("\"next\"", "Next.js", "next"),
        Rule("nuxt", "Nuxt", "nuxt"),
        Rule("\"astro\"", "Astro", "astro"),
        Rule("@remix-run", "Remix", "remix"),
        Rule("@ionic/", "Ionic", "ionic"),
        Rule("@capacitor/core", "Capacitor", "capacitor"),
        Rule("\"expo\"", "Expo", "expo"),
        Rule("@nativescript/core", "NativeScript"),
        Rule("bootstrap", "Bootstrap"),
        Rule("tailwindcss", "Tailwind CSS", "tailwindcss"),
        Rule("bulma", "Bulma"),
        Rule("foundation-sites", "Foundation"),
        Rule("materialize-css", "Materialize"),
        Rule("@mui/material", "MUI"),
        Rule("@chakra-ui", "Chakra UI"),
        Rule("shadcn", "shadcn/ui"),
        Rule("express", "Express"),
        Rule("fastify", "Fastify"),
        Rule("\"koa\"", "Koa"),
        Rule("\"hono\"", "Hono"),
        Rule("@nestjs/core", "NestJS"),
        Rule("@oak/oak", "Oak"),
        Rule("elysia", "Elysia"),
        Rule("adonis", "AdonisJS"),
        Rule("@trpc/server", "tRPC"),
        Rule("@apollo/server", "Apollo", "apollo"),
        Rule("socket.io", "Socket.IO"),
        Rule("commander", "Commander"),
        Rule("\"jest\"", "Jest", "jest"),
        Rule("vitest", "Vitest", "vitest"),
        Rule("cypress", "Cypress", "cypress"),
        Rule("playwright", "Playwright", "playwright"),
        Rule("mocha", "Mocha", "mocha"),
        Rule("electron", "Electron"),
        Rule("@tauri-apps", "Tauri", "tauri"),
        Rule("phaser", "Phaser"),
        Rule("three", "Three.js"),
        Rule("pixi.js", "PixiJS"),
        Rule("@babylonjs", "Babylon.js"),
        Rule("typescript", "TypeScript")
    )

    private val pythonRules = listOf(
        Rule("fastapi", "FastAPI"),
        Rule("flask", "Flask"),
        Rule("django", "Django", "django"),
        Rule("tornado", "Tornado"),
        Rule("bottle", "Bottle"),
        Rule("pyramid", "Pyramid"),
        Rule("sanic", "Sanic"),
        Rule("starlette", "Starlette"),
        Rule("aiohttp", "aiohttp"),
        Rule("falcon", "Falcon"),
        Rule("litestar", "Litestar"),
        Rule("cherrypy", "CherryPy"),
        Rule("streamlit", "Streamlit"),
        Rule("gradio", "Gradio"),
        Rule("nicegui", "NiceGUI"),
        Rule("dash", "Dash"),
        Rule("reflex", "Reflex"),
        Rule("flet", "Flet"),
        Rule("textual", "Textual"),
        Rule("kivy", "Kivy"),
        Rule("pyside", "PySide"),
        Rule("pyqt", "PyQt"),
        Rule("pygame", "Pygame"),
        Rule("typer", "Typer"),
        Rule("click", "Click"),
        Rule("torch", "PyTorch", "pytorch"),
        Rule("tensorflow", "TensorFlow"),
        Rule("keras", "Keras"),
        Rule("jax", "JAX"),
        Rule("scikit-learn", "scikit-learn"),
        Rule("pandas", "Pandas"),
        Rule("numpy", "NumPy"),
        Rule("transformers", "HuggingFace"),
        Rule("langchain", "LangChain"),
        Rule("pytest", "Pytest")
    )

    private val rustRules = listOf(
        Rule("axum", "Axum"),
        Rule("actix-web", "Actix"),
        Rule("rocket", "Rocket"),
        Rule("warp", "Warp"),
        Rule("leptos", "Leptos"),
        Rule("yew", "Yew"),
        Rule("dioxus", "Dioxus"),
        Rule("bevy", "Bevy"),
        Rule("clap", "Clap"),
        Rule("egui", "egui"),
        Rule("tokio", "Tokio"),
        Rule("tauri", "Tauri", "tauri")
    )

    private val goRules = listOf(
        Rule("gin-gonic/gin", "Gin"),
        Rule("gofiber/fiber", "Fiber"),
        Rule("labstack/echo", "Echo"),
        Rule("go-chi/chi", "Chi"),
        Rule("spf13/cobra", "Cobra"),
        Rule("wailsapp/wails", "Wails"),
        Rule("hajimehoshi/ebiten", "Ebiten")
    )

    private val rubyRules = listOf(
        Rule("rails", "Rails"),
        Rule("sinatra", "Sinatra"),
        Rule("hanami", "Hanami"),
        Rule("grape", "Grape"),
        Rule("roda", "Roda"),
        Rule("rspec", "RSpec")
    )

    private val phpRules = listOf(
        Rule("laravel/framework", "Laravel", "laravel"),
        Rule("symfony/", "Symfony"),
        Rule("slim/slim", "Slim"),
        Rule("codeigniter4", "CodeIgniter"),
        Rule("cakephp", "CakePHP"),
        Rule("yiisoft", "Yii"),
        Rule("livewire", "Livewire"),
        Rule("wordpress", "WordPress"),
        Rule("phpunit", "PHPUnit")
    )

    private val jvmRules = listOf(
        Rule("spring-boot", "Spring Boot"),
        Rule("quarkus", "Quarkus"),
        Rule("micronaut", "Micronaut"),
        Rule("vertx", "Vert.x"),
        Rule("javafx", "JavaFX"),
        Rule("jakarta.servlet", "Servlet"),
        Rule("androidx.activity", "Android", "android"),
        Rule("androidx.compose", "Jetpack Compose", "android"),
        Rule("compose", "Jetpack Compose", "android"),
        Rule("ktor", "Ktor"),
        Rule("kotlin(\"multiplatform\")", "Kotlin Multiplatform", "kotlin"),
        Rule("junit", "JUnit")
    )

    private val dotnetRules = listOf(
        Rule("microsoft.aspnetcore", "ASP.NET"),
        Rule("blazor", "Blazor"),
        Rule("maui", "MAUI"),
        Rule("useWPF", "WPF"),
        Rule("avalonia", "Avalonia"),
        Rule("usewindowsforms", "WinForms"),
        Rule("unityengine", "Unity", "unity"),
        Rule("signalr", "SignalR"),
        Rule("entityframeworkcore", "EF Core")
    )

    private val dartRules = listOf(
        Rule("flutter", "Flutter"),
        Rule("shelf", "Shelf"),
        Rule("dart_frog", "Dart Frog"),
        Rule("flame", "Flame")
    )

    private val elixirRules = listOf(
        Rule("phoenix_live_view", "LiveView"),
        Rule("phoenix", "Phoenix"),
        Rule("plug", "Plug")
    )

    private val specs = listOf(
        ManifestSpec("package.json", false, "Node.js", "nodejs", jsRules),
        ManifestSpec("pyproject.toml", false, "Python", "python", pythonRules),
        ManifestSpec("requirements.txt", false, "Python", "python", pythonRules),
        ManifestSpec("setup.py", false, "Python", "python", pythonRules),
        ManifestSpec("Pipfile", false, "Python", "python", pythonRules),
        ManifestSpec("Cargo.toml", false, "Rust", "rust", rustRules),
        ManifestSpec("go.mod", false, "Go", "go", goRules),
        ManifestSpec("Gemfile", false, "Ruby", "ruby", rubyRules),
        ManifestSpec("composer.json", false, "PHP", "php", phpRules),
        ManifestSpec("pom.xml", false, "Java", "java", jvmRules),
        ManifestSpec("build.gradle", false, "Gradle", "gradle", jvmRules),
        ManifestSpec("build.gradle.kts", false, "Gradle", "gradle", jvmRules),
        ManifestSpec(".csproj", true, "C#", "csharp", dotnetRules),
        ManifestSpec("pubspec.yaml", false, "Dart", "dart", dartRules),
        ManifestSpec("mix.exs", false, "Elixir", "elixir", elixirRules),
        ManifestSpec("rebar.config", false, "Erlang", "erlang", listOf(Rule("cowboy", "Cowboy"))),
        ManifestSpec(".cabal", true, "Haskell", "haskell", listOf(
            Rule("scotty", "Scotty"), Rule("servant", "Servant"), Rule("yesod", "Yesod")
        )),
        ManifestSpec("stack.yaml", false, "Haskell", "haskell", listOf(
            Rule("scotty", "Scotty"), Rule("servant", "Servant"), Rule("yesod", "Yesod")
        )),
        ManifestSpec("build.sbt", false, "Scala", "scala", listOf(
            Rule("play", "Play"), Rule("akka-http", "Akka HTTP"),
            Rule("scalatra", "Scalatra"), Rule("http4s", "http4s")
        )),
        ManifestSpec("project.clj", false, "Clojure", "clojure", listOf(
            Rule("ring", "Ring"), Rule("compojure", "Compojure"), Rule("clojurescript", "ClojureScript")
        )),
        ManifestSpec("deps.edn", false, "Clojure", "clojure", listOf(
            Rule("ring", "Ring"), Rule("compojure", "Compojure"), Rule("clojurescript", "ClojureScript")
        )),
        ManifestSpec("Project.toml", false, "Julia", "julia", listOf(
            Rule("genie", "Genie"), Rule("oxygen", "Oxygen"), Rule("pluto", "Pluto")
        )),
        ManifestSpec(".nimble", true, "Nim", "nim", listOf(
            Rule("jester", "Jester"), Rule("karax", "Karax")
        )),
        ManifestSpec("shard.yml", false, "Crystal", "crystal", listOf(
            Rule("kemal", "Kemal"), Rule("amber", "Amber")
        )),
        ManifestSpec("Package.swift", false, "Swift", "swift", listOf(
            Rule("vapor", "Vapor"), Rule("hummingbird", "Hummingbird"),
            Rule("uikit", "UIKit"), Rule("swiftui", "SwiftUI")
        )),
        ManifestSpec("dune-project", false, "OCaml", "ocaml", listOf(Rule("dream", "Dream"))),
        ManifestSpec("dub.json", false, "D", "d", listOf(Rule("vibe-d", "vibe.d"))),
        ManifestSpec("dub.sdl", false, "D", "d", listOf(Rule("vibe-d", "vibe.d"))),
        ManifestSpec("DESCRIPTION", false, "R", "r", listOf(Rule("shiny", "Shiny"), Rule("plumber", "Plumber"))),
        ManifestSpec("CMakeLists.txt", false, "CMake", "cmake", listOf(
            Rule("mongoose", "Mongoose"), Rule("gtk", "GTK"), Rule("raylib", "raylib"),
            Rule("sdl2", "SDL2"), Rule("crow", "Crow"), Rule("drogon", "Drogon"),
            Rule("qt", "Qt"), Rule("sfml", "SFML"), Rule("imgui", "Dear ImGui")
        )),
        ManifestSpec(".rockspec", true, "Lua", "lua", listOf(
            Rule("love", "LÖVE2D"), Rule("lapis", "Lapis"), Rule("openresty", "OpenResty"),
            Rule("lor", "Lor"), Rule("solar2d", "Solar2D"), Rule("defold", "Defold"),
            Rule("kong", "Kong"), Rule("neovim", "Neovim"), Rule("hammerspoon", "Hammerspoon"),
            Rule("awesome", "AwesomeWM"), Rule("roblox", "Roblox")
        )),
        ManifestSpec("nginx.conf", false, "Nginx", "nginx", listOf(Rule("lua", "OpenResty", "nginx"))),
        ManifestSpec("init.lua", false, "Lua", "lua", listOf(
            Rule("love", "LÖVE2D"), Rule("neovim", "Neovim"), Rule("awesome", "AwesomeWM")
        ))
    )

    fun detect(directory: File): ProjectInfo? {
        if (!directory.isDirectory) return null
        val path = directory.absolutePath
        val modified = directory.lastModified()
        synchronized(cacheLock) {
            val cached = cache[path]
            if (cached != null && cached.modified == modified) return cached.info
        }
        val info = detectUncached(directory)
        synchronized(cacheLock) { cache[path] = CacheEntry(modified, info) }
        return info
    }

    private fun detectUncached(directory: File): ProjectInfo? {
        val names = directory.list() ?: return null
        if (names.size > MAX_PROJECT_CHILDREN) return null
        val nameSet = names.toHashSet()
        for (spec in specs) {
            val manifestName = if (spec.suffix) {
                names.firstOrNull { it.endsWith(spec.name) }
            } else {
                if (spec.name in nameSet) spec.name else null
            } ?: continue
            val manifest = File(directory, manifestName)
            if (!manifest.isFile) continue
            val content = readCapped(manifest, MAX_MANIFEST_BYTES)
            val match = spec.rules.firstOrNull { content.contains(it.needle, ignoreCase = true) }
            return if (match != null) {
                ProjectInfo(match.framework, manifest.name, match.icon ?: spec.icon)
            } else {
                ProjectInfo(spec.language, manifest.name, spec.icon)
            }
        }
        return null
    }

    private fun readCapped(file: File, limit: Int): String = runCatching {
        val length = file.length().coerceAtMost(limit.toLong()).toInt()
        if (length == 0) return@runCatching ""
        val buffer = ByteArray(length)
        file.inputStream().use { input ->
            var offset = 0
            while (offset < buffer.size) {
                val read = input.read(buffer, offset, buffer.size - offset)
                if (read <= 0) break
                offset += read
            }
            String(buffer, 0, offset, Charsets.UTF_8)
        }
    }.getOrDefault("")
}

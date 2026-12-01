package dev.nightshell.terminal.files

data class LanguageSpec(
    val id: String,
    val displayName: String,
    val keywords: Set<String>,
    val types: Set<String> = emptySet(),
    val lineComment: String? = null,
    val blockCommentStart: String? = null,
    val blockCommentEnd: String? = null,
    val stringDelimiters: Set<Char> = setOf('"', '\''),
    val tripleQuoted: Boolean = false,
    val identifierStart: String = "_$@"
)

object Languages {

    private fun keywords(text: String): Set<String> =
        text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toSet()

    private val python = LanguageSpec(
        id = "python",
        displayName = "Python",
        keywords = keywords(
            "def class return if elif else for while import from as pass break continue try except " +
                "finally raise with lambda global nonlocal assert yield del in is not and or None True " +
                "False async await match case"
        ),
        types = keywords("int str float bool list dict set tuple bytes object Exception"),
        lineComment = "#",
        tripleQuoted = true
    )

    private val java = LanguageSpec(
        id = "java",
        displayName = "Java",
        keywords = keywords(
            "abstract assert break case catch class const continue default do else enum extends final " +
                "finally for goto if implements import instanceof interface native new package private " +
                "protected public return static strictfp super switch synchronized this throw throws " +
                "transient try void volatile while var record sealed permits yield true false null"
        ),
        types = keywords(
            "boolean byte char double float int long short String Object List Map Set Integer Long Double " +
                "Boolean Character Exception RuntimeException"
        ),
        lineComment = "//",
        blockCommentStart = "/*",
        blockCommentEnd = "*/"
    )

    private val kotlin = LanguageSpec(
        id = "kotlin",
        displayName = "Kotlin",
        keywords = keywords(
            "as break class continue do else false for fun if in interface is null object package return " +
                "super this throw true try typealias typeof val var when while by catch constructor " +
                "delegate dynamic field file finally get import init param property receiver set setparam " +
                "where actual abstract annotation companion const crossinline data enum expect external " +
                "final infix inline inner internal lateinit noinline open operator out override private " +
                "protected public reified sealed suspend tailrec vararg"
        ),
        types = keywords(
            "Int Long Short Byte Double Float Boolean Char String Any Unit Nothing List Map Set Array " +
                "MutableList MutableMap MutableSet Throwable Exception"
        ),
        lineComment = "//",
        blockCommentStart = "/*",
        blockCommentEnd = "*/"
    )

    private val javascript = LanguageSpec(
        id = "javascript",
        displayName = "JavaScript",
        keywords = keywords(
            "break case catch class const continue debugger default delete do else export extends finally " +
                "for function if import in instanceof let new return super switch this throw try typeof var " +
                "void while with yield async await of static get set true false null undefined"
        ),
        types = keywords("Array Object String Number Boolean Promise Map Set Date RegExp JSON"),
        lineComment = "//",
        blockCommentStart = "/*",
        blockCommentEnd = "*/"
    )

    private val typescript = javascript.copy(
        id = "typescript",
        displayName = "TypeScript",
        keywords = javascript.keywords + keywords(
            "interface type enum implements namespace declare readonly public private protected abstract as from"
        ),
        types = javascript.types + keywords("any unknown never void")
    )

    private val c = LanguageSpec(
        id = "c",
        displayName = "C",
        keywords = keywords(
            "auto break case char const continue default do double else enum extern float for goto if " +
                "inline int long register restrict return short signed sizeof static struct switch typedef " +
                "union unsigned void volatile while _Bool true false"
        ),
        types = keywords("size_t int8_t int16_t int32_t int64_t uint8_t uint16_t uint32_t uint64_t FILE"),
        lineComment = "//",
        blockCommentStart = "/*",
        blockCommentEnd = "*/"
    )

    private val cpp = c.copy(
        id = "cpp",
        displayName = "C++",
        keywords = c.keywords + keywords(
            "alignas alignof and and_eq asm bitand bitor bool catch char16_t char32_t class compl constexpr " +
                "const_cast decltype delete dynamic_cast explicit export friend mutable namespace new noexcept " +
                "not not_eq nullptr operator or or_eq private protected public reinterpret_cast static_assert " +
                "static_cast template this thread_local throw try typeid typename using virtual wchar_t xor xor_eq " +
                "override final"
        ),
        types = c.types + keywords("std string vector map set unique_ptr shared_ptr")
    )

    private val rust = LanguageSpec(
        id = "rust",
        displayName = "Rust",
        keywords = keywords(
            "as async await break const continue crate dyn else enum extern false fn for if impl in let loop " +
                "match mod move mut pub ref return self Self static struct super trait true type unsafe use " +
                "where while"
        ),
        types = keywords("i8 i16 i32 i64 i128 isize u8 u16 u32 u64 u128 usize f32 f64 bool char str String Vec Option Result Box"),
        lineComment = "//",
        blockCommentStart = "/*",
        blockCommentEnd = "*/"
    )

    private val go = LanguageSpec(
        id = "go",
        displayName = "Go",
        keywords = keywords(
            "break case chan const continue default defer else fallthrough for func go goto if import " +
                "interface map package range return select struct switch type var true false nil"
        ),
        types = keywords("int int8 int16 int32 int64 uint uint8 uint16 uint32 uint64 float32 float64 string bool byte rune error"),
        lineComment = "//",
        blockCommentStart = "/*",
        blockCommentEnd = "*/"
    )

    private val lua = LanguageSpec(
        id = "lua",
        displayName = "Lua",
        keywords = keywords(
            "and break do else elseif end false for function goto if in local nil not or repeat return then " +
                "true until while self"
        ),
        lineComment = "--",
        blockCommentStart = "--[[",
        blockCommentEnd = "]]"
    )

    private val perl = LanguageSpec(
        id = "perl",
        displayName = "Perl",
        keywords = keywords(
            "my our sub use package if elsif else unless while for foreach last next redo return and or not " +
                "eq ne lt gt le ge cmp true false undef"
        ),
        lineComment = "#",
        stringDelimiters = setOf('"', '\'')
    )

    private val ruby = LanguageSpec(
        id = "ruby",
        displayName = "Ruby",
        keywords = keywords(
            "alias and begin break case class def defined do else elsif end ensure false for if in module " +
                "next nil not or redo rescue retry return self super then true undef unless until when while " +
                "yield require attr_reader attr_accessor"
        ),
        lineComment = "#"
    )

    private val php = LanguageSpec(
        id = "php",
        displayName = "PHP",
        keywords = keywords(
            "abstract and array as break callable case catch class clone const continue declare default do echo " +
                "else elseif empty enddeclare endfor endforeach endif endswitch endwhile eval exit extends final " +
                "finally fn for foreach function global goto if implements include include_once instanceof " +
                "insteadof interface isset list match namespace new or print private protected public readonly " +
                "require require_once return static switch throw trait try unset use var while xor yield true false null"
        ),
        lineComment = "//",
        blockCommentStart = "/*",
        blockCommentEnd = "*/"
    )

    private val csharp = LanguageSpec(
        id = "csharp",
        displayName = "C#",
        keywords = keywords(
            "abstract as base bool break byte case catch char checked class const continue decimal default " +
                "delegate do double else enum event explicit extern false finally fixed float for foreach goto " +
                "if implicit in int interface internal is lock long namespace new null object operator out " +
                "override params private protected public readonly ref return sbyte sealed short sizeof " +
                "stackalloc static string struct switch this throw true try typeof uint ulong unchecked unsafe " +
                "ushort using virtual void volatile while async await var record"
        ),
        lineComment = "//",
        blockCommentStart = "/*",
        blockCommentEnd = "*/"
    )

    private val swift = LanguageSpec(
        id = "swift",
        displayName = "Swift",
        keywords = keywords(
            "associatedtype class deinit enum extension fileprivate func import init inout internal let open " +
                "operator private protocol public rethrows static struct subscript typealias var break case " +
                "continue default defer do else fallthrough for guard if in repeat return switch where while " +
                "as catch false is nil super self throw throws true try"
        ),
        lineComment = "//",
        blockCommentStart = "/*",
        blockCommentEnd = "*/"
    )

    private val dart = LanguageSpec(
        id = "dart",
        displayName = "Dart",
        keywords = keywords(
            "abstract as assert async await break case catch class const continue covariant default deferred " +
                "do dynamic else enum export extends extension external factory false final finally for Function " +
                "get hide if implements import in interface is late library mixin new null on operator part " +
                "required rethrow return set show static super switch sync this throw true try typedef var void " +
                "while with yield"
        ),
        lineComment = "//",
        blockCommentStart = "/*",
        blockCommentEnd = "*/"
    )

    private val haskell = LanguageSpec(
        id = "haskell",
        displayName = "Haskell",
        keywords = keywords(
            "case class data default deriving do else foreign if import in infix infixl infixr instance let " +
                "module newtype of then type where"
        ),
        lineComment = "--",
        blockCommentStart = "{-",
        blockCommentEnd = "-}"
    )

    private val scala = LanguageSpec(
        id = "scala",
        displayName = "Scala",
        keywords = keywords(
            "abstract case catch class def do else extends false final finally for forSome if implicit import " +
                "lazy match new null object override package private protected return sealed super this throw " +
                "trait try true type val var while with yield"
        ),
        lineComment = "//",
        blockCommentStart = "/*",
        blockCommentEnd = "*/"
    )

    private val clojure = LanguageSpec(
        id = "clojure",
        displayName = "Clojure",
        keywords = keywords(
            "def defn defmacro if do let fn loop recur cond case when when-not when-let ns require import use in-ns"
        ),
        lineComment = ";"
    )

    private val elixir = LanguageSpec(
        id = "elixir",
        displayName = "Elixir",
        keywords = keywords(
            "def defmodule defp defmacro do end fn if else unless case cond for with try rescue catch after " +
                "raise receive send import alias use require"
        ),
        lineComment = "#"
    )

    private val erlang = LanguageSpec(
        id = "erlang",
        displayName = "Erlang",
        keywords = keywords("after begin case catch cond end fun if let of query receive try when"),
        lineComment = "%"
    )

    private val julia = LanguageSpec(
        id = "julia",
        displayName = "Julia",
        keywords = keywords(
            "begin baremodule break catch const continue do else elseif end export false finally for function " +
                "global if import in isa let local macro module quote return struct true try using while"
        ),
        lineComment = "#",
        tripleQuoted = true
    )

    private val r = LanguageSpec(
        id = "r",
        displayName = "R",
        keywords = keywords(
            "function if else for while repeat break next return library require TRUE FALSE NULL NA"
        ),
        lineComment = "#"
    )

    private val ocaml = LanguageSpec(
        id = "ocaml",
        displayName = "OCaml",
        keywords = keywords(
            "and as assert begin class constraint do done downto else end exception external false for fun " +
                "function functor if in include inherit initializer lazy let match method module mutable new " +
                "object of open or private rec sig struct then to true try type val virtual when while with"
        ),
        blockCommentStart = "(*",
        blockCommentEnd = "*)"
    )

    private val nim = LanguageSpec(
        id = "nim",
        displayName = "Nim",
        keywords = keywords(
            "addr and as asm bind block break case cast concept const continue converter defer discard distinct " +
                "div do elif else end enum except export finally for from func if import in include interface " +
                "is isnot iterator let macro method mixin mod nil not notin object of or out proc ptr raise ref " +
                "return shl shr static template try tuple type using var when while xor yield"
        ),
        lineComment = "#"
    )

    private val crystal = LanguageSpec(
        id = "crystal",
        displayName = "Crystal",
        keywords = keywords(
            "abstract alias annotation as asm begin break case class def do else elsif end ensure enum extend " +
                "for fun if in include instance_sizeof is lib macro module next nil of out pointerof private " +
                "protected require rescue return select self sizeof struct super then true try type typeof " +
                "undef union unless until verbatim when while with yield"
        ),
        lineComment = "#"
    )

    private val d = LanguageSpec(
        id = "d",
        displayName = "D",
        keywords = keywords(
            "abstract alias align asm assert auto body break case cast catch class const continue debug default " +
                "delegate delete deprecated do else enum export extern false final finally for foreach " +
                "foreach_reverse function goto if immutable import in inout interface invariant is lazy macro " +
                "mixin module new nothrow null out override package pragma private protected public pure ref " +
                "return scope shared static struct super switch synchronized template this throw true try " +
                "typeid typeof union unittest version void volatile while with"
        ),
        lineComment = "//",
        blockCommentStart = "/*",
        blockCommentEnd = "*/"
    )

    private val fsharp = LanguageSpec(
        id = "fsharp",
        displayName = "F#",
        keywords = keywords(
            "let rec match with function fun if then else elif for to downto while do done try finally " +
                "exception type module namespace open use mutable async member static abstract override interface"
        ),
        lineComment = "//",
        blockCommentStart = "(*",
        blockCommentEnd = "*)"
    )

    private val sql = LanguageSpec(
        id = "sql",
        displayName = "SQL",
        keywords = keywords(
            "select from where insert into values update set delete create table alter drop index join inner " +
                "left right outer on group by order having limit offset union all distinct as and or not null " +
                "is in between like exists case when then else end primary key foreign references default unique"
        ),
        lineComment = "--",
        blockCommentStart = "/*",
        blockCommentEnd = "*/"
    )

    private val bash = LanguageSpec(
        id = "bash",
        displayName = "Shell",
        keywords = keywords(
            "if then else elif fi for while until do done case esac function select in return break continue " +
                "local export readonly declare unset shift source alias echo cd pwd exit"
        ),
        lineComment = "#"
    )

    private val json = LanguageSpec(
        id = "json",
        displayName = "JSON",
        keywords = keywords("true false null"),
        stringDelimiters = setOf('"')
    )

    private val yaml = LanguageSpec(
        id = "yaml",
        displayName = "YAML",
        keywords = keywords("true false null yes no on off"),
        lineComment = "#"
    )

    private val toml = LanguageSpec(
        id = "toml",
        displayName = "TOML",
        keywords = keywords("true false"),
        lineComment = "#"
    )

    private val ini = LanguageSpec(
        id = "ini",
        displayName = "Config",
        keywords = keywords("true false yes no on off"),
        lineComment = "#"
    )

    private val markdown = LanguageSpec(
        id = "markdown",
        displayName = "Markdown",
        keywords = emptySet()
    )

    private val html = LanguageSpec(
        id = "html",
        displayName = "HTML",
        keywords = emptySet(),
        blockCommentStart = "<!--",
        blockCommentEnd = "-->"
    )

    private val css = LanguageSpec(
        id = "css",
        displayName = "CSS",
        keywords = emptySet(),
        lineComment = null,
        blockCommentStart = "/*",
        blockCommentEnd = "*/"
    )

    private val docker = LanguageSpec(
        id = "docker",
        displayName = "Dockerfile",
        keywords = keywords(
            "FROM RUN CMD LABEL MAINTAINER EXPOSE ENV ADD COPY ENTRYPOINT VOLUME USER WORKDIR ARG " +
                "ONBUILD STOPSIGNAL HEALTHCHECK SHELL AS"
        ),
        lineComment = "#"
    )

    private val cmake = LanguageSpec(
        id = "cmake",
        displayName = "CMake",
        keywords = keywords(
            "cmake_minimum_required project add_executable add_library target_link_libraries " +
                "target_include_directories set if else elseif endif foreach endforeach include find_package " +
                "install option message"
        ),
        lineComment = "#"
    )

    private val plain = LanguageSpec("text", "Text", emptySet())

    private val byExtension = mapOf(
        "py" to python, "pyi" to python, "pyw" to python,
        "java" to java,
        "kt" to kotlin, "kts" to kotlin, "gradle" to kotlin,
        "js" to javascript, "mjs" to javascript, "cjs" to javascript, "jsx" to javascript,
        "ts" to typescript, "tsx" to typescript,
        "c" to c, "h" to c,
        "cc" to cpp, "cpp" to cpp, "cxx" to cpp, "hpp" to cpp, "hh" to cpp, "hxx" to cpp,
        "rs" to rust,
        "go" to go,
        "lua" to lua,
        "pl" to perl, "pm" to perl,
        "rb" to ruby,
        "php" to php,
        "cs" to csharp,
        "swift" to swift,
        "dart" to dart,
        "hs" to haskell, "lhs" to haskell,
        "scala" to scala, "sc" to scala,
        "clj" to clojure, "cljs" to clojure, "cljc" to clojure, "edn" to clojure,
        "ex" to elixir, "exs" to elixir,
        "erl" to erlang, "hrl" to erlang,
        "jl" to julia,
        "r" to r, "rmd" to r,
        "ml" to ocaml, "mli" to ocaml,
        "nim" to nim, "nims" to nim,
        "cr" to crystal,
        "d" to d,
        "fs" to fsharp, "fsx" to fsharp,
        "sql" to sql,
        "sh" to bash, "bash" to bash, "zsh" to bash, "fish" to bash,
        "json" to json, "jsonc" to json,
        "yaml" to yaml, "yml" to yaml,
        "toml" to toml,
        "ini" to ini, "cfg" to ini, "conf" to ini, "properties" to ini,
        "md" to markdown, "markdown" to markdown,
        "html" to html, "htm" to html, "xml" to html, "svg" to html, "vue" to html, "svelte" to html,
        "css" to css, "scss" to css, "sass" to css, "less" to css,
        "dockerfile" to docker,
        "cmake" to cmake
    )

    fun forFile(name: String): LanguageSpec {
        if (name == "Dockerfile" || name.endsWith(".dockerfile")) return docker
        if (name == "CMakeLists.txt") return cmake
        if (name == "Makefile" || name.endsWith(".mk")) return bash
        if (name == "Gemfile" || name == "Rakefile") return ruby
        return byExtension[FileTypes.extensionOf(name)] ?: plain
    }

    val displayNames: List<String> = byExtension.values.map { it.displayName }.distinct().sorted()
}

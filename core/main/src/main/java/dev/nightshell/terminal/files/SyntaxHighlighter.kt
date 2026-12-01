package dev.nightshell.terminal.files

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight

data class SyntaxColors(
    val keyword: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
    val type: Color,
    val function: Color,
    val annotation: Color,
    val key: Color,
    val match: Color
)

/**
 * A small tokenizer for the editor. It handles the constructs that matter for reading
 * code (comments, strings, numbers, keywords, types, calls, keys) and deliberately does
 * not try to be a compiler front end.
 */
object SyntaxHighlighter {

    private const val MAX_HIGHLIGHT_CHARS = 200_000

    fun highlight(
        text: String,
        language: LanguageSpec,
        colors: SyntaxColors,
        cursor: Int = -1
    ): AnnotatedString {
        if (text.length > MAX_HIGHLIGHT_CHARS) return AnnotatedString(text)
        val builder = AnnotatedString.Builder(text)
        when (language.id) {
            "markdown" -> markdown(builder, text, colors)
            "html" -> markup(builder, text, colors)
            "css" -> css(builder, text, colors)
            "text" -> Unit
            else -> generic(builder, text, language, colors)
        }
        if (cursor >= 0) addBracketMatch(builder, text, cursor, colors)
        return builder.toAnnotatedString()
    }

    private fun generic(
        builder: AnnotatedString.Builder,
        text: String,
        language: LanguageSpec,
        colors: SyntaxColors
    ) {
        val n = text.length
        var i = 0
        while (i < n) {
            val c = text[i]
            val lineComment = language.lineComment
            if (lineComment != null && text.startsWith(lineComment, i)) {
                val end = text.indexOf('\n', i).let { if (it < 0) n else it }
                style(builder, i, end, colors.comment)
                i = end
                continue
            }
            val blockStart = language.blockCommentStart
            val blockEnd = language.blockCommentEnd
            if (blockStart != null && blockEnd != null && text.startsWith(blockStart, i)) {
                val end = text.indexOf(blockEnd, i + blockStart.length)
                val stop = if (end < 0) n else end + blockEnd.length
                style(builder, i, stop, colors.comment)
                i = stop
                continue
            }
            if (language.tripleQuoted &&
                (text.startsWith("\"\"\"", i) || text.startsWith("'''", i))
            ) {
                val delimiter = text.substring(i, i + 3)
                val end = text.indexOf(delimiter, i + 3)
                val stop = if (end < 0) n else end + 3
                style(builder, i, stop, colors.string)
                i = stop
                continue
            }
            if (c in language.stringDelimiters) {
                val end = stringEnd(text, i, c)
                val styleColor = if (nextNonSpace(text, end) == ':') colors.key else colors.string
                style(builder, i, end, styleColor)
                i = end
                continue
            }
            if (c.isDigit() || (c == '.' && i + 1 < n && text[i + 1].isDigit())) {
                var end = i + 1
                while (end < n && (text[end].isLetterOrDigit() || text[end] == '.' || text[end] == '_')) end++
                style(builder, i, end, colors.number)
                i = end
                continue
            }
            if (c == '@' && i + 1 < n && (text[i + 1].isLetter() || text[i + 1] == '_')) {
                var end = i + 1
                while (end < n && (text[end].isLetterOrDigit() || text[end] == '_' || text[end] == '.')) end++
                style(builder, i, end, colors.annotation)
                i = end
                continue
            }
            if (c.isLetter() || c in language.identifierStart) {
                var end = i + 1
                while (end < n && (text[end].isLetterOrDigit() || text[end] in language.identifierStart)) end++
                val word = text.substring(i, end)
                val color = when {
                    word in language.keywords -> colors.keyword
                    word in language.types -> colors.type
                    nextNonSpace(text, end) == ':' -> colors.key
                    nextNonSpace(text, end) == '(' -> colors.function
                    word.firstOrNull()?.isUpperCase() == true -> colors.type
                    else -> null
                }
                if (color != null) style(builder, i, end, color)
                i = end
                continue
            }
            i++
        }
    }

    private fun markdown(builder: AnnotatedString.Builder, text: String, colors: SyntaxColors) {
        var lineStart = 0
        var inFence = false
        while (lineStart <= text.length) {
            val lineEnd = text.indexOf('\n', lineStart).let { if (it < 0) text.length else it }
            val line = text.substring(lineStart, lineEnd)
            when {
                line.trimStart().startsWith("```") -> {
                    style(builder, lineStart, lineEnd, colors.comment)
                    inFence = !inFence
                }
                inFence -> style(builder, lineStart, lineEnd, colors.string)
                line.startsWith("#") -> style(builder, lineStart, lineEnd, colors.keyword)
                line.trimStart().startsWith(">") -> style(builder, lineStart, lineEnd, colors.comment)
                else -> {
                    inlineCode(builder, line, lineStart, colors)
                    bold(builder, line, lineStart, colors)
                }
            }
            if (lineEnd >= text.length) break
            lineStart = lineEnd + 1
        }
    }

    private fun inlineCode(
        builder: AnnotatedString.Builder,
        line: String,
        offset: Int,
        colors: SyntaxColors
    ) {
        var index = 0
        while (index < line.length) {
            if (line[index] != '`') {
                index++
                continue
            }
            val end = line.indexOf('`', index + 1)
            if (end < 0) return
            style(builder, offset + index, offset + end + 1, colors.string)
            index = end + 1
        }
    }

    private fun bold(builder: AnnotatedString.Builder, line: String, offset: Int, colors: SyntaxColors) {
        var index = 0
        while (index < line.length - 1) {
            if (line[index] == '*' && line[index + 1] == '*') {
                val end = line.indexOf("**", index + 2)
                if (end < 0) return
                builder.addStyle(
                    SpanStyle(fontWeight = FontWeight.Bold),
                    offset + index,
                    offset + end + 2
                )
                index = end + 2
            } else {
                index++
            }
        }
    }

    private fun markup(builder: AnnotatedString.Builder, text: String, colors: SyntaxColors) {
        var i = 0
        val n = text.length
        while (i < n) {
            if (text.startsWith("<!--", i)) {
                val end = text.indexOf("-->", i + 4).let { if (it < 0) n else it + 3 }
                style(builder, i, end, colors.comment)
                i = end
                continue
            }
            if (text[i] == '<') {
                val end = text.indexOf('>', i).let { if (it < 0) n else it }
                var j = i + 1
                if (j < end && text[j] == '/') j++
                val nameStart = j
                while (j < end && (text[j].isLetterOrDigit() || text[j] == '-' || text[j] == ':')) j++
                style(builder, nameStart, j, colors.keyword)
                while (j < end) {
                    if (text[j] == '"' || text[j] == '\'') {
                        val close = text.indexOf(text[j], j + 1).let { if (it < 0 || it > end) end else it + 1 }
                        style(builder, j, close, colors.string)
                        j = close
                    } else if (text[j].isLetter()) {
                        val start = j
                        while (j < end && (text[j].isLetterOrDigit() || text[j] == '-' || text[j] == ':')) j++
                        style(builder, start, j, colors.type)
                    } else {
                        j++
                    }
                }
                i = end + 1
                continue
            }
            if (text[i] == '&') {
                val end = text.indexOf(';', i).let { if (it < 0 || it - i > 12) -1 else it + 1 }
                if (end > 0) {
                    style(builder, i, end, colors.number)
                    i = end
                    continue
                }
            }
            i++
        }
    }

    private fun css(builder: AnnotatedString.Builder, text: String, colors: SyntaxColors) {
        var i = 0
        val n = text.length
        var insideBlock = false
        while (i < n) {
            if (text.startsWith("/*", i)) {
                val end = text.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                style(builder, i, end, colors.comment)
                i = end
                continue
            }
            val c = text[i]
            if (c == '"' || c == '\'') {
                val end = stringEnd(text, i, c)
                style(builder, i, end, colors.string)
                i = end
                continue
            }
            if (c == '{') {
                insideBlock = true
                i++
                continue
            }
            if (c == '}') {
                insideBlock = false
                i++
                continue
            }
            if (c == '@') {
                var end = i + 1
                while (end < n && (text[end].isLetterOrDigit() || text[end] == '-')) end++
                style(builder, i, end, colors.annotation)
                i = end
                continue
            }
            if (c.isDigit()) {
                var end = i + 1
                while (end < n && (text[end].isLetterOrDigit() || text[end] == '.' || text[end] == '%')) end++
                style(builder, i, end, colors.number)
                i = end
                continue
            }
            if (c.isLetter() || c == '-' || c == '.' || c == '#') {
                var end = i + 1
                while (end < n && (text[end].isLetterOrDigit() || text[end] == '-' || text[end] == '_' ||
                        text[end] == '.' || text[end] == '#' || text[end] == ':')
                ) end++
                val word = text.substring(i, end)
                val color = if (insideBlock) colors.type else colors.keyword
                style(builder, i, end, color)
                i = end
                continue
            }
            i++
        }
    }

    private fun stringEnd(text: String, start: Int, delimiter: Char): Int {
        var i = start + 1
        while (i < text.length) {
            val c = text[i]
            if (c == '\\') {
                i += 2
                continue
            }
            if (c == delimiter) return i + 1
            if (c == '\n') return i
            i++
        }
        return text.length
    }

    private fun nextNonSpace(text: String, start: Int): Char {
        var i = start
        while (i < text.length && text[i] != '\n' && text[i].isWhitespace()) i++
        return if (i < text.length) text[i] else '\u0000'
    }

    private fun style(builder: AnnotatedString.Builder, start: Int, end: Int, color: Color) {
        if (start < 0 || end > builder.length || start >= end) return
        builder.addStyle(SpanStyle(color = color), start, end)
    }

    private fun addBracketMatch(
        builder: AnnotatedString.Builder,
        text: String,
        cursor: Int,
        colors: SyntaxColors
    ) {
        val positions = intArrayOf(cursor, cursor - 1)
        for (position in positions) {
            if (position < 0 || position >= text.length) continue
            val character = text[position]
            val openIndex = "([{".indexOf(character)
            val closeIndex = ")]}".indexOf(character)
            if (openIndex < 0 && closeIndex < 0) continue
            val match = if (openIndex >= 0) {
                findForward(text, position, "([{".toCharArray()[openIndex], ")]}".toCharArray()[openIndex])
            } else {
                findBackward(text, position, ")]}".toCharArray()[closeIndex], "([{".toCharArray()[closeIndex])
            }
            if (match >= 0) {
                builder.addStyle(
                    SpanStyle(background = colors.match.copy(alpha = 0.35f)),
                    position,
                    position + 1
                )
                builder.addStyle(
                    SpanStyle(background = colors.match.copy(alpha = 0.35f)),
                    match,
                    match + 1
                )
                return
            }
        }
    }

    private fun findForward(text: String, start: Int, opener: Char, closer: Char): Int {
        var depth = 0
        for (i in start until text.length) {
            val c = text[i]
            if (c == opener) depth++
            if (c == closer) {
                depth--
                if (depth == 0) return i
            }
            if (depth > 0 && i - start > 20_000) return -1
        }
        return -1
    }

    private fun findBackward(text: String, start: Int, closer: Char, opener: Char): Int {
        var depth = 0
        for (i in start downTo 0) {
            val c = text[i]
            if (c == closer) depth++
            if (c == opener) {
                depth--
                if (depth == 0) return i
            }
            if (depth > 0 && start - i > 20_000) return -1
        }
        return -1
    }
}

package com.example.core.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import java.util.Locale

enum class CodeLanguage(val label: String) {
    XML("XML"),
    SMALI("Smali"),
    JSON("JSON"),
    JAVASCRIPT("JS"),
    PYTHON("Python"),
    LUA("Lua"),
    C_CPP("C/C++"),
    KOTLIN_JAVA("Kt/Java"),
    CSS("CSS"),
    PROPERTIES("Props"),
    PLAIN("Text")
}

data class SyntaxPalette(
    val keyword: Color = Color(0xFF38BDF8),
    val string: Color = Color(0xFF10B981),
    val comment: Color = Color(0xFF64748B),
    val number: Color = Color(0xFFF59E0B),
    val tag: Color = Color(0xFF7DD3FC),
    val attribute: Color = Color(0xFF93C5FD),
    val directive: Color = Color(0xFFC084FC),
    val register: Color = Color(0xFF34D399),
    val defaultText: Color = Color(0xFFE6EDF3)
)

/**
 * Guaranteed cursor-safe syntax highlighting transformation:
 * only applies SpanStyle ranges to the exact original string, preserving a 1:1
 * character length mapping via [OffsetMapping.Identity].
 */
class SyntaxHighlightTransformation(
    private val language: CodeLanguage,
    private val palette: SyntaxPalette = SyntaxPalette()
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val highlighted = CodeTextEngine.highlight(text.text, language, palette)
        return TransformedText(highlighted, OffsetMapping.Identity)
    }
}

object CodeTextEngine {

    private const val MAX_HIGHLIGHT_CHARS = 80_000

    fun detectLanguage(fileName: String, content: String = ""): CodeLanguage {
        val lower = fileName.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".xml") || lower.endsWith(".svg") || lower.endsWith(".html") || lower.endsWith(".htm") -> CodeLanguage.XML
            lower.endsWith(".smali") -> CodeLanguage.SMALI
            lower.endsWith(".json") -> CodeLanguage.JSON
            lower.endsWith(".js") || lower.endsWith(".mjs") || lower.endsWith(".ts") -> CodeLanguage.JAVASCRIPT
            lower.endsWith(".py") -> CodeLanguage.PYTHON
            lower.endsWith(".lua") -> CodeLanguage.LUA
            lower.endsWith(".c") || lower.endsWith(".cpp") || lower.endsWith(".h") || lower.endsWith(".hpp") || lower.endsWith(".glsl") -> CodeLanguage.C_CPP
            lower.endsWith(".kt") || lower.endsWith(".kts") || lower.endsWith(".java") -> CodeLanguage.KOTLIN_JAVA
            lower.endsWith(".css") -> CodeLanguage.CSS
            lower.endsWith(".properties") || lower.endsWith(".ini") || lower.endsWith(".cfg") || lower.endsWith(".conf") || lower.endsWith(".toml") -> CodeLanguage.PROPERTIES
            content.trimStart().startsWith("<?xml") || content.trimStart().startsWith("<manifest") -> CodeLanguage.XML
            content.trimStart().startsWith(".class ") -> CodeLanguage.SMALI
            content.trimStart().startsWith("{") && content.trimEnd().endsWith("}") -> CodeLanguage.JSON
            else -> CodeLanguage.PLAIN
        }
    }

    /**
     * Handles smart newline insertion with indentation preservation and automatic
     * extra indent after `:`, `{`, `(`, `[`, or an opening XML tag `<tag ...>`.
     *
     * Designed to work cleanly whether invoked by an Enter key event, IME newline
     * diff detection, or toolbar button.
     */
    fun applyEnterWithAutoIndent(
        before: TextFieldValue,
        indentUnit: String = "    "
    ): TextFieldValue {
        val text = before.text
        val start = before.selection.min.coerceIn(0, text.length)
        val end = before.selection.max.coerceIn(0, text.length)

        val lineStart = text.lastIndexOf('\n', (start - 1).coerceAtLeast(0)).let {
            if (start == 0 || it < 0) 0 else it + 1
        }
        val currentLineBeforeCursor = text.substring(lineStart, start)
        val baseIndent = currentLineBeforeCursor.takeWhile { it == ' ' || it == '\t' }
        val trimmedBeforeCursor = currentLineBeforeCursor.trim()

        val shouldIndentMore = trimmedBeforeCursor.endsWith(":") ||
            trimmedBeforeCursor.endsWith("{") ||
            trimmedBeforeCursor.endsWith("(") ||
            trimmedBeforeCursor.endsWith("[") ||
            isOpeningXmlTag(trimmedBeforeCursor)

        val nextIndent = if (shouldIndentMore) baseIndent + indentUnit else baseIndent
        val afterChar = text.getOrNull(end)
        val isBetweenBraces = trimmedBeforeCursor.endsWith("{") && afterChar == '}'

        val insertText = if (isBetweenBraces) {
            "\n$nextIndent\n$baseIndent"
        } else {
            "\n$nextIndent"
        }

        val newText = text.substring(0, start) + insertText + text.substring(end)
        val newCursor = start + 1 + nextIndent.length
        return TextFieldValue(
            text = newText,
            selection = TextRange(newCursor),
            composition = null
        )
    }

    /**
     * Detects when a soft keyboard (IME) just inserted a single `\n` character
     * and enriches it with smart auto-indent while preserving exact cursor placement.
     *
     * Returns `incoming` untouched if the edit was NOT a plain single-newline insertion.
     */
    fun processImeTextChange(
        previous: TextFieldValue,
        incoming: TextFieldValue,
        indentUnit: String = "    "
    ): TextFieldValue {
        // Ignore IME composition updates in progress to prevent cursor fighting
        if (incoming.composition != null) return incoming

        val prevText = previous.text
        val newText = incoming.text
        val prevMin = previous.selection.min.coerceIn(0, prevText.length)
        val prevMax = previous.selection.max.coerceIn(0, prevText.length)
        val replacedLen = prevMax - prevMin
        val expectedLen = prevText.length - replacedLen + 1

        if (newText.length == expectedLen &&
            incoming.selection.collapsed &&
            incoming.selection.start == prevMin + 1 &&
            prevMin < newText.length &&
            newText[prevMin] == '\n' &&
            newText.substring(0, prevMin) == prevText.substring(0, prevMin) &&
            newText.substring(prevMin + 1) == prevText.substring(prevMax)
        ) {
            return applyEnterWithAutoIndent(previous, indentUnit)
        }

        return incoming
    }

    private fun isOpeningXmlTag(trimmedLine: String): Boolean {
        if (!trimmedLine.startsWith("<") || !trimmedLine.endsWith(">")) return false
        if (trimmedLine.startsWith("</") || trimmedLine.startsWith("<?") || trimmedLine.startsWith("<!")) return false
        if (trimmedLine.endsWith("/>")) return false
        // Ignore single-line paired tags like `<name>value</name>`
        val lastOpen = trimmedLine.lastIndexOf('<')
        if (lastOpen > 0 && trimmedLine.substring(lastOpen).startsWith("</")) return false
        return true
    }

    fun insertAtCursor(
        current: TextFieldValue,
        snippet: String,
        cursorOffsetFromStart: Int? = null
    ): TextFieldValue {
        val start = current.selection.min.coerceIn(0, current.text.length)
        val end = current.selection.max.coerceIn(0, current.text.length)
        val newText = current.text.substring(0, start) + snippet + current.text.substring(end)
        val cursorPos = (start + (cursorOffsetFromStart ?: snippet.length)).coerceIn(0, newText.length)
        return TextFieldValue(
            text = newText,
            selection = TextRange(cursorPos),
            composition = null
        )
    }

    fun moveCursor(current: TextFieldValue, delta: Int): TextFieldValue {
        val target = (current.selection.end + delta).coerceIn(0, current.text.length)
        return current.copy(selection = TextRange(target), composition = null)
    }

    fun replaceAll(
        current: TextFieldValue,
        query: String,
        replacement: String,
        ignoreCase: Boolean = true
    ): Pair<TextFieldValue, Int> {
        if (query.isEmpty()) return current to 0
        var count = 0
        val sb = StringBuilder()
        var idx = 0
        val source = current.text
        while (idx < source.length) {
            val found = source.indexOf(query, startIndex = idx, ignoreCase = ignoreCase)
            if (found < 0) {
                sb.append(source, idx, source.length)
                break
            }
            sb.append(source, idx, found)
            sb.append(replacement)
            idx = found + query.length
            count++
        }
        val resultText = sb.toString()
        val safeCursor = current.selection.start.coerceIn(0, resultText.length)
        return TextFieldValue(resultText, TextRange(safeCursor)) to count
    }

    fun highlight(
        text: String,
        language: CodeLanguage,
        palette: SyntaxPalette = SyntaxPalette()
    ): AnnotatedString {
        if (text.isEmpty() || language == CodeLanguage.PLAIN || text.length > MAX_HIGHLIGHT_CHARS) {
            return AnnotatedString(text)
        }

        val builder = AnnotatedString.Builder(text)
        val rules = rulesFor(language, palette)
        for ((regex, color) in rules) {
            val matches = regex.findAll(text)
            for (m in matches) {
                val range = m.range
                if (range.first <= range.last && range.last < text.length) {
                    builder.addStyle(
                        style = SpanStyle(color = color),
                        start = range.first,
                        end = range.last + 1
                    )
                }
            }
        }
        return builder.toAnnotatedString()
    }

    private fun rulesFor(lang: CodeLanguage, p: SyntaxPalette): List<Pair<Regex, Color>> {
        return when (lang) {
            CodeLanguage.XML -> listOf(
                Regex("""</?[a-zA-Z0-9_.:-]+|/?>""") to p.tag,
                Regex("""\b[a-zA-Z_:][a-zA-Z0-9_.:-]*(?=\s*=)""") to p.attribute,
                Regex(""""[^"]*"""") to p.string,
                Regex("""<!--[\s\S]*?-->""") to p.comment
            )
            CodeLanguage.SMALI -> listOf(
                Regex("""\b\d+(\.\d+)?\b|0x[0-9a-fA-F]+""") to p.number,
                Regex("""\.[a-zA-Z0-9_-]+""") to p.directive,
                Regex("""\b[vp]\d+\b""") to p.register,
                Regex("""\b(public|private|protected|static|final|abstract|synthetic|constructor|invoke-virtual|invoke-direct|invoke-static|invoke-interface|invoke-super|const-string|const/4|const/16|const|return-void|return-object|return|move-result-object|move-result|new-instance|iput-object|iget-object|sget-object|sput-object|if-eq|if-ne|if-eqz|if-nez|goto|nop)\b""") to p.keyword,
                Regex(""""([^"\\]|\\.)*"""") to p.string,
                Regex("""#[^\n]*""") to p.comment
            )
            CodeLanguage.JSON -> listOf(
                Regex("""\b(true|false|null)\b""") to p.keyword,
                Regex("""-?\b\d+(\.\d+)?([eE][+-]?\d+)?\b""") to p.number,
                Regex(""""([^"\\]|\\.)*"""") to p.string,
                Regex(""""([^"\\]|\\.)*"(?=\s*:)""") to p.attribute
            )
            CodeLanguage.PYTHON -> listOf(
                Regex("""\b(def|class|return|if|elif|else|for|while|in|import|from|as|try|except|finally|with|lambda|pass|break|continue|True|False|None|and|or|not|yield|async|await)\b""") to p.keyword,
                Regex("""\b\d+(\.\d+)?\b|0x[0-9a-fA-F]+""") to p.number,
                Regex(""""([^"\\]|\\.)*"|'([^'\\]|\\.)*'""") to p.string,
                Regex("""#[^\n]*""") to p.comment
            )
            CodeLanguage.LUA -> listOf(
                Regex("""\b(local|function|end|if|then|elseif|else|for|while|do|repeat|until|return|break|and|or|not|true|false|nil|in)\b""") to p.keyword,
                Regex("""\b\d+(\.\d+)?\b|0x[0-9a-fA-F]+""") to p.number,
                Regex(""""([^"\\]|\\.)*"|'([^'\\]|\\.)*'""") to p.string,
                Regex("""--[^\n]*""") to p.comment
            )
            CodeLanguage.JAVASCRIPT -> listOf(
                Regex("""\b(function|const|let|var|return|if|else|for|while|switch|case|break|continue|class|new|try|catch|finally|async|await|import|export|from|true|false|null|undefined|this)\b""") to p.keyword,
                Regex("""\b\d+(\.\d+)?\b|0x[0-9a-fA-F]+""") to p.number,
                Regex(""""([^"\\]|\\.)*"|'([^'\\]|\\.)*'|`[^`]*`""") to p.string,
                Regex("""//[^\n]*|/\*[\s\S]*?\*/""") to p.comment
            )
            CodeLanguage.C_CPP -> listOf(
                Regex("""#[a-zA-Z_]+""") to p.directive,
                Regex("""\b(int|long|short|char|void|bool|float|double|unsigned|signed|struct|class|const|static|extern|return|if|else|for|while|switch|case|break|continue|include|sizeof|nullptr|true|false|auto)\b""") to p.keyword,
                Regex("""\b\d+(\.\d+)?\b|0x[0-9a-fA-F]+""") to p.number,
                Regex(""""([^"\\]|\\.)*"|'([^'\\]|\\.)*'""") to p.string,
                Regex("""//[^\n]*|/\*[\s\S]*?\*/""") to p.comment
            )
            CodeLanguage.KOTLIN_JAVA -> listOf(
                Regex("""@[a-zA-Z_][a-zA-Z0-9_]*""") to p.directive,
                Regex("""\b(package|import|class|interface|object|fun|val|var|override|private|public|protected|internal|final|static|void|return|if|else|when|switch|case|for|while|try|catch|finally|data|sealed|enum|suspend|null|true|false|this|super|new)\b""") to p.keyword,
                Regex("""\b\d+(\.\d+)?\b|0x[0-9a-fA-F]+""") to p.number,
                Regex(""""([^"\\]|\\.)*"|'([^'\\]|\\.)*'""") to p.string,
                Regex("""//[^\n]*|/\*[\s\S]*?\*/""") to p.comment
            )
            CodeLanguage.CSS -> listOf(
                Regex("""[a-zA-Z-]+(?=\s*:)""") to p.attribute,
                Regex("""#[0-9a-fA-F]{3,8}|\b\d+(\.\d+)?(px|dp|sp|em|rem|%)?""") to p.number,
                Regex(""""[^"]*"|'[^']*'""") to p.string,
                Regex("""/\*[\s\S]*?\*/""") to p.comment
            )
            CodeLanguage.PROPERTIES -> listOf(
                Regex("""^[^#!=:\n]+(?=[=:])""", RegexOption.MULTILINE) to p.attribute,
                Regex("""[#;][^\n]*""") to p.comment
            )
            CodeLanguage.PLAIN -> emptyList()
        }
    }
}

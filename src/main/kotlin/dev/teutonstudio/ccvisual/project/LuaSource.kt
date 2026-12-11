package dev.teutonstudio.ccvisual.project

import org.squiddev.cobalt.LuaState
import org.squiddev.cobalt.compiler.CompileException
import org.squiddev.cobalt.compiler.LuaC

/** Lexical offsets are UTF-16 offsets into the original, never a reformatted copy. */
object LuaSource {
    data class Token(val text: String, val start: Int, val end: Int, val trivia: Boolean = false)
    data class Chunk(val start: Int, val end: Int, val text: String)

    fun syntaxError(source: String, path: String = "script.lua"): String? = try {
        LuaC.compile(LuaState(), source.byteInputStream(Charsets.UTF_8), "@$path")
        null
    } catch (e: CompileException) { e.message ?: "Lua syntax error" }

    fun tokens(source: String): List<Token> {
        val result = mutableListOf<Token>()
        var i = 0
        fun longEnd(at: Int): Int? {
            val opener = Regex("\\[(=*)\\[").find(source, at)?.takeIf { it.range.first == at } ?: return null
            val close = "]${opener.groupValues[1]}]"
            return source.indexOf(close, opener.range.last + 1).let { if (it < 0) source.length else it + close.length }
        }
        while (i < source.length) {
            val start = i
            var trivia = false
            when {
                source[i].isWhitespace() -> { trivia = true; while (i < source.length && source[i].isWhitespace()) i++ }
                source.startsWith("--", i) -> {
                    trivia = true
                    i = longEnd(i + 2) ?: source.indexOf('\n', i + 2).let { if (it < 0) source.length else it }
                }
                source[i] == '\'' || source[i] == '"' -> {
                    val quote = source[i++]
                    while (i < source.length) {
                        if (source[i] == '\\') i = (i + 2).coerceAtMost(source.length)
                        else if (source[i++] == quote) break
                    }
                }
                source[i] == '[' && longEnd(i) != null -> i = longEnd(i)!!
                source[i].isLetter() || source[i] == '_' -> {
                    i++; while (i < source.length && (source[i].isLetterOrDigit() || source[i] == '_')) i++
                }
                else -> i++
            }
            result += Token(source.substring(start, i), start, i, trivia)
        }
        return result
    }

    fun key(text: String): String = tokens(text).filterNot { it.trivia }.joinToString("\u0000") { it.text }

    /** Split only at lexical top-level line boundaries that are complete Lua statements. */
    fun chunks(source: String): List<Chunk> {
        if (source.isEmpty()) return emptyList()
        val tokens = tokens(source)
        val result = mutableListOf<Chunk>()
        var start = 0
        var brackets = 0
        val blocks = mutableListOf<String>()
        var pendingDo = 0
        val continuation = setOf("+", "-", "*", "/", "%", "^", ".", ",", "=", "<", ">", "~", "and", "or", "(", "[", ":", "{", ";")
        tokens.forEachIndexed { index, token ->
            if (!token.trivia) when (token.text) {
                "(", "[", "{" -> brackets++
                ")", "]", "}" -> brackets--
                "function", "if", "repeat" -> blocks += token.text
                "while", "for" -> { blocks += token.text; pendingDo++ }
                "do" -> if (pendingDo > 0) pendingDo-- else blocks += "do"
                "end", "until" -> if (blocks.isNotEmpty()) blocks.removeAt(blocks.lastIndex)
            }
            if (token.trivia && '\n' in token.text && brackets == 0 && blocks.isEmpty()) {
                val end = token.end
                val next = tokens.asSequence().drop(index + 1).firstOrNull { !it.trivia }?.text
                val text = source.substring(start, end)
                if (next !in continuation && tokens(text).any { !it.trivia } && syntaxError(text) == null) {
                    result += Chunk(start, end, text); start = end
                }
            }
        }
        if (start < source.length) {
            val tail = source.substring(start)
            if (tokens(tail).none { !it.trivia } && result.isNotEmpty()) {
                val old = result.removeAt(result.lastIndex)
                result += Chunk(old.start, source.length, source.substring(old.start))
            } else result += Chunk(start, source.length, tail)
        }
        return result
    }
}

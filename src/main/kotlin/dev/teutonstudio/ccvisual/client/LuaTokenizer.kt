package dev.teutonstudio.ccvisual.client

object LuaTokenizer {
    enum class Kind { KEYWORD, STRING, COMMENT, NUMBER }
    data class Token(val start: Int, val end: Int, val kind: Kind)

    private val keywords = setOf(
        "and", "break", "do", "else", "elseif", "end", "false", "for", "function", "goto",
        "if", "in", "local", "nil", "not", "or", "repeat", "return", "then", "true", "until", "while",
    )

    fun tokenize(source: String): List<Token> {
        val result = mutableListOf<Token>()
        var i = 0
        while (i < source.length) {
            val start = i
            when {
                source.startsWith("--[[", i) -> {
                    i = source.indexOf("]]", i + 4).let { if (it < 0) source.length else it + 2 }
                    result += Token(start, i, Kind.COMMENT)
                }
                source.startsWith("--", i) -> {
                    i = source.indexOf('\n', i + 2).let { if (it < 0) source.length else it }
                    result += Token(start, i, Kind.COMMENT)
                }
                source[i] == '\'' || source[i] == '"' -> {
                    val quote = source[i++]
                    while (i < source.length) {
                        if (source[i] == '\\' && i + 1 < source.length) i += 2
                        else if (source[i++] == quote) break
                    }
                    result += Token(start, i, Kind.STRING)
                }
                source[i].isDigit() || source[i] == '.' && i + 1 < source.length && source[i + 1].isDigit() -> {
                    i++
                    while (i < source.length && (source[i].isLetterOrDigit() || source[i] in ".xXpP+-")) i++
                    result += Token(start, i, Kind.NUMBER)
                }
                source[i] == '_' || source[i].isLetter() -> {
                    i++
                    while (i < source.length && (source[i] == '_' || source[i].isLetterOrDigit())) i++
                    if (source.substring(start, i) in keywords) result += Token(start, i, Kind.KEYWORD)
                }
                else -> i++
            }
        }
        return result
    }
}

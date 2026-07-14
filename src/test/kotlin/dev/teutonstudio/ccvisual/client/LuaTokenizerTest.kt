package dev.teutonstudio.ccvisual.client

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LuaTokenizerTest {
    @Test
    fun `recognizes required token categories without coloring comment contents`() {
        val source = "local n = 0x2A -- if 99\nprint(\"end\") --[[ while 3 ]]"
        val tokens = LuaTokenizer.tokenize(source)

        assertEquals(
            listOf(
                LuaTokenizer.Kind.KEYWORD,
                LuaTokenizer.Kind.NUMBER,
                LuaTokenizer.Kind.COMMENT,
                LuaTokenizer.Kind.STRING,
                LuaTokenizer.Kind.COMMENT,
            ),
            tokens.map { it.kind },
        )
    }
}

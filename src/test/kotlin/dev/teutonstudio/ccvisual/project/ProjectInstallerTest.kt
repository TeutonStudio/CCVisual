package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.runtime.ProjectBundle
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.squiddev.cobalt.LuaState
import org.squiddev.cobalt.LuaThread
import org.squiddev.cobalt.compiler.LoadState
import org.squiddev.cobalt.lib.CoreLibraries

class ProjectInstallerTest {
    private fun execute(source: String) {
        val state = LuaState()
        CoreLibraries.standardGlobals(state)
        LuaThread.runMain(state, LoadState.load(state, source.byteInputStream(), "@installer-test", state.globals()))
    }

    @Test fun `installer writes every source and launcher without changing unicode or line endings`() {
        val project = LuaProjectImporter.import("Export", mapOf(
            "main.lua" to "-- Grüße und \\\\ Zeichen\r\nlocal text = \"Hallo Welt\"\r\n",
            "lib/child.lua" to "return { message = '日本語' }\n",
            "run.lua" to "-- A user's script named run.lua\nreturn 42\n",
        ), "main.lua")
        val installer = ProjectInstaller.generate(project)
        assertNull(LuaSource.syntaxError(installer), installer)
        val expected = ProjectBundle.create(project).files
        execute(buildString {
            appendLine("local written, closed = {}, 0")
            appendLine("shell = { dir = function() return 'disk' end }")
            appendLine("fs = { combine = function(a, b) return a .. '/' .. b end, exists = function() return false end,")
            appendLine("makeDir = function() end, getDir = function(path) return path:match('(.*)/') end,")
            appendLine("open = function(path, mode) assert(mode == 'w'); return { write = function(text) written[path] = text end, close = function() closed = closed + 1 end } end }")
            appendLine("print = function() end")
            appendLine("local function install(...)\n$installer\nend")
            appendLine("install('export')")
            appendLine("assert(closed == ${expected.size})")
            expected.forEach { (path, text) -> appendLine("assert(written[${ProjectInstaller.quote("disk/export/$path")}] == ${ProjectInstaller.quote(text)})") }
        })
    }

    @Test fun `existing target aborts before any filesystem write`() {
        val installer = ProjectInstaller.generate(LuaProject.create())
        execute("""
            local writes = 0
            shell = { dir = function() return '' end }
            fs = { combine = function(a, b) return b end, exists = function() return true end,
                makeDir = function() writes = writes + 1 end, open = function() writes = writes + 1 end }
            local function install(...)
            $installer
            end
            local ok, problem = pcall(install)
            assert(not ok and tostring(problem):find('Ziel existiert bereits'))
            assert(writes == 0)
        """.trimIndent())
    }

    @Test fun `invalid drafts remain saveable but cannot be exported`() {
        val project = LuaProject.create()
        val document = ProjectDocuments.editLua(project.files.documents.single(), "local = invalid")
        val draft = ProjectOperations.update(project, document)
        assertDoesNotThrow { ProjectCodec.copy(draft) }
        assertThrows(IllegalArgumentException::class.java) { ProjectInstaller.generate(draft) }
    }

    @Test fun `lua quoting is unambiguous next to digits and arbitrary controls`() {
        val value = "\u0000123\u0001456\t\r\n\"\\ Grüße"
        execute("local value = ${ProjectInstaller.quote(value)}; assert(#value == ${value.toByteArray(Charsets.UTF_8).size}); assert(value:byte(1) == 0); assert(value:sub(2,4) == '123'); assert(value:byte(5) == 1)")
    }
}

package dev.teutonstudio.ccvisual.project

import dev.teutonstudio.ccvisual.runtime.ProjectBundle

/** Portable, offline Lua bundle. Installation always requires a fresh target directory. */
object ProjectInstaller {
    fun quote(value: String): String = ProjectBundle.luaString(value)

    fun generate(project: LuaProject): String {
        val bundle = ProjectBundle.create(project)
        return buildString {
            appendLine("-- CCVisual: ${project.name.replace('\n', ' ').replace('\r', ' ')}")
            appendLine("-- Auf einem CC:Tweaked-Computer als install.lua speichern und ausführen.")
            appendLine("local args = { ... }")
            appendLine("local target = fs.combine(shell.dir(), args[1] or ${quote("ccvisual-${project.id.toString().take(8)}")})")
            appendLine("if fs.exists(target) then error(\"Ziel existiert bereits: \" .. target .. \". Bitte neues Verzeichnis angeben.\", 0) end")
            appendLine("local files = {")
            bundle.files.toSortedMap().forEach { (path, source) -> appendLine("  [${quote(path)}] = ${quote(source)},") }
            bundle.resources.toSortedMap().forEach { (path, content) ->
                append("  [").append(quote("${ProjectBundle.SOURCE_DIRECTORY}/$path")).append("] = \"")
                content.forEach { byte -> append('\\').append((byte.toInt() and 255).toString().padStart(3, '0')) }
                appendLine("\",")
            }
            appendLine("}")
            appendLine("fs.makeDir(target)")
            appendLine("for path, source in pairs(files) do")
            appendLine("  local output = fs.combine(target, path)")
            appendLine("  fs.makeDir(fs.getDir(output))")
            val mode = if (bundle.resources.isEmpty()) "w" else "wb"
            appendLine("  local file, reason = fs.open(output, \"$mode\")")
            appendLine("  if not file then error(reason or (\"Datei nicht schreibbar: \" .. output), 0) end")
            appendLine("  file.write(source)")
            appendLine("  file.close()")
            appendLine("end")
            appendLine("print(\"Projekt installiert. Starten mit:\")")
            appendLine("print(fs.combine(target, \"run.lua\"))")
        }
    }
}

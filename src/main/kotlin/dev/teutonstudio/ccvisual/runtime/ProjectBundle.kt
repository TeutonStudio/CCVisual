package dev.teutonstudio.ccvisual.runtime

import dev.teutonstudio.ccvisual.project.LuaProject
import dev.teutonstudio.ccvisual.project.LuaSource
import dev.teutonstudio.ccvisual.project.ProjectCodec
import dev.teutonstudio.ccvisual.project.ProjectLimits
import dev.teutonstudio.ccvisual.graph.GraphValidator
import dev.teutonstudio.ccvisual.graphpack.GraphPack
import dev.teutonstudio.ccvisual.graph.NodeTypeRegistry
import java.util.Collections
import java.util.UUID

/** A deployable, immutable source snapshot. Neither building nor mounting a bundle executes Lua. */
class ProjectBundle private constructor(
    val id: UUID,
    val name: String,
    val revision: Int,
    val entrypoint: String,
    val files: Map<String, String>,
    val sourcePaths: List<String>,
    internal val resources: Map<String, ByteArray>,
    internal val graphPack: Boolean,
) {
    internal fun binaryFiles(): Map<String, ByteArray> = files.mapValues { it.value.encodeToByteArray() } + resources.mapKeys { "$SOURCE_DIRECTORY/${it.key}" }

    internal fun mountedFiles(): Map<String, ByteArray> {
        val content = binaryFiles()
        if (!graphPack) return content
        // Mount updates must not mix source files from different publications in a single run.
        val sources = sourcePaths.associateWith { files.getValue("$SOURCE_DIRECTORY/$it") }
        return content + (LAUNCHER to launcher(sources, entrypoint, graphPack = true, fileBacked = false).encodeToByteArray())
    }

    companion object {
        const val LAUNCHER = "run.lua"
        const val SOURCE_DIRECTORY = "project"
        internal const val MAX_PACKAGE_BYTES = 8 * 1024 * 1024

        fun create(project: LuaProject): ProjectBundle {
            // History and editor metadata are not shipped to a computer.
            ProjectCodec.validate(project.copy(versions = emptyList()))
            project.files.graphPack?.let { pack ->
                return fromSources(project.id, pack.name, project.revision, pack.entrypoint, pack.sources(), pack.resources(), graphPack = true)
            }
            val documents = project.files.documents.sortedBy { it.path }
            val registry = NodeTypeRegistry(functionCards = documents.flatMap { it.functionCards })
            documents.forEach { document ->
                require(GraphValidator.isValid(document.graph, registry) && document.functionCards.all { GraphValidator.isValid(it.graph, registry) }) {
                    "${document.path}: Graphfehler vor dem Ausführen korrigieren"
                }
            }
            val entrypoint = documents.single { it.id == project.files.entrypoint }.path
            val sources = documents.associate { it.path to it.source }
            return fromSources(project.id, project.name, project.revision, entrypoint, sources)
        }

        internal fun fromSources(
            id: UUID, name: String, revision: Int, entrypoint: String, sources: Map<String, String>,
            resources: Map<String, ByteArray> = emptyMap(), graphPack: Boolean = false,
        ): ProjectBundle {
            require(name.isNotBlank() && name.length <= 120 && revision >= 0) { "Ungültiger veröffentlichter Projektstand" }
            val maxFiles = if (graphPack) GraphPack.MAX_FILES else ProjectLimits.MAX_FILES
            val maxSource = if (graphPack) GraphPack.MAX_FILE_SIZE else ProjectLimits.MAX_SOURCE
            require(sources.isNotEmpty() && sources.size + resources.size <= maxFiles && entrypoint in sources) { "Ungültige veröffentlichte Dateien" }
            if (!graphPack) require(resources.isEmpty() && sources.keys.all(ProjectLimits::validPath)) { "Ungültiger Lua-Dateipfad" }
            val paths = sources.keys + resources.keys
            require(paths.size == sources.size + resources.size && paths.all(GraphPack::safePath) && sources.keys.all { it.endsWith(".lua") }) { "Ungültiger veröffentlichter Dateipfad" }
            require(paths.none { path -> GraphPack.pathPrefixes(path).any(paths::contains) }) { "Datei kann kein Verzeichnis sein" }
            sources.forEach { (path, source) ->
                require(source.length <= maxSource) { "$path überschreitet das Lua-Dateilimit" }
                val problem = LuaSource.syntaxError(source, path)
                require(problem == null) { "$path: $problem" }
            }
            val files = linkedMapOf(LAUNCHER to launcher(sources, entrypoint, graphPack))
            sources.forEach { (path, source) -> files["$SOURCE_DIRECTORY/$path"] = source }
            return ProjectBundle(id, name, revision, entrypoint,
                Collections.unmodifiableMap(files), Collections.unmodifiableList(sources.keys.toList()), resources.toMap(), graphPack)
        }

        /** Lua byte strings with fixed-width escapes cannot turn user source into launcher syntax. */
        fun luaString(value: String): String = buildString {
            append('"')
            value.forEach { char ->
                when {
                    char == '"' -> append("\\\"")
                    char == '\\' -> append("\\\\")
                    char.code < 32 || char.code == 127 -> append('\\').append(char.code.toString().padStart(3, '0'))
                    else -> append(char)
                }
            }
            append('"')
        }

        private fun launcher(sources: Map<String, String>, entrypoint: String, graphPack: Boolean, fileBacked: Boolean = graphPack): String = buildString {
            append("-- CCVisual: execute this saved snapshot on a CC:Tweaked computer.\n")
            append("local sources = {\n")
            sources.forEach { (path, source) ->
                append("  [").append(luaString(path)).append("] = ")
                append(if (fileBacked) "true" else luaString(source)).append(",\n")
            }
            append("}\n")
            append("local entrypoint = ").append(luaString(entrypoint)).append("\n")
            append("""
                local root = fs.combine("/", fs.getDir(shell.getRunningProgram()))
                local sourceRoot = fs.combine(root, "project")
                ${if (fileBacked) """
                for path in pairs(sources) do
                  local handle, reason = fs.open(fs.combine(sourceRoot, path), "rb")
                  if not handle then error(reason or ("Missing project file " .. path), 0) end
                  sources[path] = handle.readAll()
                  handle.close()
                end
                """.trimIndent() else ""}
                local env = setmetatable({}, { __index = _ENV })
                env._G, env._ENV = env, env
                env.require, env.package = require("cc.require").make(env, sourceRoot)
                -- Only ROM libraries may fall back to the live filesystem. A module absent from
                -- this snapshot must not appear halfway through a run after the next deployment.
                local externalPaths = {}
                for pattern in env.package.path:gmatch("[^;]+") do
                  if pattern:sub(1, 1) == "/" then externalPaths[#externalPaths + 1] = pattern end
                end
                env.package.path = table.concat(externalPaths, ";")
                -- Keep modules from this run on the same revision, even after a new deployment.
                table.insert(env.package.loaders, 1, function(name)
                  local relative = name:gsub("%.", "/")
                  local path = relative .. ".lua"
                  if sources[path] == nil then path = relative .. "/init.lua" end
                  if sources[path] == nil then return nil, "no bundled module '" .. name .. "'" end
                  local chunk, problem = load(sources[path], "@" .. fs.combine(sourceRoot, path), "t", env)
                  if not chunk then error(problem, 0) end
                  return chunk, fs.combine(sourceRoot, path)
                end)
                local chunk, problem = load(sources[entrypoint], "@" .. fs.combine(sourceRoot, entrypoint), "t", env)
                if not chunk then error(problem, 0) end
                ${if (graphPack) """
                function env.loadfile(path, mode, environment)
                  local relative = fs.combine(path)
                  local source = sources[relative]
                  if source ~= nil then
                    if type(mode) == "table" then environment, mode = mode, nil end
                    return load(source, "@" .. fs.combine(sourceRoot, relative), mode or "t", environment or env)
                  end
                  return loadfile(path, mode, environment or env)
                end
                function env.dofile(path)
                  local program, problem = env.loadfile(path)
                  if not program then error(problem, 2) end
                  return program()
                end
                local previous = shell.dir()
                shell.setDir(sourceRoot)
                env.arg = { [0] = entrypoint, ... }
                local result = table.pack(pcall(chunk, ...))
                shell.setDir(previous)
                if not result[1] then error(result[2], 0) end
                return table.unpack(result, 2, result.n)
                """.trimIndent() else "return chunk(...)"}
            """.trimIndent())
            append('\n')
        }
    }
}

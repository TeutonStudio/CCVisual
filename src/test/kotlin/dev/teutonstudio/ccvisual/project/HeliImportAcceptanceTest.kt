package dev.teutonstudio.ccvisual.project

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import net.minecraft.nbt.NbtIo
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.streams.toList

/** Run with HELI_SOURCE_DIR=/path/to/HeliSteuerungSkriptPack for the real package acceptance. */
class HeliImportAcceptanceTest {
    @Test fun `all runtime files create named and anonymous stable function cards below transport limit`() {
        val configured = System.getenv("HELI_SOURCE_DIR")
        assumeTrue(!configured.isNullOrBlank(), "HELI_SOURCE_DIR not configured")
        val root = Path.of(configured)
        val files = Files.walk(root).use { paths -> paths.filter { path ->
            path.isRegularFile() && path.extension == "lua" && "tests" !in root.relativize(path).toString().split('/') &&
                path.name != "HeliSteuerungSkriptPack-install.lua"
        }.toList() }
        val sources = files.associate { root.relativize(it).toString() to it.readText() }
        assertEquals(17, sources.size)
        val project = LuaProjectImporter.import("HeliSteuerungSkriptPack", sources, "heli.lua")
        val cards = project.files.documents.flatMap { it.functionCards }
        assertEquals(149, cards.count { !it.symbol.startsWith("anonymous_") })
        assertTrue(cards.any { it.symbol.startsWith("anonymous_") })
        assertEquals(cards.size, cards.map { it.id }.toSet().size)
        ProjectCodec.validate(project)
        val bytes = ByteArrayOutputStream().also { NbtIo.write(ProjectCodec.encode(project), DataOutputStream(it)) }.size()
        assertTrue(bytes < ProjectLimits.MAX_BYTES, "Projektgröße: $bytes")
        println("HELI_PROJECT_BYTES=$bytes")
    }
}

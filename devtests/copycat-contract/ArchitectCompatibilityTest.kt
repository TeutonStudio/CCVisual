package dev.teutonstudio.ccvisual.graph

import com.google.gson.Gson
import de.teutonstudio.copycatarchitect.domain.*
import dev.teutonstudio.ccvisual.project.LuaSource
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.squiddev.cobalt.LuaState
import org.squiddev.cobalt.LuaThread
import org.squiddev.cobalt.compiler.LoadState
import org.squiddev.cobalt.lib.CoreLibraries

/** Opt-in: compile the generated documents with the actual locally supplied Architect implementation. */
class ArchitectCompatibilityTest {
    private fun execute(source: String): String {
        assertNull(LuaSource.syntaxError(source))
        val state = LuaState()
        CoreLibraries.standardGlobals(state)
        LuaThread.runMain(state, LoadState.load(state, ("print = function(v) output = v end\n" + source).byteInputStream(), "@architect-contract", state.globals()))
        return state.globals().rawget("output").checkLuaString().toInputStream().readBytes().toString(Charsets.UTF_8)
    }
    private fun example(graph: dev.teutonstudio.ccvisual.graph.NodeGraph): String =
        execute(LuaCodeGenerator(NodeTypeRegistry()).generate(graph))
    private val full = Form(id = "full", parts = listOf(Part("copycats:copycat_block")))

    @Test fun formActuallyCompiles() {
        val document = Gson().fromJson(example(CopycatExamples.form()), Form::class.java)
        GraphCompiler.structure(requireNotNull(document.graph), document.groups)
        val compiled = Geometry.validate(document)
        assertTrue(compiled.parts.isNotEmpty())
        assertTrue(compiled.parts.any { it.cutMask.isNotEmpty() })
    }

    @Test fun buildingActuallyProducesAPlan() {
        val building = Gson().fromJson(example(CopycatExamples.building()), Building::class.java)
        BuildingGraphCompiler.structure(requireNotNull(building.graph))
        val result = BuildingGraphCompiler.compile(building, mapOf("full@1" to full), emptyMap())
        assertEquals(1, result.storeys.size)
        assertTrue(result.plan.placements.isNotEmpty())
        assertTrue(result.plan.materials.isNotEmpty())
        // Equivalent upstream expressions share one exported segment/pattern.
        assertEquals(1, building.graph!!.nodes.count { it.kind == BuildingKind.PATTERN })
    }

    @Test fun optionalFloorAndCeilingCompileAsAir() {
        val graph = CopycatExamples.building()
        val plates = graph.nodes.filter { it.type.value in setOf("building.floor", "building.ceiling") }.map { it.id }.toSet()
        val withoutPlates = graph.copy(nodes = graph.nodes.filterNot { it.id in plates },
            dataConnections = graph.dataConnections.filterNot { it.from.nodeId in plates || it.to.nodeId in plates })
        assertTrue(GraphValidator.isValid(withoutPlates))
        val building = Gson().fromJson(example(withoutPlates), Building::class.java)
        val result = BuildingGraphCompiler.compile(building, mapOf("full@1" to full), emptyMap())
        assertTrue(result.plan.clear.isNotEmpty())
        assertTrue(result.plan.placements.none { it.component == "floor" || it.component == "ceiling" })
    }

    @Test fun layoutsRoofAndBasementActuallyCompile() {
        val helper = requireNotNull(javaClass.getResourceAsStream("/assets/ccvisual/lua/copycat.lua")).bufferedReader().use { it.readText() }
        val lua = helper + """
            local function c(op, args) return __ccvisual_copycat(op, args, "Architect-Vertrag") end
            local source = c("building.copycat", {form="full@1",role="wall",block="",axis="Y",turns=0})
            local area = c("building.area", {width=3,depth=3,x=0,z=0})
            local wallArea = c("building.area", {width=3,depth=4,x=0,z=0})
            local layout = c("building.segment_layout", {area=wallArea,depth=1})
            local wall = c("building.segment_from_layout", {copycat=source,layout=layout})
            local geo = c("building.room_geometry", {area=area,height=4})
            local floor = c("building.floor", {copycat=source,thickness=1})
            local ceiling = c("building.ceiling", {copycat=source,thickness=1})
            local room = c("building.room", {geometry=geo,north=wall,east=wall,south=wall,west=wall,floor=floor,ceiling=ceiling})
            local storey = c("building.storey", {room=room,x=0,z=0})
            local settings = c("building.roof_layout", {type="flat",ridge=0,overhang=0,thickness=1})
            local roof = c("building.roof", {copycat=source,layout=settings})
            local building = c("building.building", {storey=storey,roof=roof,name="Vertrag"})
            building = c("building.set_level", {building=building,storey=storey,level=-1})
            output = c("building.json", {building=building})
        """.trimIndent()
        val building = Gson().fromJson(execute(lua), Building::class.java)
        BuildingGraphCompiler.structure(building.graph!!)
        val result = BuildingGraphCompiler.compile(building, mapOf("full@1" to full), emptyMap())
        assertEquals(setOf(-1, 0), result.storeys.map { it.level }.toSet())
        assertTrue(result.plan.placements.any { it.component == "roof" })
    }
}

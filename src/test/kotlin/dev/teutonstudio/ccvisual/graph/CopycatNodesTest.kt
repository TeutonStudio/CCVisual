package dev.teutonstudio.ccvisual.graph

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.teutonstudio.ccvisual.project.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.squiddev.cobalt.LuaError
import org.squiddev.cobalt.LuaState
import org.squiddev.cobalt.LuaThread
import org.squiddev.cobalt.compiler.LoadState
import org.squiddev.cobalt.lib.CoreLibraries

class CopycatNodesTest {
    private val registry = NodeTypeRegistry()
    private val helper = requireNotNull(javaClass.getResourceAsStream("/assets/ccvisual/lua/copycat.lua")).bufferedReader().use { it.readText() }
    private fun node(type: String, vararg params: Pair<String, Any>) = Node(type = NodeTypeId(type),
        params = registry[NodeTypeId(type)]?.defaultParams.orEmpty() + params.toMap())
    private fun data(a: Node, output: String, b: Node, input: String) = DataEdge(PinRef(a.id, output), PinRef(b.id, input))
    private fun run(lua: String): LuaState {
        assertNull(LuaSource.syntaxError(lua), lua)
        val state = LuaState()
        CoreLibraries.standardGlobals(state)
        LuaThread.runMain(state, LoadState.load(state, lua.byteInputStream(), "@copycat-test", state.globals()))
        return state
    }
    private fun generate(graph: NodeGraph): String {
        assertTrue(GraphValidator.isValid(graph), GraphValidator.problems(graph).toString())
        return LuaCodeGenerator(registry).generate(graph)
    }
    private fun output(graph: NodeGraph): Pair<String, JsonObject> {
        val source = generate(graph)
        val state = run("print = function(v) output = v end\n" + source)
        return source to JsonParser.parseString(state.globals().rawget("output").checkLuaString().toInputStream().readBytes().toString(Charsets.UTF_8)).asJsonObject
    }

    @Test fun typedCatalog() {
        val definitions = CopycatNodes.definitions()
        assertTrue(definitions.size >= 30)
        assertEquals(definitions.size, definitions.map { it.id }.distinct().size)
        assertTrue(definitions.all { it.documentation.isNotBlank() && it in registry.creatable() && it.pins.none { pin -> pin is ExecPin } })
        val repeat = requireNotNull(registry[NodeTypeId("building.repeat_segment")])
        assertEquals(DataType.SEGMENT, repeat.pins.filterIsInstance<DataPin>().single { it.id == "segment" }.dataType)
        assertEquals(DataType.INTEGER, repeat.pins.filterIsInstance<DataPin>().single { it.id == "count" }.dataType)
        assertTrue(GraphValidator.compatible(DataType.INTEGER, DataType.NUMBER))
        assertFalse(GraphValidator.compatible(DataType.NUMBER, DataType.INTEGER))
        assertFalse(GraphValidator.compatible(DataType.COPYCAT_SHAPE, DataType.SEGMENT))
    }

    @Test fun examplesProducePortableDocuments() {
        val (source, form) = output(CopycatExamples.form())
        assertEquals(3, form["schema"].asInt)
        assertTrue(form["graph"].asJsonObject["nodes"].asJsonArray.any { it.asJsonObject["kind"].asString == "DIFFERENCE" })
        assertTrue(form["parts"].isJsonArray)
        assertEquals(0, form["parts"].asJsonArray.size())
        assertEquals(1, form["groups"].asJsonArray.size())
        assertEquals(1, Regex("local __ccvisual_copycat =").findAll(source).count())
        val (_, building) = output(CopycatExamples.building())
        assertEquals(2, building["schema"].asInt)
        assertEquals("minecraft:stone_bricks", building["palette"].asJsonObject["wall"].asString)
        val nodes = building["graph"].asJsonObject["nodes"].asJsonArray.map { it.asJsonObject }
        assertEquals(1, nodes.count { it["kind"].asString == "BUILDING" })
        assertEquals("minecraft:air", nodes.single { it["id"].asString == "empty_wall" }["block"].asString)
        assertTrue(nodes.any { it["kind"].asString == "PATTERN" })
        assertTrue(nodes.filter { it["kind"].asString == "PATTERN" }.all { it["inputs"].asJsonArray.size() == 3 })
        val ids = nodes.map { it["id"].asString }.toSet()
        nodes.filter { it.has("inputs") }.flatMap { it["inputs"].asJsonArray.toList() }.forEach { assertTrue(it.asString in ids) }
    }

    @Test fun repetitionBoundariesAndAllDirections() {
        run(helper + """
            local function c(op, args) return __ccvisual_copycat(op, args, "Reihungstest") end
            local source = c("building.copycat", {form="full@1", role="wall", block="", axis="Y", turns=0})
            local segment = c("building.segment", {copycat=source, length=1, height=1, depth=1})
            for _, axis in ipairs({"horizontal", "vertical", "depth"}) do
                for _, count in ipairs({1,2,16,17,128}) do
                    local result = c("building.repeat_segment", {segment=segment, count=count, axis=axis})
                    if count == 1 then assert(result == segment) end
                    local dim = axis == "horizontal" and 1 or axis == "vertical" and 2 or 3
                    assert(result._dimensions[dim] == count)
                    local function check(n)
                        if n.kind == "PATTERN" then
                            assert(#n.inputs >= 2 and #n.inputs <= 16)
                            for _, child in ipairs(n.inputs) do check(child) end
                        end
                    end
                    check(result)
                end
            end
            local ok, message = pcall(c, "building.repeat_segment", {segment=segment, count=1.5, axis="horizontal"})
            assert(not ok and message:find("Ganzzahl") and message:find("Reihungstest"))
            local wide = c("building.segment", {copycat=source, length=2, height=1, depth=1})
            ok, message = pcall(c, "building.repeat_segment", {segment=wide, count=128, axis="horizontal"})
            assert(not ok and message:find("128"))
        """.trimIndent())
    }

    @Test fun wrongWiresAndStaticIntegerErrors() {
        val shape = node("copycat.source")
        val row = node("building.repeat_segment")
        val number = node("literal.number", "value" to 3.0)
        for (graph in listOf(
            NodeGraph(listOf(shape, row), dataConnections = listOf(data(shape, "result", row, "segment"))),
            NodeGraph(listOf(number, row), dataConnections = listOf(data(number, "value", row, "count"))))) assertFalse(GraphValidator.isValid(graph))
        for (value in listOf(1.5, 0, -1, 129, "3")) {
            val invalid = row.copy(params = row.params + ("count" to value))
            assertTrue(GraphValidator.problems(NodeGraph(listOf(invalid))).any { it.nodeId == row.id && "Anzahl" in it.message })
        }
        for (value in listOf(2.5, "2", Double.NaN, 2147483648L)) assertFalse(GraphValidator.isValid(NodeGraph(listOf(node("literal.integer", "value" to value)))))
    }

    @Test fun wiredValuesOverrideConstantsAndDynamicErrorsKeepContext() {
        val source = node("building.copycat")
        val segment = node("building.segment", "length" to 1, "height" to 1)
        val convert = node("value.to_integer", "value" to 3.8)
        val row = node("building.repeat_segment", "count" to "ignored")
        val save = node("variable.set", "name" to "result")
        val graph = NodeGraph(listOf(source, segment, convert, row, save), dataConnections = listOf(
            data(source, "result", segment, "copycat"), data(segment, "result", row, "segment"),
            data(convert, "result", row, "count"), data(row, "result", save, "value")))
        run(generate(graph) + "\nassert(result._dimensions[1] == 3)")
        val dynamic = node("variable.get", "name" to "dynamicCount")
        val changed = graph.copy(nodes = graph.nodes.filterNot { it.id == convert.id } + dynamic,
            dataConnections = graph.dataConnections.filterNot { it.from.nodeId == convert.id } + data(dynamic, "value", row, "count"))
        val error = assertThrows(LuaError::class.java) { run("dynamicCount = 2.5\n" + generate(changed)) }
        assertTrue(error.message.orEmpty().contains(row.id.toString()), error.message)
        assertTrue(error.message.orEmpty().contains("Ganzzahl"), error.message)
    }

    @Test fun booleanOperationsRotationGroupsAndJsonEscaping() {
        val state = run(helper + """
            local function c(op, args) return __ccvisual_copycat(op, args, "Komposition") end
            local a = c("copycat.source", {source="copycats:copycat_block", size=1, turn=0, top=false, offsetX=0, offsetY=0, offsetZ=0, group="body"})
            local b = c("copycat.source", {source="copycats:copycat_layer", size=2, turn=0, top=true, offsetX=0, offsetY=0, offsetZ=0, group="glass"})
            local r = c("copycat.rotation", {axis="X", turns=1})
            for _, op in ipairs({"copycat.union", "copycat.intersection", "copycat.difference", "copycat.xor"}) do
                local combined = c(op, {a=a,b=b})
                local rotated = c("copycat.rotate", {shape=combined,rotation=r})
                local form = c("copycat.form", {shape=rotated,id="test",name="Test",version=1})
                assert(#form.document.groups == 2 and #form.document.graph.nodes == 6)
            end
            output = c("copycat.form_json", {form=c("copycat.form", {shape=a,id="test",name="Zitat \"\nÄ",version=1})})
        """.trimIndent())
        assertEquals("Zitat \"\nÄ", JsonParser.parseString(state.globals().rawget("output").checkLuaString().toInputStream().readBytes().toString(Charsets.UTF_8)).asJsonObject["name"].asString)
    }

    @Test fun compositionDoesNotMutateSharedInputs() {
        val state = run(helper + """
            local function c(op, args) return __ccvisual_copycat(op, args, "Gebäudetest") end
            local source = c("building.copycat", {form="full@1", role="wall", block="", axis="Y", turns=0})
            local area = c("building.area", {width=3,depth=3,x=0,z=0})
            local geo = c("building.room_geometry", {area=area,height=4})
            local wall = c("building.segment", {copycat=source,length=3,height=4,depth=1})
            local room = c("building.room", {geometry=geo,north=wall,east=wall,south=wall,west=wall})
            local first = c("building.storey", {room=room,x=0,z=0})
            local second = c("building.add_room", {storey=first,room=room,x=6,z=0})
            assert(#first.inputs == 1 and #second.inputs == 2)
            local building = c("building.building", {storey=second,name="Haus"})
            local lower = c("building.set_level", {building=building,storey=first,level=-1})
            local painted = c("building.material", {building=lower,role="wall",block="minecraft:bricks"})
            assert(building.levels["-1"] == nil and lower.levels["-1"] == first)
            assert(lower._palette.wall == "minecraft:stone_bricks" and painted._palette.wall == "minecraft:bricks")
            output = c("building.json", {building=painted})
        """.trimIndent())
        val doc = JsonParser.parseString(state.globals().rawget("output").checkLuaString().toInputStream().readBytes().toString(Charsets.UTF_8)).asJsonObject
        val root = doc["graph"].asJsonObject["nodes"].asJsonArray.single { it.asJsonObject["kind"].asString == "BUILDING" }.asJsonObject
        assertTrue(root["levels"].asJsonObject.has("-1"))
    }

    @Test fun persistenceRegenerationAndLuaRoundtrip() {
        val graph = CopycatExamples.building()
        assertEquals(graph, GraphNbtCodec.decode(GraphNbtCodec.encode(graph)))
        val project = ProjectAuthoring.addStarter(LuaProject.create(), "copycat-building", "building.lua")
        val document = ProjectCodec.copy(project).files.documents.single { it.path == "building.lua" }
        assertEquals(graph.nodes.map { it.type }, document.graph.nodes.map { it.type })
        val count = document.graph.nodes.single { it.type.value == "literal.integer" }
        val changed = document.graph.copy(nodes = document.graph.nodes.map { if (it.id == count.id) it.copy(params = it.params + ("value" to 1)) else it })
        val edited = ProjectDocuments.editGraph(document, changed)
        assertNull(LuaSource.syntaxError(edited.source))
        assertEquals(1, Regex("local __ccvisual_copycat =").findAll(edited.source).count())
        val originalSource = generate(CopycatExamples.form())
        assertEquals(originalSource, LuaCodeGenerator(registry).generate(LuaGraphParser().parse(originalSource)))
    }
}

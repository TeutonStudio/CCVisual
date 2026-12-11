package dev.teutonstudio.ccvisual.graph

import dev.teutonstudio.ccvisual.project.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.squiddev.cobalt.*
import org.squiddev.cobalt.compiler.LoadState
import org.squiddev.cobalt.lib.CoreLibraries

class MathNodesTest {
    private fun node(kind: String, op: String = "add", n: Int = 3, a: List<Double> = emptyList(), b: List<Double> = emptyList()): Node {
        var node = Node(type = NodeTypeId("math.$kind"), params = mapOf("operation" to op, "dimension" to n.toLong()))
        val params = MathNodes.inputs(node).flatMapIndexed { index, pin ->
            MathNodes.keys(pin).mapIndexed { component, key -> key to (if (index == 0) a else b).getOrElse(component) { 0.0 } }
        }.toMap()
        return node.copy(params = node.params + params)
    }
    private fun code(node: Node, other: List<Node> = emptyList(), edges: List<DataEdge> = emptyList()): String {
        val set = Node(type = NodeTypeId("variable.set"), params = mapOf("name" to "answer"))
        return LuaCodeGenerator(NodeTypeRegistry()).generate(NodeGraph(listOf(node, set) + other,
            dataConnections = edges + DataEdge(PinRef(node.id, "result"), PinRef(set.id, "value"))))
    }
    private fun run(source: String, assertion: String = "") {
        val state = LuaState()
        CoreLibraries.standardGlobals(state)
        val closure = LoadState.load(state, (source + "\n" + assertion).byteInputStream(), "@calculator-test", state.globals())
        LuaThread.runMain(state, closure)
    }
    private fun check(node: Node, expected: String) = run(code(node), """
        local function equal(a,b)
            if type(b) == 'table' then
                assert(type(a) == 'table' and #a == #b)
                for i = 1, #b do equal(a[i], b[i]) end
            else assert(math.abs(a-b) <= 1e-9 * math.max(1, math.abs(b)), tostring(a) .. ' != ' .. tostring(b)) end
        end
        equal(answer, $expected)
    """.trimIndent())
    private fun failure(node: Node, text: String, other: List<Node> = emptyList(), edges: List<DataEdge> = emptyList()) {
        val error = assertThrows(LuaError::class.java) { run(code(node, other, edges)) }
        assertTrue(error.message.orEmpty().contains(text), error.message)
        assertTrue(error.message.orEmpty().contains(node.id.toString()), error.message)
    }
    @Test fun `all number operations execute in Cobalt`() {
        val expected = mapOf("add" to "11", "subtract" to "5", "multiply" to "24", "divide" to "8/3", "modulo" to "2", "power" to "512", "sqrt" to "math.sqrt(8)")
        expected.forEach { (op, value) -> check(node("number", op, a = listOf(8.0), b = listOf(3.0)), value) }
    }
    @Test fun `all vector operations and both dimensions execute in Cobalt`() {
        for (n in 2..3) {
            val a = (1..n).map(Int::toDouble); val b = List(n) { 2.0 }
            check(node("vector", "add", n, a, b), (1..n).joinToString(",", "{", "}") { "${it+2}" })
            check(node("vector", "subtract", n, a, b), (1..n).joinToString(",", "{", "}") { "${it-2}" })
            check(node("vector", "scale", n, a, listOf(2.0)), (1..n).joinToString(",", "{", "}") { "${it*2}" })
            val sum = a.sumOf { it*it }
            check(node("vector", "length", n, a), "math.sqrt($sum)")
            check(node("vector", "normalize", n, a), a.joinToString(",", "{", "}") { "$it/math.sqrt($sum)" })
            check(node("vector", "dot", n, a, b), "${a.sum()*2}")
        }
        check(node("vector", "cross", 3, listOf(1.0,0.0,0.0), listOf(0.0,1.0,0.0)), "{0,0,1}")
    }
    @Test fun `all matrix operations and sizes execute in Cobalt`() {
        for (n in 2..4) {
            val a = (0 until n*n).map { if (it/n == it%n) (it/n+1).toDouble() else 0.0 }
            fun expected(f: (Int, Int) -> String) = (0 until n).joinToString(",", "{", "}") { r -> (0 until n).joinToString(",", "{", "}") { c -> f(r,c) } }
            check(node("matrix", "add", n, a, a), expected { r,c -> if (r==c) "${2*(r+1)}" else "0" })
            check(node("matrix", "subtract", n, a, a), expected { _,_ -> "0" })
            check(node("matrix", "scale", n, a, listOf(2.0)), expected { r,c -> if (r==c) "${2*(r+1)}" else "0" })
            check(node("matrix", "matmul", n, a, a), expected { r,c -> if (r==c) "${(r+1)*(r+1)}" else "0" })
            check(node("matrix", "transpose", n, a), expected { r,c -> if (r==c) "${r+1}" else "0" })
            check(node("matrix", "inverse", n, a), expected { r,c -> if (r==c) "1/${r+1}" else "0" })
            check(node("matrix", "determinant", n, a), "${(1..n).reduce(Int::times)}")
            if (n < 4) check(node("matrix", "matvec", n, a, List(n) { 2.0 }), (1..n).joinToString(",", "{", "}") { "${it*2}" })
        }
        val pivot = listOf(0.0,2.0,1.0,3.0)
        check(node("matrix", "determinant", 2, pivot), "-2")
        check(node("matrix", "inverse", 2, pivot), "{{-1.5,1},{0.5,0}}")
        check(node("matrix", "transpose", 2, pivot), "{{0,1},{2,3}}")
        check(node("matrix", "matmul", 2, pivot, listOf(1.0,2.0,3.0,4.0)), "{{6,8},{10,14}}")
    }
    @Test fun `runtime rejects invalid scalar operations and singular inverse`() {
        for (op in listOf("divide", "modulo")) failure(node("number", op, a = listOf(1.0)), "durch null")
        failure(node("number", "sqrt", a = listOf(-1.0)), "negativen")
        failure(node("vector", "normalize"), "Nullvektor")
        failure(node("matrix", "inverse"), "singulaer")
        failure(node("matrix", "determinant"), "singulaer")
        failure(node("matrix", "inverse", 2, listOf(1.0,1.0,1.0,1.0+1e-16)), "singulaer")
        // The threshold is relative to the input scale, rather than an absolute epsilon.
        check(node("matrix", "inverse", 2, listOf(1e-100,0.0,0.0,1e-100)), "{{1e100,0},{0,1e100}}")
    }
    @Test fun `dynamic types and dimensions fail with input and node context`() {
        val get = Node(type = NodeTypeId("variable.get"), params = mapOf("name" to "dynamic"))
        for ((kind, lua, text) in listOf(Triple("number", "'text'", "endliche Zahl"), Triple("vector", "{1,2}", "Dimension 3"), Triple("matrix", "{{1,2},{3,4}}", "Groesse 3"), Triple("matrix", "{{1,2,3},{1,2},{1,2,3}}", "A[2]"))) {
            val node = node(kind)
            val error = assertThrows(LuaError::class.java) { run("dynamic = $lua\n" + code(node, listOf(get), listOf(DataEdge(PinRef(get.id,"value"), PinRef(node.id,"a"))))) }
            assertTrue(error.message.orEmpty().contains(text), error.message)
            assertTrue(error.message.orEmpty().contains(node.id.toString()))
        }
    }
    @Test fun `resolver filters unavailable operations and exposes result types`() {
        val registry = NodeTypeRegistry()
        assertEquals(3, registry.all().count { it.category == "Mathematik" })
        assertNotNull(registry[NodeTypeId("operator.binary")])
        for (kind in listOf("number", "vector", "matrix")) {
            val node = Node(type = NodeTypeId("math.$kind"), params = MathNodes.defaults(NodeTypeId("math.$kind")))
            assertTrue(GraphValidator.isValid(NodeGraph(listOf(node))))
            assertEquals("add", MathNodes.operation(node))
            assertEquals(3, MathNodes.dimension(node))
            assertTrue(registry.resolve(node)!!.pins.none { it is ExecPin })
        }
        for ((kind, op, result) in listOf(Triple("vector","dot",DataType.NUMBER), Triple("matrix","matvec",DataType.VECTOR), Triple("matrix","inverse",DataType.MATRIX))) {
            assertEquals(result, registry.resolve(node(kind,op))!!.pins.filterIsInstance<DataPin>().last().dataType)
        }
        assertFalse("cross" in MathNodes.operations(node("vector",n=2)))
        assertFalse("matvec" in MathNodes.operations(node("matrix",n=4)))
    }
    @Test fun `known dimension conflicts and invalid values identify the input`() {
        val a = node("vector",n=2); val b = node("vector")
        val graph = NodeGraph(listOf(a,b), dataConnections = listOf(DataEdge(PinRef(a.id,"result"),PinRef(b.id,"a"))))
        assertFalse(GraphValidator.isValid(graph))
        assertTrue(GraphValidator.problems(graph).any { it.nodeId == b.id && "a" in it.message && "Dimension" in it.message })
        for (invalid in listOf("NaN", Double.NaN, Double.POSITIVE_INFINITY)) {
            val bad = b.copy(params = b.params + ("a_1" to invalid))
            assertFalse(GraphValidator.isValid(NodeGraph(listOf(bad))))
            assertTrue(GraphValidator.problems(NodeGraph(listOf(bad))).any { it.nodeId == b.id && "a_1" in it.message })
        }
    }
    @Test fun `invalid dimensions and unsupported operations are rejected without allocating components`() {
        for (dimension in listOf<Any>(0, 1, 5, -1, Int.MAX_VALUE, 2.5, Double.NaN, "3")) {
            val bad = node("matrix").copy(params = node("matrix").params + ("dimension" to dimension))
            assertFalse(GraphValidator.isValid(NodeGraph(listOf(bad))))
            assertTrue(GraphValidator.problems(NodeGraph(listOf(bad))).any { "Dimension" in it.message })
        }
        for (bad in listOf(node("vector", "cross", 2), node("matrix", "matvec", 4)))
            assertFalse(GraphValidator.isValid(NodeGraph(listOf(bad))))
        val a = node("matrix", n=2); val b = node("matrix", "matmul", 3)
        val graph = NodeGraph(listOf(a,b), dataConnections=listOf(DataEdge(PinRef(a.id,"result"),PinRef(b.id,"b"))))
        assertFalse(GraphValidator.isValid(graph))
        assertTrue(GraphValidator.problems(graph).any { it.nodeId == b.id && "b" in it.message })
    }
    @Test fun `changing configuration retains matching components and removes only unusable connections`() {
        val a = node("vector",a=listOf(1.0,2.0,3.0)); val b = node("vector")
        val edge = DataEdge(PinRef(a.id,"result"),PinRef(b.id,"a"))
        val graph = NodeGraph(listOf(a,b),dataConnections=listOf(edge))
        val op = MathNodes.change(graph,a,mapOf("operation" to "subtract"))
        assertEquals(listOf(edge),op.graph.dataConnections)
        val dim = MathNodes.change(graph,a,mapOf("dimension" to 2))
        assertEquals(listOf(edge),dim.removed)
        assertEquals(1.0,dim.graph.nodes.first().params["a_1"])
        val small = node("matrix",n=2,a=listOf(1.0,2.0,3.0,4.0))
        val large = MathNodes.change(NodeGraph(listOf(small)),small,mapOf("dimension" to 4)).graph.nodes.single()
        assertEquals(4.0,large.params["a_2_2"])
        assertEquals(0.0,large.params["a_4_4"])
    }
    @Test fun `connected values override constants shared dependencies work and helper is emitted once`() {
        val a = node("vector", a=listOf(1.0,2.0,3.0), b=listOf(0.0,0.0,0.0))
        val dot = node("vector","dot")
        val edges = listOf("a","b").map { DataEdge(PinRef(a.id,"result"),PinRef(dot.id,it)) }
        val source = code(dot,listOf(a),edges)
        assertEquals(1,Regex("local function __ccvisual_math").findAll(source).count())
        run(source,"assert(answer == 14)")
        val binary = Node(type=NodeTypeId("operator.binary"),params=mapOf("operator" to "+"))
        val number = node("number",a=listOf(3.0))
        val set = Node(type=NodeTypeId("variable.set"),params=mapOf("name" to "answer"))
        run(LuaCodeGenerator(NodeTypeRegistry()).generate(NodeGraph(listOf(binary,number,set),dataConnections=
            listOf("left","right").map { DataEdge(PinRef(number.id,"result"),PinRef(binary.id,it)) } + DataEdge(PinRef(binary.id,"result"),PinRef(set.id,"value")))),"assert(answer == 6)")
    }
    @Test fun `graph edits propagate calculator changes through preserved statements`() {
        var doc = ProjectDocuments.editLua(ProjectDocument(path="main.lua"),"answer = 1\n")
        val set = doc.graph.nodes.single()
        val number = node("number", a=listOf(2.0),b=listOf(3.0))
        doc = ProjectDocuments.editGraph(doc,doc.graph.copy(nodes=doc.graph.nodes+number,dataConnections=listOf(DataEdge(PinRef(number.id,"result"),PinRef(set.id,"value")))))
        run(doc.source,"assert(answer == 5)")
        doc = ProjectDocuments.editGraph(doc,doc.graph.copy(nodes=doc.graph.nodes.map { if(it.id == number.id) it.copy(params=it.params+("operation" to "multiply")) else it }))
        run(doc.source,"assert(answer == 6)")
    }
    @Test fun `unrecognized Lua calculator expressions survive source preservation without duplicate runtime`() {
        val original = code(node("number", a=listOf(2.0), b=listOf(3.0)))
        val parsed = LuaGraphParser().parse(original)
        assertTrue(parsed.nodes.none { MathNodes.kind(it) != null })
        val regenerated = LuaCodeGenerator(NodeTypeRegistry()).generate(parsed)
        assertEquals(1, Regex("local function __ccvisual_math").findAll(regenerated).count())
        run(regenerated, "assert(answer == 5)")
        val doc = ProjectDocuments.editLua(ProjectDocument(path="main.lua"),original)
        assertEquals(original,doc.source)
    }
    @Test fun `project disk snapshots restore all flat components connections and calculator nodes`() {
        val matrix = node("matrix", "matvec", 3, (1..9).map(Int::toDouble), listOf(1.0,2.0,3.0))
        val vector = node("vector", "length")
        val number = node("number", "multiply", a=listOf(2.0), b=listOf(3.0))
        val matrix4 = node("matrix", n=4, a=(1..16).map(Int::toDouble), b=(17..32).map(Int::toDouble))
        val graph = NodeGraph(listOf(matrix,vector,number,matrix4),dataConnections=listOf(
            DataEdge(PinRef(matrix.id,"result"),PinRef(vector.id,"a")),
            DataEdge(PinRef(vector.id,"result"),PinRef(number.id,"a"))))
        val initial = LuaProject.create(graph=graph)
        val versioned = ProjectOperations.version(initial,"calculators",42)
        val restored = ProjectCodec.copy(versioned)
        assertEquals(versioned,restored)
        assertEquals(graph,restored.files.documents.single().graph)
        assertEquals(graph,restored.versions.single().files.documents.single().graph)
        val changed = ProjectOperations.update(restored,ProjectDocuments.editGraph(restored.files.documents.single(),NodeGraph()))
        assertEquals(graph,ProjectOperations.restore(changed,restored.versions.single().id).files.documents.single().graph)
    }
}

package dev.counterproof.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import dev.counterproof.app.designsystem.theme.AppTheme
import dev.counterproof.app.engine.probe.EdgeV
import dev.counterproof.app.engine.probe.ParamSpec
import dev.counterproof.app.engine.probe.ParamType
import dev.counterproof.app.engine.probe.Probe
import dev.counterproof.app.engine.probe.ProbeValue
import dev.counterproof.app.fixtures.CaseFixtures
import dev.counterproof.app.presentation.components.builder.ForceLayout
import dev.counterproof.app.presentation.components.builder.GRAPH_PAD
import dev.counterproof.app.presentation.components.builder.GraphCanvasEditor
import dev.counterproof.app.presentation.components.builder.ReductionTheatre
import dev.counterproof.app.presentation.components.builder.StructureBuilder
import dev.counterproof.app.presentation.components.builder.TREE_PAD
import dev.counterproof.app.presentation.components.builder.TreeCanvasEditor
import dev.counterproof.app.presentation.components.builder.TreeEditorMath
import dev.counterproof.app.presentation.components.rulings.AnswerBlockUi
import dev.counterproof.app.presentation.components.rulings.RulingCard
import dev.counterproof.app.presentation.components.rulings.RulingCardUi
import dev.counterproof.app.presentation.components.rulings.RulingLaneUi
import dev.counterproof.app.presentation.screens.bench.ParamUi
import dev.counterproof.app.presentation.screens.bench.ReductionUi
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The tree and graph canvas editors, headless: semantics, chips, gestures, read-only embeddings and tiny canvases. */
@OptIn(ExperimentalTestApi::class)
class TreeGraphBuilderUiTest {
    private fun schemaParam(caseId: String): ParamSpec = runBlocking { CaseFixtures.loadSpec(caseId) }.manifest.schema.params.single()

    private fun ComposeUiTest.assertState(label: String, state: String) {
        onNodeWithContentDescription("Structure builder for $label").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state))
    }

    /** A StructureBuilder over one parameter whose value follows `onChange`. */
    private class Built(initial: ParamUi) {
        var param by mutableStateOf(initial)
        var commits = 0
    }

    private fun ComposeUiTest.built(param: ParamUi, enabled: Boolean = true): Built {
        val b = Built(param)
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(360.dp)) {
                    StructureBuilder(
                        params = listOf(b.param),
                        selected = 0,
                        onSelect = {},
                        onChange = { _, v -> b.param = b.param.copy(value = v) },
                        onCommit = { b.commits++ },
                        onBrush = { _, _ -> },
                        reduceMotion = true,
                        enabled = enabled,
                    )
                }
            }
        }
        waitForIdle()
        return b
    }

    // --- Trees ---

    @Test
    fun `a bundled S02 tree builds through StructureBuilder and the + Child chip appends under the root`() = runComposeUiTest {
        val spec = schemaParam("ancestor-walk")
        val b = built(ParamUi(spec.name, spec.type, ProbeValue.TreeV(listOf(-1, 0, 1, 2)), builderMax = spec.builderMax))
        assertState("parent", "4 nodes · height 3")

        onNodeWithText("+ Child").performClick()
        waitForIdle()

        assertEquals(ProbeValue.TreeV(listOf(-1, 0, 1, 2, 0)), b.param.value)
        assertEquals(1, b.commits)
        assertState("parent", "5 nodes · height 3")
        onNodeWithText("− Remove leaf").performClick()
        waitForIdle()
        assertEquals(ProbeValue.TreeV(listOf(-1, 0, 1, 2)), b.param.value)
    }

    @Test
    fun `a bundled S03 bamboo of 2048 nodes shows the view-only summary`() = runComposeUiTest {
        val spec = schemaParam("tree-height-recursive")
        built(ParamUi(spec.name, spec.type, ProbeValue.TreeV(List(2048) { it - 1 }), builderMax = spec.builderMax))

        assertState("parent", "2048 nodes · height 2047")
        onNodeWithText("View-only above 64 nodes").assertExists()
        onNodeWithText("2048 nodes · height 2047 · max degree 2").assertExists()
        onNodeWithText("+ Child").assertDoesNotExist()
    }

    private class TreeHost(initial: List<Int>) {
        var parent by mutableStateOf(initial)
        var commits = 0
    }

    private fun ComposeUiTest.tree(initial: List<Int>, maxNodes: Int = 12): TreeHost {
        val t = TreeHost(initial)
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(320.dp)) {
                    TreeCanvasEditor(t.parent, minNodes = 1, maxNodes = maxNodes, label = "parent", onChange = { t.parent = it }, onCommit = { t.commits++ })
                }
            }
        }
        waitForIdle()
        return t
    }

    private fun TouchInjectionScope.treeNode(parent: List<Int>, i: Int): Offset {
        val geo = TreeEditorMath.layout(parent, width.toFloat(), height.toFloat(), TREE_PAD.toPx())
        return Offset(geo.xs[i], geo.ys[i])
    }

    @Test
    fun `dragging a tree node into empty space adds a child to it`() = runComposeUiTest {
        val t = tree(listOf(-1, 0, 0))
        onNodeWithContentDescription("Structure builder for parent").performTouchInput {
            val from = treeNode(t.parent, 1)
            swipe(from, Offset(from.x, height / 2f), durationMillis = 200)
        }
        waitForIdle()

        assertEquals(listOf(-1, 0, 0, 1), t.parent)
        assertEquals(1, t.commits)
    }

    @Test
    fun `dropping a tree node on another re-parents it and renumbers breadth-first`() = runComposeUiTest {
        val t = tree(listOf(-1, 0, 0, 1))
        onNodeWithContentDescription("Structure builder for parent").performTouchInput {
            swipe(treeNode(t.parent, 3), treeNode(t.parent, 2), durationMillis = 200)
        }
        waitForIdle()

        assertEquals(listOf(-1, 0, 0, 2), t.parent)
        assertTrue(TreeEditorMath.isValid(t.parent))
    }

    @Test
    fun `dropping a tree node into its own subtree changes nothing`() = runComposeUiTest {
        val t = tree(listOf(-1, 0, 1, 2))
        onNodeWithContentDescription("Structure builder for parent").performTouchInput {
            swipe(treeNode(t.parent, 1), treeNode(t.parent, 3), durationMillis = 200)
        }
        waitForIdle()

        assertEquals(listOf(-1, 0, 1, 2), t.parent)
        assertEquals(0, t.commits)
    }

    @Test
    fun `the long-press menu deletes a tree node and lifts its children`() = runComposeUiTest {
        val t = tree(listOf(-1, 0, 0, 1))
        onNodeWithContentDescription("Structure builder for parent").performTouchInput { longClick(treeNode(t.parent, 1)) }
        waitForIdle()
        onNodeWithText("Delete node").performClick()
        waitForIdle()

        assertEquals(listOf(-1, 0, 0), t.parent)
        assertEquals(1, t.commits)
    }

    // --- Graphs ---

    private val unweighted = ParamType.GraphP(1, 64, 256, directed = false, weightMin = 1, weightMax = 1, simple = true)
    private val weighted = unweighted.copy(weightMax = 5)

    private class GraphHost(initial: ProbeValue.GraphV) {
        var graph by mutableStateOf(initial)
        var commits = 0
    }

    private fun ComposeUiTest.graph(initial: ProbeValue.GraphV, type: ParamType.GraphP = unweighted): GraphHost {
        val g = GraphHost(initial)
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(300.dp)) {
                    GraphCanvasEditor(g.graph, type, maxNodes = 16, label = "g", onChange = { g.graph = it }, onCommit = { g.commits++ }, reduceMotion = true)
                }
            }
        }
        waitForIdle()
        return g
    }

    /** The editor's settled layout, replayed: the graph arrives (canvas still 0 x 0), then the canvas size. */
    private fun TouchInjectionScope.settled(g: ProbeValue.GraphV): ForceLayout {
        // Read the node size here: inside the layout's apply block, `width` / `height` would be the layout's own.
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = GRAPH_PAD.toPx()
        return ForceLayout().apply {
            setGraph(g.n, g.edges)
            settle()
            setBounds(w, h, pad)
            settle()
        }
    }

    private fun ForceLayout.at(i: Int) = Offset(xs[i], ys[i])

    @Test
    fun `bundled R17 and R20 graphs build through StructureBuilder and + Node adds a node`() = runComposeUiTest {
        val r20 = schemaParam("bfs-on-weights")
        val b = built(ParamUi(r20.name, r20.type, ProbeValue.GraphV(3, listOf(EdgeV(0, 2, 3), EdgeV(0, 1, 1), EdgeV(1, 2, 1)), false), builderMax = r20.builderMax))
        assertState("g", "3 nodes, 3 edges · undirected")
        onNodeWithText("Move").assertExists()
        onNodeWithText("Link").assertExists()

        onNodeWithText("+ Node").performClick()
        waitForIdle()

        assertEquals(4, (b.param.value as ProbeValue.GraphV).n)
        assertEquals(3, (b.param.value as ProbeValue.GraphV).edges.size)
        assertState("g", "4 nodes, 3 edges · undirected")
    }

    @Test
    fun `a bundled R17 graph renders read-only without chips`() = runComposeUiTest {
        val r17 = schemaParam("connected-by-degree")
        built(ParamUi(r17.name, r17.type, ProbeValue.GraphV(4, listOf(EdgeV(0, 1), EdgeV(2, 3)), false), builderMax = r17.builderMax), enabled = false)

        assertState("g", "4 nodes, 2 edges · undirected")
        onNodeWithText("+ Node").assertDoesNotExist()
        onNodeWithText("Link").assertDoesNotExist()
    }

    @Test
    fun `a tap on empty canvas adds a node`() = runComposeUiTest {
        val g = graph(ProbeValue.GraphV(1, emptyList(), false))
        onNodeWithContentDescription("Structure builder for g").performTouchInput {
            click(Offset(GRAPH_PAD.toPx() + 4f, GRAPH_PAD.toPx() + 4f))
        }
        waitForIdle()

        assertEquals(2, g.graph.n)
        assertEquals(1, g.commits)
    }

    @Test
    fun `in Move mode dropping a node on another adds an edge`() = runComposeUiTest {
        val g = graph(ProbeValue.GraphV(2, emptyList(), false))
        onNodeWithContentDescription("Structure builder for g").performTouchInput {
            val layout = settled(g.graph)
            swipe(layout.at(0), layout.at(1), durationMillis = 250)
        }
        waitForIdle()

        assertEquals(listOf(EdgeV(0, 1)), g.graph.edges)
        assertEquals(1, g.commits)
    }

    @Test
    fun `in Link mode a rubber band from one node to another adds a directed edge`() = runComposeUiTest {
        val type = unweighted.copy(directed = true)
        val g = graph(ProbeValue.GraphV(3, emptyList(), true), type)
        onNodeWithText("Link").performClick()
        waitForIdle()
        onNodeWithContentDescription("Structure builder for g").performTouchInput {
            val layout = settled(g.graph)
            swipe(layout.at(2), layout.at(0), durationMillis = 250)
        }
        waitForIdle()

        assertEquals(listOf(EdgeV(2, 0)), g.graph.edges)
        assertState("g", "3 nodes, 1 edges · directed")
    }

    @Test
    fun `a tap on an edge opens Edit weight and Delete edge`() = runComposeUiTest {
        val g = graph(ProbeValue.GraphV(2, listOf(EdgeV(0, 1, 2)), false), weighted)
        val tapEdge: TouchInjectionScope.() -> Unit = {
            val layout = settled(g.graph)
            click((layout.at(0) + layout.at(1)) / 2f)
        }
        onNodeWithContentDescription("Structure builder for g").performTouchInput(tapEdge)
        waitForIdle()
        onNodeWithText("Edit weight…").assertExists()
        onNodeWithText("Delete edge").performClick()
        waitForIdle()

        assertEquals(emptyList(), g.graph.edges)
        assertEquals(1, g.commits)
    }

    @Test
    fun `a tapped node shows Delete node in the toolbar, a tap on empty space clears it, and the pill deletes it`() = runComposeUiTest {
        val g = graph(ProbeValue.GraphV(3, listOf(EdgeV(0, 1), EdgeV(1, 2)), false))
        onNodeWithText("Click to select", substring = true).assertExists()
        onNodeWithText("Delete node").assertDoesNotExist()

        onNodeWithContentDescription("Structure builder for g").performTouchInput { click(settled(g.graph).at(1)) }
        waitForIdle()
        onNodeWithText("Delete node").assertExists()

        // A tap on empty space only clears the selection (no node is added).
        onNodeWithContentDescription("Structure builder for g").performTouchInput { click(Offset(GRAPH_PAD.toPx() + 2f, height - GRAPH_PAD.toPx() / 2f)) }
        waitForIdle()
        onNodeWithText("Delete node").assertDoesNotExist()
        assertEquals(3, g.graph.n)

        onNodeWithContentDescription("Structure builder for g").performTouchInput { click(settled(g.graph).at(1)) }
        waitForIdle()
        onNodeWithText("Delete node").performClick()
        waitForIdle()
        assertEquals(ProbeValue.GraphV(2, emptyList(), false), g.graph)
        assertEquals(1, g.commits)
    }

    @Test
    fun `the Delete key removes the tapped node`() = runComposeUiTest {
        val g = graph(ProbeValue.GraphV(3, listOf(EdgeV(0, 1), EdgeV(1, 2)), false))
        onNodeWithContentDescription("Structure builder for g").performTouchInput { click(settled(g.graph).at(2)) }
        waitForIdle()
        onNodeWithContentDescription("Structure builder for g").performKeyInput { pressKey(Key.Delete) }
        waitForIdle()
        assertEquals(ProbeValue.GraphV(2, listOf(EdgeV(0, 1)), false), g.graph)
        assertEquals(1, g.commits)
    }

    @Test
    fun `the node menu deletes a node with its edges`() = runComposeUiTest {
        val g = graph(ProbeValue.GraphV(3, listOf(EdgeV(0, 1), EdgeV(1, 2)), false))
        onNodeWithContentDescription("Structure builder for g").performTouchInput { longClick(settled(g.graph).at(1)) }
        waitForIdle()
        onNodeWithText("Delete node").performClick()
        waitForIdle()

        assertEquals(ProbeValue.GraphV(2, emptyList(), false), g.graph)
    }

    @Test
    fun `a graph above 64 nodes shows the view-only summary`() = runComposeUiTest {
        graph(ProbeValue.GraphV(80, List(79) { EdgeV(it, it + 1, 2) }, false), weighted)

        assertState("g", "80 nodes, 79 edges · undirected")
        onNodeWithText("View-only above 64 nodes").assertExists()
        onNodeWithText("80 nodes · 79 edges · undirected · weights 1 to 5").assertExists()
        onNodeWithText("+ Node").assertDoesNotExist()
    }

    // --- Read-only embeddings ---

    @Test
    fun `the reduction theatre shows tree and graph frames as they shrink`() = runComposeUiTest {
        val treeType = ParamType.TreeP(1, 64)
        val graphType = unweighted
        var reduction by mutableStateOf(
            ReductionUi(Probe(ProbeValue.TreeV(listOf(-1, 0, 1))), Probe(ProbeValue.TreeV(listOf(-1, 0, 1, 2, 0))), "drop-chunks", 5, 3, evaluations = 4, frame = 1),
        )
        var param by mutableStateOf(ParamUi("parent", treeType, ProbeValue.TreeV(listOf(-1, 0, 1))))
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(320.dp)) { ReductionTheatre(reduction, param, 0) }
            }
        }
        waitForIdle()
        onNodeWithContentDescription("Shrink progress").assertExists()
        assertState("parent", "3 nodes · height 2")
        onNodeWithText("+ Child").assertDoesNotExist()

        reduction = reduction.copy(probe = Probe(ProbeValue.TreeV(listOf(-1, 0))), previous = reduction.probe, toElements = 2, frame = 2)
        waitForIdle()
        assertState("parent", "2 nodes · height 1")

        val from = ProbeValue.GraphV(6, listOf(EdgeV(0, 1), EdgeV(1, 2), EdgeV(2, 0), EdgeV(3, 4), EdgeV(4, 5)), false)
        val to = ProbeValue.GraphV(4, listOf(EdgeV(0, 1), EdgeV(2, 3)), false)
        param = ParamUi("g", graphType, to)
        reduction = ReductionUi(Probe(to), Probe(from), "drop-edges", 11, 6, evaluations = 9, frame = 3)
        waitForIdle()
        assertState("g", "4 nodes, 2 edges · undirected")
        onNodeWithText("+ Node").assertDoesNotExist()
        onRoot().captureToImage()
    }

    @Test
    fun `a ruling card for A08 draws its graph representative read-only`() = runComposeUiTest {
        val a08 = schemaParam("count-components")
        val card = RulingCardUi(
            classId = 0,
            representativeText = "g = 4 nodes: (0, 1), (2, 3)",
            params = listOf(ParamUi(a08.name, a08.type, ProbeValue.GraphV(4, listOf(EdgeV(0, 1), EdgeV(2, 3)), false), builderMax = a08.builderMax)),
            blocks = listOf(AnswerBlockUi(0, listOf(0, 1), "2", majority = true), AnswerBlockUi(1, listOf(2), "1", majority = false)),
        )
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(360.dp)) { RulingCard(card, lanes = listOf(RulingLaneUi(0, "DFS"), RulingLaneUi(1, "Union-find"), RulingLaneUi(2, "From 0")), onDecide = {}) }
            }
        }
        waitForIdle()

        assertState("g", "4 nodes, 2 edges · undirected")
        onNodeWithText("+ Node").assertDoesNotExist()
        onNodeWithText("g = 4 nodes: (0, 1), (2, 3)").assertExists()
        onRoot().captureToImage()
    }

    // --- Tiny canvases ---

    /**
     * Audit of Epic 10: a Move-mode drag torn down mid-gesture (the editor turned read-only, as when a Bout ends under
     * the person's finger) ends with Compose's synthetic, already consumed up, which the editor took for a drop on empty
     * space: the node stayed where the pointer left it, pinned. It now goes back, unpinned, and nothing is committed.
     */
    @Test
    fun `a node drag torn down mid-gesture puts the node back unpinned`() = runComposeUiTest {
        val g = GraphHost(ProbeValue.GraphV(2, emptyList(), false))
        var readOnly by mutableStateOf(false)
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(300.dp)) {
                    GraphCanvasEditor(g.graph, unweighted, maxNodes = 16, label = "g", onChange = { g.graph = it }, onCommit = { g.commits++ }, readOnly = readOnly, reduceMotion = true)
                }
            }
        }
        waitForIdle()
        var start = Offset.Zero
        onNodeWithContentDescription("Structure builder for g").performTouchInput {
            start = settled(g.graph).at(0)
            val centre = Offset(width / 2f, height / 2f)
            down(start)
            moveTo((start + centre) / 2f)
            moveTo(centre)
        }
        waitForIdle()
        readOnly = true
        waitForIdle()
        readOnly = false
        waitForIdle()
        onNodeWithContentDescription("Structure builder for g").performTouchInput { up() }
        waitForIdle()

        onNodeWithContentDescription("Structure builder for g").performTouchInput { longClick(start) }
        waitForIdle()
        onNodeWithText("Delete node").assertExists()
        onNodeWithText("Unpin").assertDoesNotExist()
        assertEquals(0, g.commits, "nothing was dropped")
    }

    /**
     * Audit of Epic 10: Compose tears a gesture down with a synthetic, already consumed up; the tree editor took it for a
     * drop, so a drag over a valid parent re-parented the node on an editor that had just turned read-only. Now nothing
     * is edited and the canvas (no band, no drop ring) draws exactly as before the drag.
     */
    @Test
    fun `a tree drag torn down mid-gesture leaves no drop ring behind`() = runComposeUiTest {
        val t = TreeHost(listOf(-1, 0, 0))
        var readOnly by mutableStateOf(false)
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.width(320.dp)) {
                    TreeCanvasEditor(t.parent, minNodes = 1, maxNodes = 12, label = "parent", onChange = { t.parent = it }, onCommit = { t.commits++ }, readOnly = readOnly, reduceMotion = true)
                }
            }
        }
        waitForIdle()
        val canvas = onNodeWithContentDescription("Structure builder for parent")
        val before = canvas.captureToImage().toPixelMap().buffer.copyOf()
        canvas.performTouchInput {
            val from = treeNode(t.parent, 2)
            val over = treeNode(t.parent, 1)
            down(from)
            moveTo((from + over) / 2f)
            moveTo(over) // a valid new parent: the drop ring is on node 1
        }
        waitForIdle()
        readOnly = true
        waitForIdle()
        readOnly = false
        waitForIdle()
        canvas.performTouchInput { up() }
        waitForIdle()

        val after = canvas.captureToImage().toPixelMap().buffer
        assertEquals(listOf(-1, 0, 0), t.parent, "a torn-down drag is not a drop")
        assertEquals(0, t.commits)
        assertTrue(before.contentEquals(after), "the canvas draws as it did before the drag")
    }

    @Test
    fun `both editors survive 0 x 0 and 48 x 48 dp canvases`() = runComposeUiTest {
        var side by mutableStateOf(0)
        setContent {
            AppTheme(isDarkMode = true) {
                Box(Modifier.size(side.dp)) {
                    TreeCanvasEditor(listOf(-1, 0, 0, 1, 1), minNodes = 1, maxNodes = 12, label = "parent", onChange = {}, onCommit = {})
                }
                Box(Modifier.size(side.dp)) {
                    GraphCanvasEditor(ProbeValue.GraphV(6, listOf(EdgeV(0, 1), EdgeV(1, 2), EdgeV(3, 4)), false), unweighted, maxNodes = 16, label = "g", onChange = {}, onCommit = {})
                }
            }
        }
        waitForIdle()
        side = 48
        waitForIdle()
        onRoot().captureToImage()
        assertState("parent", "5 nodes · height 2")
        assertState("g", "6 nodes, 3 edges · undirected")
    }
}

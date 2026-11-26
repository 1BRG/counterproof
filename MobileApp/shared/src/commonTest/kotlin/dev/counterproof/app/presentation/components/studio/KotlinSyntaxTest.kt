package dev.counterproof.app.presentation.components.studio

import kotlin.test.Test
import kotlin.test.assertEquals

class KotlinSyntaxTest {
    private fun kinds(line: String): List<Pair<String, SyntaxKind>> = KotlinSyntax.tokenize(line).map { line.substring(it.start, it.end) to it.kind }

    @Test
    fun classifiesTheNorthStarSample() {
        assertEquals(
            listOf(
                "fun" to SyntaxKind.Keyword,
                "solve" to SyntaxKind.Function,
                "(" to SyntaxKind.Operator,
                "g" to SyntaxKind.Ident,
                ":" to SyntaxKind.Operator,
                "Graph" to SyntaxKind.Type,
                "):" to SyntaxKind.Operator,
                "Boolean" to SyntaxKind.Type,
                "{" to SyntaxKind.Operator,
            ),
            kinds("fun solve(g: Graph): Boolean {"),
        )
    }

    @Test
    fun keepsMultiCharOperatorsAndNumbersWhole() {
        val tokens = kinds("return g.m == g.n - 1")
        assertEquals("return" to SyntaxKind.Keyword, tokens.first())
        assertEquals(true, ("==" to SyntaxKind.Operator) in tokens)
        assertEquals("1" to SyntaxKind.Number, tokens.last())
        assertEquals(listOf(">=" to SyntaxKind.Operator), kinds("a != b && x >= 0").filter { it.first == ">=" })
    }

    @Test
    fun stringsAndCommentsSwallowTheirContents() {
        assertEquals(
            listOf("val" to SyntaxKind.Keyword, "s" to SyntaxKind.Ident, "=" to SyntaxKind.Operator, "\"tr\\\"ee\"" to SyntaxKind.String, "// fun note" to SyntaxKind.Comment),
            kinds("val s = \"tr\\\"ee\" // fun note"),
        )
    }

    @Test
    fun highlightKeepsTheTextVerbatim() {
        val line = "  count += 1 /* x */ until"
        assertEquals(line, KotlinSyntax.highlight(line).text)
    }
}

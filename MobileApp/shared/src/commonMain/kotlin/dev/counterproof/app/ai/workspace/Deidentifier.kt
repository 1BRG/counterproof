package dev.counterproof.app.ai.workspace

import dev.counterproof.app.ai.provider.AiProviderConfig
import dev.counterproof.app.engine.kite.ast.BinaryOp
import dev.counterproof.app.engine.kite.ast.Expr
import dev.counterproof.app.engine.kite.ast.ForIterable
import dev.counterproof.app.engine.kite.ast.FunDecl
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.ast.Program
import dev.counterproof.app.engine.kite.ast.RangeKind
import dev.counterproof.app.engine.kite.ast.SourceSpan
import dev.counterproof.app.engine.kite.ast.Stmt
import dev.counterproof.app.engine.kite.ast.WhenArm
import dev.counterproof.app.engine.kite.parse.ExprPrinter
import dev.counterproof.app.engine.kite.parse.Parser

/**
 * A source as an agent sees it: [text], and where each original line went (only lines that start a statement or a
 * function are mapped).
 */
class DeidentifiedSource(val text: String, private val displayOf: Map<Int, Int>) {
    private val originalOf: Map<Int, Int> = buildMap { for ((o, d) in displayOf) if (d !in this) put(d, o) }

    /** The line of [text] that original line [originalLine] became, or null when it starts no statement. */
    fun displayLine(originalLine: Int): Int? = displayOf[originalLine]

    /** The original line that line [displayLine] of [text] came from, or null. */
    fun originalLine(displayLine: Int): Int? = originalOf[displayLine]
}

/**
 * Renames identifiers before Kite sources reach a cloud model (blueprint Section 6.2, `KEY_AI_DEIDENTIFY`).
 *
 * Built once per case over all of its sources ([forSources]): helper functions become `f1, f2, ...` in declaration
 * order, parameters `p1, p2, ...` and locals and `for` variables `v1, v2, ...` in pre-order of first appearance. The
 * mapping is by name and shared by every source of the case, so a name means the same thing in the contract and in
 * every lane (a name met first as a parameter stays a `p` name everywhere). `solve` and `contract` keep their names, as
 * do builtins, types and member names. [deidentify] reprints a source through [Parser] and a Kite printer, which drops
 * comments and `//@target` statements; the result compiles to the same behaviour.
 *
 * Independently of de-identification, [stripTargetDirectives] removes `//@target` directives from every source shown
 * to an agent. This class only reads the engine's parser; it never changes Kite semantics.
 */
class Deidentifier private constructor(
    private val functions: Map<String, String>,
    private val variables: Map<String, String>,
) {
    private val forward: Map<String, String> = functions + variables
    private val reverse: Map<String, String> = buildMap {
        for ((original, renamed) in functions) put(renamed, original)
        for ((original, renamed) in variables) put(renamed, original)
    }

    /** True when there was nothing to rename. */
    val isEmpty: Boolean get() = forward.isEmpty()

    /** The renaming, original name to agent-facing name (functions and variables). */
    val mapping: Map<String, String> get() = forward

    /** [source] as the agent sees it. A source that does not parse is stripped and renamed token by token instead. */
    fun deidentify(source: String): String = deidentifyWithLines(source).text

    /** [deidentify], with the original-to-display line mapping. */
    fun deidentifyWithLines(source: String): DeidentifiedSource {
        val program = Parser.parse(source).program
            ?: return DeidentifiedSource(translateTextToDeidentified(stripTargetDirectives(source)), emptyMap())
        val printer = KitePrinter(rename = { variables[it] ?: it }, renameFunction = { functions[it] ?: it })
        val text = printer.print(program)
        return DeidentifiedSource(text, printer.lineMap)
    }

    /** The agent-facing name of [name] (a variable first, then a function); unknown names are returned unchanged. */
    fun toDeidentifiedName(name: String): String = variables[name] ?: functions[name] ?: name

    /** The original name of agent-facing [name]; unknown names are returned unchanged. */
    fun toOriginalName(name: String): String = reverse[name] ?: name

    /** An expression or name written by the agent (`v2`, `p1[3]`, `f1(p1)`) in original names. */
    fun translateExpressionToOriginal(expression: String): String = translateIdentifiers(expression, reverse)

    /** Code-like text (source lines, expressions, `name = value` lists) in agent-facing names. */
    fun translateTextToDeidentified(text: String): String = translateIdentifiers(text, forward)

    /** Code-like text from the agent in original names. */
    fun translateTextToOriginal(text: String): String = translateIdentifiers(text, reverse)

    override fun toString(): String = "Deidentifier(${functions.size} functions, ${variables.size} variables)"

    companion object {
        const val TARGET_DIRECTIVE: String = "//@target"

        /** Entry points whose names the engine looks up; never renamed. */
        val KEPT_FUNCTIONS: Set<String> = setOf("solve", "contract")

        /** No renaming at all. */
        val Identity: Deidentifier = Deidentifier(emptyMap(), emptyMap())

        /** Whether runs on [config] rename identifiers: only remote providers (cloud or the demo proxy), and only with the setting on. */
        fun enabledFor(config: AiProviderConfig, deidentify: Boolean): Boolean = deidentify && (config is AiProviderConfig.Cloud || config is AiProviderConfig.DemoProxy)

        /**
         * [source] with every `//@target` directive removed, the same way the Bench shows it: a line holding only a
         * directive disappears, code followed by an inline directive keeps the code. Trailing whitespace is trimmed.
         */
        fun stripTargetDirectives(source: String): String = source.trimEnd().lines().mapNotNull { line ->
            val at = line.indexOf(TARGET_DIRECTIVE)
            if (at < 0) {
                line
            } else {
                line.substring(0, at).trimEnd().takeIf { it.isNotBlank() }
            }
        }.joinToString("\n")

        /** The mapping for one case, built over [sources] in order (contract first, then the lanes, by convention). */
        fun forSources(sources: List<String>): Deidentifier {
            val programs = sources.mapNotNull { Parser.parse(it).program }
            val functions = LinkedHashMap<String, String>()
            for (program in programs) {
                for (fn in program.functions) {
                    if (fn.name !in KEPT_FUNCTIONS && fn.name !in functions) functions[fn.name] = "f${functions.size + 1}"
                }
            }
            val namer = VariableNamer(taken = functions.values.toSet())
            for (program in programs) {
                for (fn in program.functions) {
                    for (p in fn.params) namer.name(p.name, VariableNamer.PARAM)
                    namer.walk(fn.body)
                }
            }
            return Deidentifier(functions, namer.names)
        }

        /** Replaces whole identifiers outside string and char literals; a name right after `.` (a member) is kept. */
        internal fun translateIdentifiers(text: String, map: Map<String, String>): String {
            if (map.isEmpty() || text.isEmpty()) return text
            val out = StringBuilder(text.length)
            var i = 0
            while (i < text.length) {
                val c = text[i]
                when {
                    c == '"' || c == '\'' -> {
                        val end = literalEnd(text, i, c)
                        out.append(text, i, end)
                        i = end
                    }

                    c.isLetter() || c == '_' -> {
                        var j = i + 1
                        while (j < text.length && (text[j].isLetterOrDigit() || text[j] == '_')) j++
                        val word = text.substring(i, j)
                        val afterDot = previousNonSpace(text, i) == '.'
                        out.append(if (afterDot) word else map[word] ?: word)
                        i = j
                    }

                    c.isDigit() -> {
                        // A number such as 10L or 0x1F is one token: never rename its tail.
                        var j = i + 1
                        while (j < text.length && (text[j].isLetterOrDigit() || text[j] == '_')) j++
                        out.append(text, i, j)
                        i = j
                    }

                    else -> {
                        out.append(c)
                        i++
                    }
                }
            }
            return out.toString()
        }

        private fun literalEnd(text: String, start: Int, quote: Char): Int {
            var j = start + 1
            while (j < text.length) {
                when (text[j]) {
                    '\\' -> j += 2
                    quote -> return j + 1
                    else -> j++
                }
            }
            return text.length
        }

        private fun previousNonSpace(text: String, index: Int): Char? {
            var j = index - 1
            while (j >= 0 && text[j] == ' ') j--
            return if (j >= 0) text[j] else null
        }
    }
}

/** Assigns `p` and `v` names in pre-order of first appearance. */
private class VariableNamer(private val taken: Set<String>) {
    val names = LinkedHashMap<String, String>()
    private var params = 0
    private var locals = 0

    fun name(original: String, kind: Char) {
        if (original in names) return
        var candidate: String
        do {
            candidate = if (kind == PARAM) "p${++params}" else "v${++locals}"
        } while (candidate in taken)
        names[original] = candidate
    }

    fun walk(body: List<Stmt>) {
        for (s in body) stmt(s)
    }

    private fun stmt(s: Stmt) {
        when (s) {
            is Stmt.VarDecl -> name(s.name, LOCAL)

            is Stmt.For -> {
                name(s.variable, LOCAL)
                walk(s.body)
            }

            is Stmt.If -> {
                walk(s.thenBody)
                s.elseBody?.let(::walk)
            }

            is Stmt.While -> walk(s.body)

            is Stmt.When -> {
                for (arm in s.arms) walk(arm.body)
                s.elseBody?.let(::walk)
            }

            is Stmt.Assign, is Stmt.IncDec, is Stmt.Return, is Stmt.Break, is Stmt.Continue,
            is Stmt.Guard, is Stmt.ExprStmt, is Stmt.TargetGhost,
            -> Unit
        }
    }

    companion object {
        const val PARAM = 'p'
        const val LOCAL = 'v'
    }
}

/**
 * Prints a parsed [Program] back as Kite source: four-space indents, every body in braces, expressions through
 * [ExprPrinter] (fewest parentheses that keep the meaning). Comments are gone by construction (the lexer drops them) and
 * `//@target` statements are skipped. [rename] maps variable names, [renameFunction] user function names.
 */
private class KitePrinter(
    private val rename: (String) -> String,
    private val renameFunction: (String) -> String,
) {
    private val out = StringBuilder()
    private var line = 1

    /** Original line to printed line, for lines that start a function or a statement (first statement wins). */
    val lineMap = LinkedHashMap<Int, Int>()

    fun print(program: Program): String {
        program.functions.forEachIndexed { i, fn ->
            if (i > 0) newline()
            function(fn)
        }
        return out.toString()
    }

    private fun function(fn: FunDecl) {
        mark(fn.span)
        val params = fn.params.joinToString(", ") { "${rename(it.name)}: ${type(it.type)}" }
        val returns = if (fn.returnType == KiteType.Unit) "" else ": ${type(fn.returnType)}"
        emitLine(0, "fun ${renameFunction(fn.name)}($params)$returns {")
        block(fn.body, 1)
        emitLine(0, "}")
    }

    private fun block(body: List<Stmt>, depth: Int) {
        for (s in body) stmt(s, depth)
    }

    private fun stmt(s: Stmt, depth: Int) {
        if (s is Stmt.TargetGhost) return
        mark(s.span)
        when (s) {
            is Stmt.VarDecl -> {
                val keyword = if (s.mutable) "var" else "val"
                val declared = s.declaredType?.let { ": ${type(it)}" }.orEmpty()
                emitLine(depth, "$keyword ${rename(s.name)}$declared = ${expr(s.init)}")
            }

            is Stmt.Assign -> emitLine(depth, "${expr(s.target)} ${s.op.symbol} ${expr(s.value)}")

            is Stmt.IncDec -> emitLine(depth, expr(s.target) + if (s.increment) "++" else "--")

            is Stmt.If -> ifChain(s, depth, prefix = "")

            is Stmt.While -> {
                emitLine(depth, "while (${expr(s.condition)}) {")
                block(s.body, depth + 1)
                emitLine(depth, "}")
            }

            is Stmt.For -> {
                emitLine(depth, "for (${rename(s.variable)} in ${iterable(s.iterable)}) {")
                block(s.body, depth + 1)
                emitLine(depth, "}")
            }

            is Stmt.When -> {
                emitLine(depth, "when (${expr(s.subject)}) {")
                for (arm in s.arms) whenArm(arm, depth + 1)
                s.elseBody?.let { body ->
                    emitLine(depth + 1, "else -> {")
                    block(body, depth + 2)
                    emitLine(depth + 1, "}")
                }
                emitLine(depth, "}")
            }

            is Stmt.Return -> emitLine(depth, s.value?.let { "return ${expr(it)}" } ?: "return")

            is Stmt.Break -> emitLine(depth, "break")

            is Stmt.Continue -> emitLine(depth, "continue")

            is Stmt.Guard -> {
                val message = s.message?.let { " { ${ExprPrinter.print(Expr.StringLit(it, SYNTHETIC_ID, SYNTHETIC_SPAN))} }" }.orEmpty()
                emitLine(depth, "${s.kind.keyword}(${expr(s.condition)})$message")
            }

            is Stmt.ExprStmt -> emitLine(depth, expr(s.expr))

            is Stmt.TargetGhost -> Unit
        }
    }

    /** `if (...) { } else if (...) { } else { }`: an else body that is a single `if` prints as `else if`. */
    private fun ifChain(s: Stmt.If, depth: Int, prefix: String) {
        emitLine(depth, "${prefix}if (${expr(s.condition)}) {")
        block(s.thenBody, depth + 1)
        val elseBody = s.elseBody
        val nested = elseBody?.singleOrNull() as? Stmt.If
        when {
            elseBody == null -> emitLine(depth, "}")

            nested != null -> {
                mark(nested.span)
                ifChain(nested, depth, prefix = "} else ")
            }

            else -> {
                emitLine(depth, "} else {")
                block(elseBody, depth + 1)
                emitLine(depth, "}")
            }
        }
    }

    private fun whenArm(arm: WhenArm, depth: Int) {
        mark(arm.span)
        emitLine(depth, arm.constants.joinToString(", ") { expr(it) } + " -> {")
        block(arm.body, depth + 1)
        emitLine(depth, "}")
    }

    private fun iterable(it: ForIterable): String = when (it) {
        is ForIterable.Each -> expr(it.collection)

        is ForIterable.Range -> {
            val op = when (it.kind) {
                RangeKind.RANGE_TO -> BinaryOp.RANGE
                RangeKind.UNTIL -> BinaryOp.UNTIL
                RangeKind.DOWN_TO -> BinaryOp.DOWN_TO
            }
            val range = Expr.Binary(op, renamed(it.start), renamed(it.end), SYNTHETIC_ID, SYNTHETIC_SPAN)
            val full = it.step?.let { step -> Expr.Binary(BinaryOp.STEP, range, renamed(step), SYNTHETIC_ID, SYNTHETIC_SPAN) } ?: range
            ExprPrinter.print(full)
        }
    }

    private fun expr(e: Expr): String = ExprPrinter.print(renamed(e))

    /** [e] with variable and user-function names replaced. */
    private fun renamed(e: Expr): Expr = when (e) {
        is Expr.IntLit, is Expr.LongLit, is Expr.BoolLit, is Expr.CharLit, is Expr.StringLit -> e

        is Expr.Name -> e.copy(name = rename(e.name))

        is Expr.Unary -> e.copy(operand = renamed(e.operand))

        is Expr.Binary -> e.copy(left = renamed(e.left), right = renamed(e.right))

        is Expr.Call -> e.copy(
            callee = if (e.receiver == null) renameFunction(e.callee) else e.callee,
            receiver = e.receiver?.let(::renamed),
            args = e.args.map(::renamed),
        )

        is Expr.Index -> e.copy(target = renamed(e.target), index = renamed(e.index))

        is Expr.Member -> e.copy(target = renamed(e.target))

        is Expr.IfExpr -> e.copy(condition = renamed(e.condition), thenExpr = renamed(e.thenExpr), elseExpr = renamed(e.elseExpr))

        is Expr.InRange -> e.copy(value = renamed(e.value), low = renamed(e.low), high = renamed(e.high))
    }

    private fun type(t: KiteType): String = t.toString()

    private fun mark(span: SourceSpan) {
        if (span.line > 0 && span.line !in lineMap) lineMap[span.line] = line
    }

    private fun emitLine(depth: Int, text: String) {
        repeat(depth) { out.append(INDENT) }
        out.append(text).append('\n')
        line++
    }

    private fun newline() {
        out.append('\n')
        line++
    }

    companion object {
        const val INDENT = "    "
        const val SYNTHETIC_ID = -1
        val SYNTHETIC_SPAN = SourceSpan(0, 0, 0)
    }
}

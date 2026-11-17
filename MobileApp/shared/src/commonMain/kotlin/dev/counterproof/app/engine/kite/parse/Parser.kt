package dev.counterproof.app.engine.kite.parse

import dev.counterproof.app.engine.kite.ast.AssignOp
import dev.counterproof.app.engine.kite.ast.BinaryOp
import dev.counterproof.app.engine.kite.ast.Expr
import dev.counterproof.app.engine.kite.ast.ForIterable
import dev.counterproof.app.engine.kite.ast.FunDecl
import dev.counterproof.app.engine.kite.ast.GuardKind
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.ast.Param
import dev.counterproof.app.engine.kite.ast.Program
import dev.counterproof.app.engine.kite.ast.RangeKind
import dev.counterproof.app.engine.kite.ast.SourceSpan
import dev.counterproof.app.engine.kite.ast.Stmt
import dev.counterproof.app.engine.kite.ast.UnaryOp
import dev.counterproof.app.engine.kite.ast.WhenArm
import dev.counterproof.app.engine.kite.ast.isListElement
import dev.counterproof.app.engine.kite.lex.Lexer
import dev.counterproof.app.engine.kite.lex.Token
import dev.counterproof.app.engine.kite.lex.TokenKind
import dev.counterproof.app.engine.kite.lex.TokenKind.*
import dev.counterproof.app.engine.kite.sema.Diagnostic

/** The parsed [program], or the first syntax error in [diagnostics] (lexical errors are all reported). */
data class ParseResult(val program: Program?, val diagnostics: List<Diagnostic>)

/**
 * Recursive-descent parser for Kite statements and declarations, with a Pratt parser for expressions
 * (precedence in [Precedence]).
 *
 * Like Kotlin, a line break ends an expression inside a block unless the next line starts with `.`, `&&` or `||`;
 * inside `( )` and `[ ]` line breaks are insignificant. The first error stops parsing. Node ids are assigned in
 * pre-order by [PreorderNumbering] once the tree is built.
 */
class Parser private constructor(private val tokens: List<Token>) {
    private var pos = 0
    private var newlinesSignificant = true

    companion object {
        fun parse(source: String): ParseResult {
            val lexed = Lexer(source).tokenize()
            if (lexed.diagnostics.isNotEmpty()) return ParseResult(null, lexed.diagnostics)
            return parseTokens(lexed.tokens)
        }

        fun parseTokens(tokens: List<Token>): ParseResult {
            require(tokens.isNotEmpty() && tokens.last().kind == EOF) { "Token stream must end with EOF" }
            return try {
                val raw = Parser(tokens).parseProgram()
                ParseResult(PreorderNumbering().number(raw), emptyList())
            } catch (e: ParseError) {
                ParseResult(null, listOf(e.diagnostic))
            }
        }

        private const val UNASSIGNED = -1
        private const val INT_MIN_MAGNITUDE = 2_147_483_648uL
        private const val LONG_MIN_MAGNITUDE = 9_223_372_036_854_775_808uL
        private const val LAMBDA_MESSAGE =
            "Lambdas are not supported in Kite (only require(c) { \"message\" } and check(c) { \"message\" } take a block)"
    }

    // ---------------------------------------------------------------- declarations

    private fun parseProgram(): Program {
        val functions = mutableListOf<FunDecl>()
        while (!at(EOF)) {
            val t = peek()
            when (t.kind) {
                FUN -> functions += parseFunction()
                SEMICOLON -> advance()
                VAL, VAR -> throw error(t, "Top-level properties are not supported; declare '${t.text}' inside a function")
                RESERVED -> throw error(t, reservedMessage(t.text))
                TARGET -> throw error(t, "'//@target' must be inside a function body")
                else -> throw error(t, "Expected a function declaration ('fun') but found ${describe(t)}")
            }
        }
        return Program(functions)
    }

    private fun parseFunction(): FunDecl {
        val start = expect(FUN, "'fun'")
        if (at(LT)) throw error(peek(), "Generic functions are not supported in Kite")
        val name = expect(IDENT, "a function name")
        if (at(DOT)) throw error(peek(), "Extension functions are not supported in Kite")
        expect(LPAREN, "'('")
        val saved = newlines(false)
        val params = mutableListOf<Param>()
        while (!at(RPAREN)) {
            params += parseParam()
            if (!match(COMMA)) break
        }
        expect(RPAREN, "')' or ','")
        newlinesSignificant = saved
        var returnType: KiteType = KiteType.Unit
        if (match(COLON)) returnType = parseType(allowUnit = true)
        if (at(ASSIGN)) throw error(peek(), "Expression-bodied functions are not supported; use a block body { ... }")
        if (!at(LBRACE)) throw error(peek(), "Expected '{' to start the body of '${name.text}' but found ${describe(peek())}")
        val body = parseBlock()
        return FunDecl(name.text, params, returnType, body, UNASSIGNED, spanFrom(start))
    }

    private fun parseParam(): Param {
        val t = peek()
        if (t.kind == IDENT && t.text == "vararg") throw error(t, "vararg parameters are not supported in Kite")
        val name = expect(IDENT, "a parameter name")
        expect(COLON, "':' and the parameter type")
        val type = parseType(allowUnit = false)
        if (at(ASSIGN)) throw error(peek(), "Default parameter values are not supported in Kite")
        return Param(name.text, type, UNASSIGNED, spanFrom(name))
    }

    private fun parseType(allowUnit: Boolean): KiteType {
        val t = peek()
        if (t.kind == LPAREN) throw error(t, "Function types are not supported (Kite has no lambdas or higher-order functions)")
        if (t.kind != IDENT) throw error(t, "Expected a type but found ${describe(t)}")
        advance()
        val type: KiteType = when (t.text) {
            "List", "MutableList" -> {
                if (!at(LT)) throw error(peek(), "'${t.text}' needs an element type, for example ${t.text}<Int>")
                advance()
                val elementToken = peek()
                val element = parseType(allowUnit = false)
                if (!element.isListElement) {
                    throw error(elementToken, "List element type must be one of Int, Long, Boolean, String, Interval, Edge (found $element)")
                }
                if (at(COMMA)) throw error(peek(), "'${t.text}' takes exactly one type argument")
                expect(GT, "'>'")
                KiteType.ListOf(element, mutable = t.text == "MutableList")
            }

            "Float", "Double" -> throw error(t, "Floating-point types are not supported in Kite; use Int or Long")

            "Unit" -> if (allowUnit) KiteType.Unit else throw error(t, "'Unit' is only allowed as a return type")

            else -> KiteType.named(t.text) ?: throw error(
                t,
                if (at(LT)) "Generic type '${t.text}<...>' is not supported in Kite" else "Unknown type '${t.text}'",
            )
        }
        if (at(QUESTION)) throw error(peek(), "Nullable types are not supported (Kite has no null)")
        return type
    }

    // ---------------------------------------------------------------- statements

    private fun parseBlock(): List<Stmt> {
        expect(LBRACE, "'{'")
        val saved = newlines(true)
        val statements = mutableListOf<Stmt>()
        while (true) {
            skipSemicolons()
            if (at(RBRACE)) break
            if (at(EOF)) throw error(peek(), "Expected '}' but reached the end of the file")
            statements += parseStatement()
            val next = peek()
            val separated = next.newlineBefore || next.kind == RBRACE || next.kind == SEMICOLON || next.kind == EOF || next.kind == TARGET
            if (!separated) throw error(next, "Expected a new line or ';' before ${describe(next)}")
        }
        advance()
        newlinesSignificant = saved
        return statements
    }

    private fun parseBody(): List<Stmt> = if (at(LBRACE)) parseBlock() else listOf(parseStatement())

    private fun parseStatement(): Stmt {
        val t = peek()
        return when (t.kind) {
            VAL, VAR -> parseVarDecl()

            IF -> parseIf()

            WHILE -> parseWhile()

            FOR -> parseFor()

            WHEN -> parseWhen()

            RETURN -> parseReturn()

            BREAK -> {
                advance()
                rejectLabel(t)
                Stmt.Break(UNASSIGNED, t.span)
            }

            CONTINUE -> {
                advance()
                rejectLabel(t)
                Stmt.Continue(UNASSIGNED, t.span)
            }

            REQUIRE, CHECK -> parseGuard()

            TARGET -> parseTarget()

            FUN -> throw error(t, "Local functions are not supported; declare helper functions at the top level")

            RESERVED -> throw error(t, reservedMessage(t.text))

            LBRACE -> throw error(t, "Lambdas and bare blocks are not supported in Kite")

            ELSE -> throw error(t, "'else' without a matching 'if'")

            else -> parseSimpleStatement()
        }
    }

    private fun parseVarDecl(): Stmt {
        val start = advance()
        if (at(LPAREN)) throw error(peek(), "Destructuring declarations are not supported in Kite")
        val name = expect(IDENT, "a variable name")
        var declared: KiteType? = null
        if (match(COLON)) declared = parseType(allowUnit = false)
        if (!at(ASSIGN)) throw error(peek(), "Variable '${name.text}' must be initialized with '='")
        advance()
        val init = parseExpression()
        return Stmt.VarDecl(name.text, start.kind == VAR, declared, init, UNASSIGNED, spanFrom(start))
    }

    private fun parseIf(): Stmt {
        val start = advance()
        val condition = parseParenthesized("'if'")
        val thenBody = parseBody()
        var elseBody: List<Stmt>? = null
        if (at(ELSE)) {
            advance()
            elseBody = parseBody()
        }
        return Stmt.If(condition, thenBody, elseBody, UNASSIGNED, spanFrom(start))
    }

    private fun parseWhile(): Stmt {
        val start = advance()
        val condition = parseParenthesized("'while'")
        val body = parseBody()
        return Stmt.While(condition, body, UNASSIGNED, spanFrom(start))
    }

    private fun parseFor(): Stmt {
        val start = advance()
        expect(LPAREN, "'(' after 'for'")
        val saved = newlines(false)
        if (at(LPAREN)) throw error(peek(), "Destructuring in for loops is not supported in Kite")
        val variable = expect(IDENT, "a loop variable")
        if (at(COLON)) throw error(peek(), "Loop variable types are inferred; remove ': Type'")
        expect(IN, "'in'")
        val iterated = parseExpression()
        expect(RPAREN, "')'")
        newlinesSignificant = saved
        val iterable = toIterable(iterated)
        val body = parseBody()
        return Stmt.For(variable.text, iterable, body, UNASSIGNED, spanFrom(start))
    }

    private fun toIterable(expr: Expr): ForIterable {
        var range = expr
        var step: Expr? = null
        if (range is Expr.Binary && range.op == BinaryOp.STEP) {
            step = range.right
            range = range.left
            val isRange = range is Expr.Binary && (range.op == BinaryOp.RANGE || range.op == BinaryOp.UNTIL || range.op == BinaryOp.DOWN_TO)
            if (!isRange) throw ParseError(Diagnostic(range.span, "'step' must follow a range such as 0..n, 0 until n or n downTo 0"))
        }
        if (range is Expr.Binary) {
            val kind = when (range.op) {
                BinaryOp.RANGE -> RangeKind.RANGE_TO
                BinaryOp.UNTIL -> RangeKind.UNTIL
                BinaryOp.DOWN_TO -> RangeKind.DOWN_TO
                else -> null
            }
            if (kind != null) return ForIterable.Range(range.left, range.right, kind, step)
        }
        return ForIterable.Each(range)
    }

    private fun parseWhen(): Stmt {
        val start = advance()
        if (!at(LPAREN)) throw error(peek(), "'when' without a subject is not supported; write when (x) { ... }")
        val subject = parseParenthesized("'when'")
        expect(LBRACE, "'{' after the 'when' subject")
        val saved = newlines(true)
        val arms = mutableListOf<WhenArm>()
        var elseBody: List<Stmt>? = null
        while (true) {
            skipSemicolons()
            if (at(RBRACE)) break
            if (at(EOF)) throw error(peek(), "Expected '}' to close 'when' but reached the end of the file")
            val armStart = peek()
            if (elseBody != null) throw error(armStart, "'else' must be the last branch of 'when'")
            if (armStart.kind == ELSE) {
                advance()
                expect(ARROW, "'->'")
                elseBody = parseBody()
            } else {
                if (armStart.kind == IN || armStart.kind == NOT_IN) {
                    throw error(armStart, "'in' conditions in 'when' are not supported; use constants or an if/else chain")
                }
                val constants = mutableListOf(parseExpression())
                while (match(COMMA)) constants += parseExpression()
                expect(ARROW, "'->' or ','")
                val body = parseBody()
                arms += WhenArm(constants, body, UNASSIGNED, spanFrom(armStart))
            }
            val next = peek()
            if (!next.newlineBefore && next.kind != RBRACE && next.kind != SEMICOLON) {
                throw error(next, "Expected a new line before ${describe(next)}")
            }
        }
        advance()
        newlinesSignificant = saved
        return Stmt.When(subject, arms, elseBody, UNASSIGNED, spanFrom(start))
    }

    private fun parseReturn(): Stmt {
        val start = advance()
        rejectLabel(start)
        val next = peek()
        val ends = next.newlineBefore || next.kind == RBRACE || next.kind == SEMICOLON || next.kind == EOF ||
            next.kind == ELSE || next.kind == TARGET
        val value = if (ends) null else parseExpression()
        return Stmt.Return(value, UNASSIGNED, spanFrom(start))
    }

    private fun parseGuard(): Stmt {
        val start = advance()
        val kind = if (start.kind == REQUIRE) GuardKind.REQUIRE else GuardKind.CHECK
        expect(LPAREN, "'(' after '${start.text}'")
        val saved = newlines(false)
        val condition = parseExpression()
        if (at(COMMA)) throw error(peek(), "'${start.text}' takes one condition; put the message in a block: ${start.text}(c) { \"message\" }")
        expect(RPAREN, "')'")
        newlinesSignificant = saved
        var message: String? = null
        if (at(LBRACE) && !peek().newlineBefore) {
            advance()
            val text = peek()
            if (text.kind != STRING) {
                throw error(text, "The '${start.text}' message must be a single string literal: ${start.text}(c) { \"message\" }")
            }
            advance()
            message = text.literal
            if (!at(RBRACE)) throw error(peek(), "Expected '}' after the '${start.text}' message")
            advance()
        }
        return Stmt.Guard(kind, condition, message, UNASSIGNED, spanFrom(start))
    }

    private fun parseTarget(): Stmt {
        val start = advance()
        if (at(TARGET_END)) throw error(start, "'//@target' needs a Boolean condition")
        val condition = parseExpression()
        if (!at(TARGET_END)) throw error(peek(), "Unexpected ${describe(peek())} in the //@target condition")
        advance()
        return Stmt.TargetGhost(condition, UNASSIGNED, spanFrom(start))
    }

    private fun parseSimpleStatement(): Stmt {
        val start = peek()
        if (start.kind == IDENT && peek(1).kind == AT) throw error(peek(1), "Labels are not supported in Kite")
        val expr = parseExpression(Precedence.LOWEST, statementLevel = true)
        val t = peek()
        val assignOp = assignOpFor(t.kind)
        if (assignOp != null) {
            checkAssignable(expr, t)
            advance()
            val value = parseExpression()
            return Stmt.Assign(expr, assignOp, value, UNASSIGNED, spanFrom(start))
        }
        if ((t.kind == INC || t.kind == DEC) && !t.newlineBefore) {
            checkAssignable(expr, t)
            advance()
            return Stmt.IncDec(expr, t.kind == INC, UNASSIGNED, spanFrom(start))
        }
        return Stmt.ExprStmt(expr, UNASSIGNED, spanFrom(start))
    }

    private fun checkAssignable(target: Expr, operator: Token) {
        if (target !is Expr.Name && target !is Expr.Index) {
            throw error(operator, "Only a variable or an indexed element (a[i]) can be the target of '${operator.text}'")
        }
    }

    // ---------------------------------------------------------------- expressions

    private fun parseExpression(minPrecedence: Int = Precedence.LOWEST, statementLevel: Boolean = false): Expr {
        val start = peek()
        var left = parsePrefix()
        while (true) {
            val t = peek()
            if (t.newlineBefore && newlinesSignificant && t.kind != AND_AND && t.kind != OR_OR && t.kind != DOT) break
            when (t.kind) {
                DOT -> {
                    left = parseMember(left, start)
                    continue
                }

                LBRACKET -> {
                    left = parseIndex(left, start)
                    continue
                }

                LPAREN -> throw error(t, "Only named functions can be called (Kite has no function values)")

                // An expression directly followed by '{' on the same line is a trailing lambda in Kotlin.
                LBRACE -> throw error(t, LAMBDA_MESSAGE)

                INC, DEC -> if (statementLevel) {
                    break
                } else {
                    throw error(t, "'${t.text}' is only allowed as a statement on its own line (for example i++), not inside an expression")
                }

                ASSIGN, PLUS_ASSIGN, MINUS_ASSIGN, STAR_ASSIGN, SLASH_ASSIGN, PERCENT_ASSIGN -> if (statementLevel) {
                    break
                } else {
                    throw error(t, "Assignments are statements in Kite, not expressions")
                }

                QUESTION -> throw error(t, "Null-safety operators (?. ?: !!) are not supported (Kite has no null)")

                COLON_COLON -> throw error(t, "Function references (::) are not supported in Kite")

                IN, NOT_IN -> {
                    if (Precedence.CONTAINMENT < minPrecedence) break
                    advance()
                    val range = parseExpression(Precedence.CONTAINMENT + 1)
                    if (range !is Expr.Binary || range.op != BinaryOp.RANGE) {
                        throw ParseError(Diagnostic(range.span, "'${t.text}' needs a closed range such as 'x ${t.text} 0..n'"))
                    }
                    left = Expr.InRange(left, range.left, range.right, t.kind == NOT_IN, UNASSIGNED, spanFrom(start))
                    continue
                }

                else -> Unit
            }
            val op = binaryOpFor(t.kind) ?: break
            val precedence = Precedence.of(op)
            if (precedence < minPrecedence) break
            advance()
            val right = parseExpression(precedence + 1)
            left = Expr.Binary(op, left, right, UNASSIGNED, spanFrom(start))
        }
        return left
    }

    private fun parsePrefix(): Expr {
        val t = peek()
        return when (t.kind) {
            INT -> {
                advance()
                if (t.value > Int.MAX_VALUE.toULong()) {
                    throw error(t, "Integer literal ${t.text} is out of Int range; add 'L' for a Long")
                }
                Expr.IntLit(t.value.toInt(), UNASSIGNED, t.span)
            }

            LONG -> {
                advance()
                if (t.value > Long.MAX_VALUE.toULong()) throw error(t, "Long literal ${t.text} is out of Long range")
                Expr.LongLit(t.value.toLong(), UNASSIGNED, t.span)
            }

            CHAR -> {
                advance()
                Expr.CharLit(t.literal.single(), UNASSIGNED, t.span)
            }

            STRING -> {
                advance()
                Expr.StringLit(t.literal, UNASSIGNED, t.span)
            }

            TRUE, FALSE -> {
                advance()
                Expr.BoolLit(t.kind == TRUE, UNASSIGNED, t.span)
            }

            IDENT -> parseNameOrCall()

            LPAREN -> {
                advance()
                val saved = newlines(false)
                val inner = parseExpression()
                expect(RPAREN, "')'")
                newlinesSignificant = saved
                inner
            }

            MINUS -> parseNegation()

            BANG -> {
                advance()
                val operand = parseExpression(Precedence.PREFIX)
                Expr.Unary(UnaryOp.NOT, operand, UNASSIGNED, spanFrom(t))
            }

            PLUS -> throw error(t, "Unary '+' is not supported in Kite")

            IF -> parseIfExpression()

            WHEN -> throw error(t, "'when' is only supported as a statement, not as an expression")

            REQUIRE, CHECK -> throw error(t, "'${t.text}' is a statement, not an expression")

            LBRACE -> throw error(t, LAMBDA_MESSAGE)

            INC, DEC -> throw error(t, "'${t.text}' is only allowed after a variable as a statement (for example i++)")

            COLON_COLON -> throw error(t, "Function references (::) are not supported in Kite")

            RESERVED -> throw error(t, reservedMessage(t.text))

            else -> throw error(t, "Expected an expression but found ${describe(t)}")
        }
    }

    /**
     * Prefix minus. A minus applied directly to an integer literal is folded into a negative literal, which is how
     * `-2147483648` becomes `Int.MIN_VALUE` and `-9223372036854775808L` becomes `Long.MIN_VALUE` even though their
     * magnitudes do not fit. A literal followed by a postfix (`-1.toLong()`) is not folded: postfix binds tighter.
     */
    private fun parseNegation(): Expr {
        val minus = advance()
        val literal = peek()
        val postfixFollows = peek(1).kind == DOT || peek(1).kind == LBRACKET || peek(1).kind == LPAREN
        if ((literal.kind == INT || literal.kind == LONG) && !postfixFollows) {
            advance()
            if (literal.kind == INT) {
                if (literal.value > INT_MIN_MAGNITUDE) throw error(literal, "Integer literal -${literal.text} is out of Int range; add 'L' for a Long")
                return Expr.IntLit((0L - literal.value.toLong()).toInt(), UNASSIGNED, spanFrom(minus))
            }
            if (literal.value > LONG_MIN_MAGNITUDE) throw error(literal, "Long literal -${literal.text} is out of Long range")
            return Expr.LongLit(0L - literal.value.toLong(), UNASSIGNED, spanFrom(minus))
        }
        val operand = parseExpression(Precedence.PREFIX)
        return Expr.Unary(UnaryOp.NEG, operand, UNASSIGNED, spanFrom(minus))
    }

    private fun parseNameOrCall(): Expr {
        val name = advance()
        val typeArg = tryParseTypeArgument()
        if (at(LPAREN) && !(peek().newlineBefore && newlinesSignificant)) {
            val args = parseArguments()
            return Expr.Call(name.text, null, typeArg, args, UNASSIGNED, spanFrom(name))
        }
        return Expr.Name(name.text, UNASSIGNED, name.span)
    }

    private fun parseMember(target: Expr, start: Token): Expr {
        advance()
        val name = peek()
        if (name.kind != IDENT) throw error(name, "Expected a member name after '.' but found ${describe(name)}")
        advance()
        val typeArg = tryParseTypeArgument()
        if (at(LPAREN) && !(peek().newlineBefore && newlinesSignificant)) {
            val args = parseArguments()
            return Expr.Call(name.text, target, typeArg, args, UNASSIGNED, spanFrom(start))
        }
        return Expr.Member(target, name.text, UNASSIGNED, spanFrom(start))
    }

    private fun parseIndex(target: Expr, start: Token): Expr {
        advance()
        val saved = newlines(false)
        val index = parseExpression()
        if (at(COMMA)) throw error(peek(), "Multi-dimensional indexing is not supported in Kite")
        expect(RBRACKET, "']'")
        newlinesSignificant = saved
        return Expr.Index(target, index, UNASSIGNED, spanFrom(start))
    }

    private fun parseArguments(): List<Expr> {
        expect(LPAREN, "'('")
        val saved = newlines(false)
        val args = mutableListOf<Expr>()
        while (!at(RPAREN)) {
            if (at(IDENT) && peek(1).kind == ASSIGN) throw error(peek(), "Named arguments are not supported in Kite")
            args += parseExpression()
            if (!match(COMMA)) break
        }
        expect(RPAREN, "')' or ','")
        newlinesSignificant = saved
        return args
    }

    private fun parseIfExpression(): Expr {
        val start = advance()
        val condition = parseParenthesized("'if'")
        if (at(LBRACE)) throw error(peek(), "The branches of an if-expression must be single expressions, not blocks")
        val thenExpr = parseExpression()
        if (!at(ELSE)) throw error(peek(), "An 'if' used as an expression must have an 'else' branch")
        advance()
        if (at(LBRACE)) throw error(peek(), "The branches of an if-expression must be single expressions, not blocks")
        val elseExpr = parseExpression()
        return Expr.IfExpr(condition, thenExpr, elseExpr, UNASSIGNED, spanFrom(start))
    }

    /** Speculatively parses `<Type>` followed by `(`, as in `mutableListOf<Int>()`; restores the position otherwise. */
    private fun tryParseTypeArgument(): KiteType? {
        if (!at(LT)) return null
        val saved = pos
        return try {
            advance()
            val type = parseType(allowUnit = false)
            if (at(GT) && peek(1).kind == LPAREN) {
                advance()
                type
            } else {
                pos = saved
                null
            }
        } catch (e: ParseError) {
            pos = saved
            null
        }
    }

    private fun parseParenthesized(owner: String): Expr {
        expect(LPAREN, "'(' after $owner")
        val saved = newlines(false)
        val expr = parseExpression()
        expect(RPAREN, "')'")
        newlinesSignificant = saved
        return expr
    }

    // ---------------------------------------------------------------- token helpers

    private fun peek(ahead: Int = 0): Token = tokens[minOf(pos + ahead, tokens.lastIndex)]

    private fun advance(): Token {
        val t = tokens[pos]
        if (pos < tokens.lastIndex) pos++
        return t
    }

    private fun at(kind: TokenKind): Boolean = peek().kind == kind

    private fun match(kind: TokenKind): Boolean {
        if (!at(kind)) return false
        advance()
        return true
    }

    private fun expect(kind: TokenKind, what: String): Token {
        if (at(kind)) return advance()
        throw error(peek(), "Expected $what but found ${describe(peek())}")
    }

    private fun skipSemicolons() {
        while (at(SEMICOLON)) advance()
    }

    private fun rejectLabel(keyword: Token) {
        if (at(AT) && peek().offset == keyword.end) throw error(peek(), "Labels are not supported in Kite (${keyword.text}@label)")
    }

    /** Sets whether line breaks end expressions and returns the previous setting for the caller to restore. */
    private fun newlines(significant: Boolean): Boolean {
        val saved = newlinesSignificant
        newlinesSignificant = significant
        return saved
    }

    /** The span from [start] to the end of the last consumed token. */
    private fun spanFrom(start: Token): SourceSpan {
        val lastEnd = if (pos > 0) tokens[pos - 1].end else start.end
        val end = maxOf(lastEnd, start.end)
        return SourceSpan(start.span.line, start.span.column, end - start.offset)
    }

    private fun error(token: Token, message: String): ParseError = ParseError(Diagnostic(token.span, message))

    private fun describe(t: Token): String = when (t.kind) {
        EOF -> "the end of the file"
        TARGET_END -> "the end of the line"
        else -> "'${t.text}'"
    }

    private fun assignOpFor(kind: TokenKind): AssignOp? = when (kind) {
        ASSIGN -> AssignOp.SET
        PLUS_ASSIGN -> AssignOp.ADD
        MINUS_ASSIGN -> AssignOp.SUB
        STAR_ASSIGN -> AssignOp.MUL
        SLASH_ASSIGN -> AssignOp.DIV
        PERCENT_ASSIGN -> AssignOp.REM
        else -> null
    }

    private fun binaryOpFor(kind: TokenKind): BinaryOp? = when (kind) {
        OR_OR -> BinaryOp.OR
        AND_AND -> BinaryOp.AND
        EQ_EQ -> BinaryOp.EQ
        NOT_EQ -> BinaryOp.NE
        LT -> BinaryOp.LT
        LE -> BinaryOp.LE
        GT -> BinaryOp.GT
        GE -> BinaryOp.GE
        SHL -> BinaryOp.SHL
        SHR -> BinaryOp.SHR
        USHR -> BinaryOp.USHR
        AND -> BinaryOp.BIT_AND
        OR -> BinaryOp.BIT_OR
        XOR -> BinaryOp.BIT_XOR
        UNTIL -> BinaryOp.UNTIL
        DOWN_TO -> BinaryOp.DOWN_TO
        STEP -> BinaryOp.STEP
        DOT_DOT -> BinaryOp.RANGE
        PLUS -> BinaryOp.ADD
        MINUS -> BinaryOp.SUB
        STAR -> BinaryOp.MUL
        SLASH -> BinaryOp.DIV
        PERCENT -> BinaryOp.REM
        else -> null
    }

    private fun reservedMessage(word: String): String = when (word) {
        "class", "interface", "object" -> "Classes, interfaces and objects are not supported in Kite ('$word')"
        "null" -> "'null' is not supported (Kite has no nullable values)"
        "try", "catch", "finally", "throw" -> "Exceptions are not supported in Kite (no try/catch/throw); use error(\"message\") to fail"
        "do" -> "'do'-'while' loops are not supported; use while"
        "is", "as" -> "Type checks and casts ('is'/'as') are not supported in Kite"
        "this", "super" -> "'$word' is not supported (Kite has no classes)"
        "import", "package" -> "'$word' is not supported; a Kite file is self-contained"
        "typealias" -> "Type aliases are not supported in Kite"
        else -> "'$word' is not supported in Kite"
    }
}

/** Rebuilds a freshly parsed tree, numbering every node in pre-order (parent before children, children in source order). */
private class PreorderNumbering {
    private var next = 0

    private fun nextId(): Int = next++

    fun number(program: Program): Program = Program(program.functions.map { function(it) })

    private fun function(f: FunDecl): FunDecl {
        val id = nextId()
        val params = f.params.map { it.copy(id = nextId()) }
        val body = block(f.body)
        return f.copy(params = params, body = body, id = id)
    }

    private fun block(body: List<Stmt>): List<Stmt> = body.map { stmt(it) }

    private fun stmt(s: Stmt): Stmt {
        val id = nextId()
        return when (s) {
            is Stmt.VarDecl -> s.copy(init = expr(s.init), id = id)

            is Stmt.Assign -> {
                val target = expr(s.target)
                s.copy(target = target, value = expr(s.value), id = id)
            }

            is Stmt.IncDec -> s.copy(target = expr(s.target), id = id)

            is Stmt.If -> {
                val condition = expr(s.condition)
                val thenBody = block(s.thenBody)
                val elseBody = s.elseBody?.let { block(it) }
                s.copy(condition = condition, thenBody = thenBody, elseBody = elseBody, id = id)
            }

            is Stmt.While -> {
                val condition = expr(s.condition)
                s.copy(condition = condition, body = block(s.body), id = id)
            }

            is Stmt.For -> {
                val iterable = iterable(s.iterable)
                s.copy(iterable = iterable, body = block(s.body), id = id)
            }

            is Stmt.When -> {
                val subject = expr(s.subject)
                val arms = s.arms.map { arm ->
                    val armId = nextId()
                    val constants = arm.constants.map { expr(it) }
                    arm.copy(constants = constants, body = block(arm.body), id = armId)
                }
                val elseBody = s.elseBody?.let { block(it) }
                s.copy(subject = subject, arms = arms, elseBody = elseBody, id = id)
            }

            is Stmt.Return -> s.copy(value = s.value?.let { expr(it) }, id = id)

            is Stmt.Break -> s.copy(id = id)

            is Stmt.Continue -> s.copy(id = id)

            is Stmt.Guard -> s.copy(condition = expr(s.condition), id = id)

            is Stmt.ExprStmt -> s.copy(expr = expr(s.expr), id = id)

            is Stmt.TargetGhost -> s.copy(condition = expr(s.condition), id = id)
        }
    }

    private fun iterable(it: ForIterable): ForIterable = when (it) {
        is ForIterable.Range -> {
            val start = expr(it.start)
            val end = expr(it.end)
            ForIterable.Range(start, end, it.kind, it.step?.let { step -> expr(step) })
        }

        is ForIterable.Each -> ForIterable.Each(expr(it.collection))
    }

    private fun expr(e: Expr): Expr {
        val id = nextId()
        return when (e) {
            is Expr.IntLit -> e.copy(id = id)

            is Expr.LongLit -> e.copy(id = id)

            is Expr.BoolLit -> e.copy(id = id)

            is Expr.CharLit -> e.copy(id = id)

            is Expr.StringLit -> e.copy(id = id)

            is Expr.Name -> e.copy(id = id)

            is Expr.Unary -> e.copy(operand = expr(e.operand), id = id)

            is Expr.Binary -> {
                val left = expr(e.left)
                e.copy(left = left, right = expr(e.right), id = id)
            }

            is Expr.Call -> {
                val receiver = e.receiver?.let { expr(it) }
                e.copy(receiver = receiver, args = e.args.map { expr(it) }, id = id)
            }

            is Expr.Index -> {
                val target = expr(e.target)
                e.copy(target = target, index = expr(e.index), id = id)
            }

            is Expr.Member -> e.copy(target = expr(e.target), id = id)

            is Expr.IfExpr -> {
                val condition = expr(e.condition)
                val thenExpr = expr(e.thenExpr)
                e.copy(condition = condition, thenExpr = thenExpr, elseExpr = expr(e.elseExpr), id = id)
            }

            is Expr.InRange -> {
                val value = expr(e.value)
                val low = expr(e.low)
                e.copy(value = value, low = low, high = expr(e.high), id = id)
            }
        }
    }
}

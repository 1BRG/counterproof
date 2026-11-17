package dev.counterproof.app.engine.kite

import dev.counterproof.app.engine.kite.ast.SourceSpan
import dev.counterproof.app.engine.kite.lex.LexResult
import dev.counterproof.app.engine.kite.lex.Lexer
import dev.counterproof.app.engine.kite.lex.Token
import dev.counterproof.app.engine.kite.lex.TokenKind
import dev.counterproof.app.engine.kite.lex.TokenKind.AND
import dev.counterproof.app.engine.kite.lex.TokenKind.AND_AND
import dev.counterproof.app.engine.kite.lex.TokenKind.ARROW
import dev.counterproof.app.engine.kite.lex.TokenKind.ASSIGN
import dev.counterproof.app.engine.kite.lex.TokenKind.AT
import dev.counterproof.app.engine.kite.lex.TokenKind.BANG
import dev.counterproof.app.engine.kite.lex.TokenKind.BREAK
import dev.counterproof.app.engine.kite.lex.TokenKind.CHAR
import dev.counterproof.app.engine.kite.lex.TokenKind.CHECK
import dev.counterproof.app.engine.kite.lex.TokenKind.COLON
import dev.counterproof.app.engine.kite.lex.TokenKind.COLON_COLON
import dev.counterproof.app.engine.kite.lex.TokenKind.COMMA
import dev.counterproof.app.engine.kite.lex.TokenKind.CONTINUE
import dev.counterproof.app.engine.kite.lex.TokenKind.DEC
import dev.counterproof.app.engine.kite.lex.TokenKind.DOT
import dev.counterproof.app.engine.kite.lex.TokenKind.DOT_DOT
import dev.counterproof.app.engine.kite.lex.TokenKind.DOWN_TO
import dev.counterproof.app.engine.kite.lex.TokenKind.ELSE
import dev.counterproof.app.engine.kite.lex.TokenKind.EOF
import dev.counterproof.app.engine.kite.lex.TokenKind.EQ_EQ
import dev.counterproof.app.engine.kite.lex.TokenKind.FALSE
import dev.counterproof.app.engine.kite.lex.TokenKind.FOR
import dev.counterproof.app.engine.kite.lex.TokenKind.FUN
import dev.counterproof.app.engine.kite.lex.TokenKind.GE
import dev.counterproof.app.engine.kite.lex.TokenKind.GT
import dev.counterproof.app.engine.kite.lex.TokenKind.IDENT
import dev.counterproof.app.engine.kite.lex.TokenKind.IF
import dev.counterproof.app.engine.kite.lex.TokenKind.IN
import dev.counterproof.app.engine.kite.lex.TokenKind.INC
import dev.counterproof.app.engine.kite.lex.TokenKind.INT
import dev.counterproof.app.engine.kite.lex.TokenKind.LBRACE
import dev.counterproof.app.engine.kite.lex.TokenKind.LBRACKET
import dev.counterproof.app.engine.kite.lex.TokenKind.LE
import dev.counterproof.app.engine.kite.lex.TokenKind.LONG
import dev.counterproof.app.engine.kite.lex.TokenKind.LPAREN
import dev.counterproof.app.engine.kite.lex.TokenKind.LT
import dev.counterproof.app.engine.kite.lex.TokenKind.MINUS
import dev.counterproof.app.engine.kite.lex.TokenKind.MINUS_ASSIGN
import dev.counterproof.app.engine.kite.lex.TokenKind.NOT_EQ
import dev.counterproof.app.engine.kite.lex.TokenKind.NOT_IN
import dev.counterproof.app.engine.kite.lex.TokenKind.OR
import dev.counterproof.app.engine.kite.lex.TokenKind.OR_OR
import dev.counterproof.app.engine.kite.lex.TokenKind.PERCENT
import dev.counterproof.app.engine.kite.lex.TokenKind.PERCENT_ASSIGN
import dev.counterproof.app.engine.kite.lex.TokenKind.PLUS
import dev.counterproof.app.engine.kite.lex.TokenKind.PLUS_ASSIGN
import dev.counterproof.app.engine.kite.lex.TokenKind.QUESTION
import dev.counterproof.app.engine.kite.lex.TokenKind.RBRACE
import dev.counterproof.app.engine.kite.lex.TokenKind.RBRACKET
import dev.counterproof.app.engine.kite.lex.TokenKind.REQUIRE
import dev.counterproof.app.engine.kite.lex.TokenKind.RESERVED
import dev.counterproof.app.engine.kite.lex.TokenKind.RETURN
import dev.counterproof.app.engine.kite.lex.TokenKind.RPAREN
import dev.counterproof.app.engine.kite.lex.TokenKind.SEMICOLON
import dev.counterproof.app.engine.kite.lex.TokenKind.SHL
import dev.counterproof.app.engine.kite.lex.TokenKind.SHR
import dev.counterproof.app.engine.kite.lex.TokenKind.SLASH
import dev.counterproof.app.engine.kite.lex.TokenKind.SLASH_ASSIGN
import dev.counterproof.app.engine.kite.lex.TokenKind.STAR
import dev.counterproof.app.engine.kite.lex.TokenKind.STAR_ASSIGN
import dev.counterproof.app.engine.kite.lex.TokenKind.STEP
import dev.counterproof.app.engine.kite.lex.TokenKind.STRING
import dev.counterproof.app.engine.kite.lex.TokenKind.TARGET
import dev.counterproof.app.engine.kite.lex.TokenKind.TARGET_END
import dev.counterproof.app.engine.kite.lex.TokenKind.TRUE
import dev.counterproof.app.engine.kite.lex.TokenKind.UNTIL
import dev.counterproof.app.engine.kite.lex.TokenKind.USHR
import dev.counterproof.app.engine.kite.lex.TokenKind.VAL
import dev.counterproof.app.engine.kite.lex.TokenKind.VAR
import dev.counterproof.app.engine.kite.lex.TokenKind.WHEN
import dev.counterproof.app.engine.kite.lex.TokenKind.WHILE
import dev.counterproof.app.engine.kite.lex.TokenKind.XOR
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LexerTest {
    private fun lex(source: String): LexResult = Lexer(source).tokenize()

    private fun tokens(source: String): List<Token> {
        val result = lex(source)
        assertTrue(result.diagnostics.isEmpty(), "Unexpected diagnostics: ${result.diagnostics}")
        return result.tokens
    }

    private fun kinds(source: String): List<TokenKind> = tokens(source).map { it.kind }

    private fun assertLexError(source: String, fragment: String) {
        val result = lex(source)
        assertTrue(
            result.diagnostics.any { it.message.contains(fragment, ignoreCase = true) },
            "Expected a diagnostic containing '$fragment' for <$source>, got ${result.diagnostics}",
        )
    }

    @Test
    fun keywordsAreRecognised() {
        val source = "fun val var if else while for when return break continue in !in until downTo step " +
            "shl shr ushr and or xor true false require check"
        assertEquals(
            listOf(
                FUN, VAL, VAR, IF, ELSE, WHILE, FOR, WHEN, RETURN, BREAK, CONTINUE, IN, NOT_IN, UNTIL, DOWN_TO, STEP,
                SHL, SHR, USHR, AND, OR, XOR, TRUE, FALSE, REQUIRE, CHECK, EOF,
            ),
            kinds(source),
        )
    }

    @Test
    fun identifiersAndReservedWords() {
        val toks = tokens("foo _bar x1 inside className class null try object")
        assertEquals(listOf(IDENT, IDENT, IDENT, IDENT, IDENT, RESERVED, RESERVED, RESERVED, RESERVED, EOF), toks.map { it.kind })
        assertEquals("inside", toks[3].text)
    }

    @Test
    fun notInNeedsAWordBoundary() {
        assertEquals(listOf(BANG, IDENT, EOF), kinds("!inside"))
        assertEquals(listOf(IDENT, NOT_IN, INT, DOT_DOT, INT, EOF), kinds("x !in 1..2"))
    }

    @Test
    fun operatorsAndPunctuation() {
        val source = "+ - * / % = += -= *= /= %= ++ -- == != < <= > >= && || ! .. . , : :: ; -> ? @ ( ) [ ] { }"
        assertEquals(
            listOf(
                PLUS, MINUS, STAR, SLASH, PERCENT, ASSIGN, PLUS_ASSIGN, MINUS_ASSIGN, STAR_ASSIGN, SLASH_ASSIGN, PERCENT_ASSIGN,
                INC, DEC, EQ_EQ, NOT_EQ, LT, LE, GT, GE, AND_AND, OR_OR, BANG, DOT_DOT, DOT, COMMA, COLON, COLON_COLON,
                SEMICOLON, ARROW, QUESTION, AT, LPAREN, RPAREN, LBRACKET, RBRACKET, LBRACE, RBRACE, EOF,
            ),
            kinds(source),
        )
    }

    @Test
    fun intAndLongLiterals() {
        val toks = tokens("0 42 1_000_000 2147483648 7L 9223372036854775807L 0xFF 0x7FFF_FFFF 0b1010 0XffL")
        assertEquals(listOf(INT, INT, INT, INT, LONG, LONG, INT, INT, INT, LONG, EOF), toks.map { it.kind })
        assertEquals(
            listOf(0uL, 42uL, 1_000_000uL, 2_147_483_648uL, 7uL, 9_223_372_036_854_775_807uL, 255uL, 0x7FFF_FFFFuL, 10uL, 255uL),
            toks.dropLast(1).map { it.value },
        )
    }

    @Test
    fun longMinMagnitudeIsLexedUnsigned() {
        val tok = tokens("9223372036854775808L").first()
        assertEquals(LONG, tok.kind)
        assertEquals(9_223_372_036_854_775_808uL, tok.value)
    }

    @Test
    fun rangeAfterIntIsNotAFloat() {
        assertEquals(listOf(INT, DOT_DOT, INT, EOF), kinds("0..5"))
        assertEquals(listOf(INT, DOT, IDENT, LPAREN, RPAREN, EOF), kinds("1.toLong()"))
    }

    @Test
    fun charLiteralsAndEscapes() {
        val toks = tokens("""'a' '\n' '\'' '\u0041' '\\' '"' '\$'""")
        assertTrue(toks.dropLast(1).all { it.kind == TokenKind.CHAR })
        assertEquals(listOf('a', '\n', '\'', 'A', '\\', '"', '$'), toks.dropLast(1).map { it.literal.single() })
        assertEquals('A'.code.toULong(), toks[3].value)
    }

    @Test
    fun stringLiteralsAndEscapes() {
        val toks = tokens("\"hi\\tthere\\n\" \"cost \\$5\" \"a\\\"b\" \"\\u0041x\" \"\" \"$ alone\"")
        assertEquals(listOf(STRING, STRING, STRING, STRING, STRING, STRING, EOF), toks.map { it.kind })
        assertEquals(listOf("hi\tthere\n", "cost \$5", "a\"b", "Ax", "", "\$ alone"), toks.dropLast(1).map { it.literal })
    }

    @Test
    fun spansAreOneBasedAndAccurate() {
        val toks = tokens("fun f() {\n    val total = 10\n}")
        val valTok = toks.first { it.kind == VAL }
        assertEquals(SourceSpan(2, 5, 3), valTok.span)
        val number = toks.first { it.kind == INT }
        assertEquals(SourceSpan(2, 17, 2), number.span)
        val close = toks.first { it.kind == RBRACE }
        assertEquals(SourceSpan(3, 1, 1), close.span)
        assertEquals(SourceSpan(1, 1, 3), toks.first().span)
    }

    @Test
    fun newlineFlagMarksStatementBoundaries() {
        val toks = tokens("a b\nc /* x\ny */ d")
        assertEquals(listOf(true, false, true, true, false), toks.map { it.newlineBefore })
        assertEquals(6, toks.first { it.text == "d" }.span.column)
        assertEquals(3, toks.first { it.text == "d" }.span.line)
    }

    @Test
    fun commentsAreSkipped() {
        assertEquals(listOf(IDENT, IDENT, EOF), kinds("a // line comment\n/* block /* nested */ still */ c"))
        assertEquals(listOf(EOF), kinds("//@todo not a target\n// plain"))
    }

    @Test
    fun targetDirectiveIsTokenized() {
        val toks = tokens("//@target a[i] == a[i - 1]\nx")
        assertEquals(
            listOf(TARGET, IDENT, LBRACKET, IDENT, RBRACKET, EQ_EQ, IDENT, LBRACKET, IDENT, MINUS, INT, RBRACKET, TARGET_END, IDENT, EOF),
            toks.map { it.kind },
        )
        assertEquals(SourceSpan(1, 1, 9), toks[0].span)
        assertEquals(SourceSpan(1, 27, 0), toks[12].span)
        assertTrue(toks[13].newlineBefore)
    }

    @Test
    fun targetDirectiveAtEndOfFileIsClosed() {
        assertEquals(listOf(IDENT, TARGET, IDENT, GT, INT, TARGET_END, EOF), kinds("x //@target y > 0"))
    }

    @Test
    fun floatingPointLiteralsAreRejected() {
        for (source in listOf("1.5", "1.0f", "2f", "1e10", "3E-2", ".5")) {
            assertLexError(source, "Floating-point")
        }
    }

    @Test
    fun stringTemplatesAreRejected() {
        assertLexError("\"\$x\"", "String templates")
        assertLexError("\"\${x + 1}\"", "String templates")
    }

    @Test
    fun unclosedLiteralsAndCommentsAreRejected() {
        assertLexError("\"abc", "Unclosed string")
        assertLexError("\"abc\nx\"", "Unclosed string")
        assertLexError("'a", "Unclosed character")
        assertLexError("''", "Empty character")
        assertLexError("'ab'", "Too many characters")
        assertLexError("/* never closed", "Unclosed comment")
    }

    @Test
    fun otherLexicalErrors() {
        assertLexError("a # b", "Unexpected character")
        assertLexError("99999999999999999999", "too large")
        assertLexError("1_", "Illegal underscore")
        assertLexError("5l", "uppercase 'L'")
        assertLexError("5u", "Unsigned")
        assertLexError("a & b", "'and'")
        assertLexError("\"\"\"raw\"\"\"", "Raw strings")
        assertLexError("'\\q'", "Unsupported escape")
    }

    @Test
    fun leadingZerosAreRejectedLikeKotlinc() {
        assertLexError("007", "Leading zeros")
        assertLexError("01L", "Leading zeros")
        assertLexError("0_1", "Leading zeros")
        // A lone zero, hex/binary literals with zero digits, and zeros after the first digit are fine.
        assertEquals(listOf(INT, LONG, INT, INT, INT, EOF), kinds("0 0L 0x0F 0b01 100"))
    }

    @Test
    fun identifiersAreAsciiOnEveryPlatform() {
        assertLexError("val café = 1", "Non-ASCII character 'é'")
        assertLexError("val x = π", "Non-ASCII character")
        assertLexError("val x١ = 1", "Non-ASCII character")
        // A '$' before a non-ASCII letter would start a Kotlin template: rejected, not taken literally.
        assertLexError("\"\$é\"", "String templates")
        // Non-ASCII text inside string and character literals is fine.
        assertEquals(listOf(STRING, CHAR, EOF), kinds("\"café π\" 'é'"))
    }

    @Test
    fun lexingContinuesAfterAnError() {
        val result = lex("val a = 1.5\nval b = \"\$x\"")
        assertEquals(2, result.diagnostics.size)
        assertEquals(1, result.diagnostics[0].span.line)
        assertEquals(2, result.diagnostics[1].span.line)
        assertFalse(result.tokens.isEmpty())
    }
}

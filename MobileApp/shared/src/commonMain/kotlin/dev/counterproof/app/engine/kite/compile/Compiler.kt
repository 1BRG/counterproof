package dev.counterproof.app.engine.kite.compile

import dev.counterproof.app.engine.kite.CheckedProgram
import dev.counterproof.app.engine.kite.Kite
import dev.counterproof.app.engine.kite.ast.AssignOp
import dev.counterproof.app.engine.kite.ast.BinaryOp
import dev.counterproof.app.engine.kite.ast.Expr
import dev.counterproof.app.engine.kite.ast.ForIterable
import dev.counterproof.app.engine.kite.ast.FunDecl
import dev.counterproof.app.engine.kite.ast.GuardKind
import dev.counterproof.app.engine.kite.ast.KiteType
import dev.counterproof.app.engine.kite.ast.RangeKind
import dev.counterproof.app.engine.kite.ast.Stmt
import dev.counterproof.app.engine.kite.ast.UnaryOp
import dev.counterproof.app.engine.kite.ast.elementType
import dev.counterproof.app.engine.kite.ast.expressions
import dev.counterproof.app.engine.kite.ast.forEachExpr
import dev.counterproof.app.engine.kite.ast.forEachStmt
import dev.counterproof.app.engine.kite.parse.ExprPrinter
import dev.counterproof.app.engine.kite.sema.AtomInfo
import dev.counterproof.app.engine.kite.sema.Builtins
import dev.counterproof.app.engine.util.StableHash
import dev.counterproof.app.engine.vm.TrapKind

/**
 * Compiles a type-checked Kite program into a [Chunk].
 *
 * Conventions: every expression pushes exactly one value, except Unit-valued calls, which push nothing. Every
 * statement starts with a `Step`. Conditions are decided only by `Compare` and `BoolAtom`, which carry the atom ids
 * of [CheckedProgram.nodeAtoms]. Compiler temporaries are local slots allocated in a stack discipline.
 */
class Compiler private constructor(private val checked: CheckedProgram) {
    companion object {
        fun compile(checked: CheckedProgram): Chunk = Compiler(checked).build()

        const val DEFAULT_REQUIRE_MESSAGE = "Failed requirement."
        const val DEFAULT_CHECK_MESSAGE = "Check failed."
    }

    private class Loop {
        val breaks = mutableListOf<Int>()
        val continues = mutableListOf<Int>()
    }

    private class LocalBuilder(val name: String, val slot: Int, val start: Int, val type: KiteType?, var end: Int = -1)

    private val program = checked.program
    private val nodeAtoms = checked.nodeAtoms
    private val functionIndexById: Map<Int, Int> = program.functions.withIndex().associate { it.value.id to it.index }

    private val instrs = ArrayList<Instr>()
    private val instrSites = ArrayList<Int>() // owner site per instruction (forensic metadata)
    private val siteStack = ArrayList<Int>() // sites of the statements being compiled, innermost last
    private val constants = ArrayList<Long>()
    private val constantIndex = HashMap<Long, Int>() // lookup only, never iterated
    private val strings = ArrayList<String>()
    private val stringIndex = HashMap<String, Int>() // lookup only, never iterated
    private val sites = ArrayList<SiteInfo>()
    private val siteOfStmt = HashMap<Int, Int>()
    private val functions = ArrayList<FunctionInfo>()

    private var fnIndex = 0
    private val slotOf = HashMap<Int, Int>()
    private var nextSlot = 0
    private var maxSlot = 0
    private val locals = ArrayList<LocalBuilder>()
    private val loops = ArrayList<Loop>()

    private fun build(): Chunk {
        program.functions.forEachIndexed { i, f -> function(i, f) }
        return Chunk(
            vmVersion = Kite.VM_VERSION,
            functions = functions.toList(),
            code = lower(),
            constants = constants.toLongArray(),
            strings = strings.toList(),
            sites = sites.toList(),
            atoms = remapAtoms(),
            instructions = instrs.toList(),
            instructionSites = instrSites.toIntArray(),
        )
    }

    // ------------------------------------------------------------------ functions and blocks

    private fun function(index: Int, f: FunDecl) {
        fnIndex = index
        slotOf.clear()
        locals.clear()
        loops.clear()
        nextSlot = 0
        maxSlot = 0
        val entry = instrs.size
        for (p in f.params) {
            val slot = newSlot()
            slotOf[p.id] = slot
            locals += LocalBuilder(p.name, slot, entry, p.type)
        }
        block(f.body)
        if (f.returnType == KiteType.Unit) {
            emit(Instr.Return(false))
        } else {
            emit(Instr.Trap(TrapKind.ExplicitError, string("Function '${f.name}' ended without returning a value")))
        }
        val end = instrs.size
        functions += FunctionInfo(
            name = f.name,
            entryPc = entry * Op.WIDTH,
            paramCount = f.params.size,
            localCount = maxSlot,
            paramTypes = f.params.map { it.type },
            returnType = f.returnType,
            locals = locals.map { LocalInfo(it.name, it.slot, it.start * Op.WIDTH, (if (it.end < 0) end else it.end) * Op.WIDTH, it.type) },
        )
    }

    private fun block(body: List<Stmt>) {
        val mark = nextSlot
        val localMark = locals.size
        for (s in body) stmt(s)
        closeLocals(localMark)
        nextSlot = mark
    }

    private fun closeLocals(from: Int) {
        val end = instrs.size
        for (k in from until locals.size) if (locals[k].end < 0) locals[k].end = end
    }

    // ------------------------------------------------------------------ statements

    private fun stmt(s: Stmt) {
        if (s is Stmt.TargetGhost) {
            targetGhost(s)
            return
        }
        val site = addSite(s)
        siteStack += site
        statement(s, site)
        siteStack.removeAt(siteStack.lastIndex)
    }

    private fun statement(s: Stmt, site: Int) {
        val stepAt = emit(Instr.Step(site))
        when (s) {
            is Stmt.VarDecl -> {
                expr(s.init)
                val slot = newSlot()
                slotOf[s.id] = slot
                emit(Instr.Store(slot))
                locals += LocalBuilder(s.name, slot, instrs.size, s.declaredType ?: typeOf(s.init))
            }

            is Stmt.Assign -> assign(s.target, s.op, s.value)

            is Stmt.IncDec -> assign(s.target, if (s.increment) AssignOp.ADD else AssignOp.SUB, null)

            is Stmt.If -> {
                expr(s.condition)
                val toElse = emitJump(false)
                block(s.thenBody)
                val elseBody = s.elseBody
                if (elseBody == null) {
                    patch(toElse)
                } else {
                    val toEnd = emitJump(null)
                    patch(toElse)
                    block(elseBody)
                    patch(toEnd)
                }
            }

            is Stmt.While -> {
                expr(s.condition)
                val exit = emitJump(false)
                val loop = Loop()
                loops += loop
                block(s.body)
                loops.removeAt(loops.lastIndex)
                emit(Instr.Jump(stepAt, null))
                patch(exit)
                loop.breaks.forEach { patch(it) }
                loop.continues.forEach { patch(it, stepAt) }
            }

            is Stmt.For -> forStmt(s, site)

            is Stmt.When -> whenStmt(s)

            is Stmt.Return -> {
                val value = s.value
                if (value == null) {
                    emit(Instr.Return(false))
                } else {
                    expr(value)
                    emit(Instr.Return(true))
                }
            }

            is Stmt.Break -> loops.last().breaks += emitJump(null)

            is Stmt.Continue -> loops.last().continues += emitJump(null)

            is Stmt.Guard -> {
                expr(s.condition)
                val ok = emitJump(true)
                val (kind, default) = when (s.kind) {
                    GuardKind.REQUIRE -> TrapKind.ContractViolation to DEFAULT_REQUIRE_MESSAGE
                    GuardKind.CHECK -> TrapKind.CheckFailed to DEFAULT_CHECK_MESSAGE
                }
                emit(Instr.Trap(kind, string(s.message ?: default)))
                patch(ok)
            }

            is Stmt.ExprStmt -> {
                expr(s.expr)
                if (typeOf(s.expr) != KiteType.Unit) emit(Instr.Pop)
            }

            is Stmt.TargetGhost -> Unit
        }
    }

    /** `target op= value`; a null [value] means `++` / `--` (a constant 1). */
    private fun assign(target: Expr, op: AssignOp, value: Expr?) {
        fun rhs() = if (value == null) emit(Instr.Const(1)) else expr(value)
        when (target) {
            is Expr.Name -> {
                val slot = slotFor(target)
                if (op == AssignOp.SET) {
                    rhs()
                } else {
                    emit(Instr.Load(slot))
                    rhs()
                    compound(op, typeOf(target))
                }
                emit(Instr.Store(slot))
            }

            is Expr.Index -> {
                val container = typeOf(target.target)
                val setOp = if (container is KiteType.ListOf) HeapOpKind.LIST_SET else HeapOpKind.ARRAY_SET
                if (op == AssignOp.SET) {
                    expr(target.target)
                    expr(target.index)
                    rhs()
                } else {
                    val mark = nextSlot
                    val tc = newSlot()
                    val ti = newSlot()
                    expr(target.target)
                    emit(Instr.Store(tc))
                    expr(target.index)
                    emit(Instr.Store(ti))
                    emit(Instr.Load(tc))
                    emit(Instr.Load(ti))
                    emit(Instr.Load(tc))
                    emit(Instr.Load(ti))
                    emit(Instr.HeapOp(getOp(container)))
                    rhs()
                    compound(op, typeOf(target))
                    nextSlot = mark
                }
                emit(Instr.HeapOp(setOp))
            }

            else -> error("Unsupported assignment target ${target::class.simpleName}")
        }
    }

    private fun compound(op: AssignOp, type: KiteType) {
        if (op == AssignOp.ADD && type == KiteType.String) {
            emit(Instr.Builtin(BuiltinId.STR_CONCAT, 2))
            return
        }
        val arith = when (op) {
            AssignOp.ADD -> ArithOp.ADD
            AssignOp.SUB -> ArithOp.SUB
            AssignOp.MUL -> ArithOp.MUL
            AssignOp.DIV -> ArithOp.DIV
            AssignOp.REM -> ArithOp.REM
            AssignOp.SET -> error("SET is not compound")
        }
        emit(Instr.Arith(arith, type == KiteType.Long))
    }

    private fun forStmt(s: Stmt.For, site: Int) {
        val mark = nextSlot
        val v = newSlot()
        slotOf[s.id] = v
        val atom = nodeAtoms[s.id]?.firstOrNull() ?: -1
        val loop = Loop()
        val exits = mutableListOf<Int>()
        val loopLocal = locals.size
        val body: Int
        val cont: Int
        when (val it = s.iterable) {
            is ForIterable.Range -> {
                val wide = typeOf(it.start) == KiteType.Long
                val tEnd = newSlot()
                val tStep = newSlot()
                val tLast = newSlot()
                expr(it.start)
                locals += LocalBuilder(s.variable, v, instrs.size, if (wide) KiteType.Long else KiteType.Int)
                emit(Instr.Store(v))
                expr(it.end)
                emit(Instr.Store(tEnd))
                val step = it.step
                if (step == null) emit(Instr.Const(1)) else expr(step)
                emit(Instr.Store(tStep))
                val (lastId, cmp) = when (it.kind) {
                    RangeKind.RANGE_TO -> BuiltinId.RANGE_LAST_UP to CmpKind.LE
                    RangeKind.UNTIL -> BuiltinId.RANGE_LAST_UNTIL to CmpKind.LT
                    RangeKind.DOWN_TO -> BuiltinId.RANGE_LAST_DOWN to CmpKind.GE
                }
                emit(Instr.Load(v))
                emit(Instr.Load(tEnd))
                emit(Instr.Load(tStep))
                emit(Instr.Builtin(lastId, 3))
                emit(Instr.Store(tLast))
                emit(Instr.Load(v))
                emit(Instr.Load(tEnd))
                emit(Instr.Compare(cmp, atom))
                exits += emitJump(false)
                body = instrs.size
                loops += loop
                block(s.body)
                loops.removeAt(loops.lastIndex)
                cont = instrs.size
                emit(Instr.Load(v))
                emit(Instr.Load(tLast))
                emit(Instr.Compare(CmpKind.EQ, -1))
                exits += emitJump(true)
                emit(Instr.Load(v))
                emit(Instr.Load(tStep))
                emit(Instr.Arith(if (it.kind == RangeKind.DOWN_TO) ArithOp.SUB else ArithOp.ADD, wide))
                emit(Instr.Store(v))
            }

            is ForIterable.Each -> {
                val collection = it.collection
                val indices = collection is Expr.Member && collection.name == "indices"
                val owner = if (collection is Expr.Member && indices) collection.target else collection
                val ownerType = typeOf(owner)
                val tColl = newSlot()
                val tSize = newSlot()
                val tIdx = newSlot()
                expr(owner)
                emit(Instr.Store(tColl))
                emit(Instr.Load(tColl))
                emit(Instr.Builtin(if (ownerType == KiteType.String) BuiltinId.STR_LENGTH else BuiltinId.SIZE, 1))
                emit(Instr.Store(tSize))
                emit(Instr.Load(tSize))
                emit(Instr.Const(0))
                emit(Instr.Compare(CmpKind.GT, atom))
                exits += emitJump(false)
                emit(Instr.Const(0))
                emit(Instr.Store(tIdx))
                body = instrs.size
                if (indices) {
                    emit(Instr.Load(tIdx))
                } else {
                    emit(Instr.Load(tColl))
                    emit(Instr.Load(tIdx))
                    emit(Instr.HeapOp(getOp(ownerType)))
                }
                emit(Instr.Store(v))
                locals += LocalBuilder(s.variable, v, instrs.size, if (indices) KiteType.Int else ownerType.elementType())
                loops += loop
                block(s.body)
                loops.removeAt(loops.lastIndex)
                cont = instrs.size
                emit(Instr.Load(tIdx))
                emit(Instr.Const(1))
                emit(Instr.Arith(ArithOp.ADD, false))
                emit(Instr.Store(tIdx))
                emit(Instr.Load(tIdx))
                emit(Instr.Load(tSize))
                emit(Instr.Compare(CmpKind.LT, -1))
                exits += emitJump(false)
            }
        }
        emit(Instr.Step(site))
        emit(Instr.Jump(body, null))
        exits.forEach { patch(it) }
        loop.breaks.forEach { patch(it) }
        loop.continues.forEach { patch(it, cont) }
        closeLocals(loopLocal)
        nextSlot = mark
    }

    private fun whenStmt(s: Stmt.When) {
        val mark = nextSlot
        val subject = newSlot()
        expr(s.subject)
        emit(Instr.Store(subject))
        val cmp = if (typeOf(s.subject) == KiteType.String) CmpKind.STR_EQ else CmpKind.EQ
        val armJumps = s.arms.map { arm ->
            arm.constants.map { c ->
                emit(Instr.Load(subject))
                constant(c)
                emit(Instr.Compare(cmp, nodeAtoms[c.id]?.firstOrNull() ?: -1))
                emitJump(true)
            }
        }
        // No constant matched: go to the else body (laid out last so sites follow source order).
        val toElse = emitJump(null)
        val ends = mutableListOf<Int>()
        s.arms.forEachIndexed { i, arm ->
            armJumps[i].forEach { patch(it) }
            block(arm.body)
            ends += emitJump(null)
        }
        patch(toElse)
        s.elseBody?.let { block(it) }
        ends.forEach { patch(it) }
        nextSlot = mark
    }

    private fun targetGhost(s: Stmt.TargetGhost) {
        val site = addSite(s)
        siteStack += site
        val enter = emit(Instr.Ghost(enter = true))
        emit(Instr.Step(site))
        expr(s.condition)
        emit(Instr.Pop)
        emit(Instr.Ghost(enter = false))
        instrs[enter] = Instr.Ghost(enter = true, exit = instrs.size)
        siteStack.removeAt(siteStack.lastIndex)
    }

    // ------------------------------------------------------------------ expressions

    private fun expr(e: Expr) {
        exprBody(e)
        val atoms = nodeAtoms[e.id] ?: return
        if (e is Expr.InRange || (e is Expr.Binary && e.op.isComparison)) return
        emit(Instr.BoolAtom(atoms.first()))
    }

    private fun exprBody(e: Expr) {
        when (e) {
            is Expr.IntLit -> emit(Instr.Const(e.value.toLong()))

            is Expr.LongLit -> emit(Instr.Const(e.value))

            is Expr.BoolLit -> emit(Instr.Const(if (e.value) 1 else 0))

            is Expr.CharLit -> emit(Instr.Const(e.value.code.toLong()))

            is Expr.StringLit -> emit(Instr.LoadString(string(e.value)))

            is Expr.Name -> emit(Instr.Load(slotFor(e)))

            is Expr.Unary -> {
                expr(e.operand)
                when (e.op) {
                    UnaryOp.NEG -> emit(Instr.Arith(ArithOp.NEG, typeOf(e) == KiteType.Long))
                    UnaryOp.NOT -> emit(Instr.Not)
                }
            }

            is Expr.Binary -> binary(e)

            is Expr.Call -> call(e)

            is Expr.Index -> {
                expr(e.target)
                expr(e.index)
                emit(Instr.HeapOp(getOp(typeOf(e.target))))
            }

            is Expr.Member -> member(e)

            is Expr.IfExpr -> {
                expr(e.condition)
                val toElse = emitJump(false)
                expr(e.thenExpr)
                val toEnd = emitJump(null)
                patch(toElse)
                expr(e.elseExpr)
                patch(toEnd)
            }

            is Expr.InRange -> inRange(e)
        }
    }

    private fun binary(e: Expr.Binary) {
        when {
            e.op.isLogical -> {
                expr(e.left)
                emit(Instr.Dup)
                val skip = emitJump(e.op == BinaryOp.OR)
                emit(Instr.Pop)
                expr(e.right)
                patch(skip)
            }

            e.op.isComparison -> {
                expr(e.left)
                expr(e.right)
                emit(Instr.Compare(cmpKind(e.op, typeOf(e.left)), nodeAtoms[e.id]?.firstOrNull() ?: -1))
            }

            e.op == BinaryOp.ADD && typeOf(e) == KiteType.String -> {
                expr(e.left)
                expr(e.right)
                emit(Instr.Builtin(BuiltinId.STR_CONCAT, 2))
            }

            else -> {
                expr(e.left)
                expr(e.right)
                val op = when (e.op) {
                    BinaryOp.ADD -> ArithOp.ADD
                    BinaryOp.SUB -> ArithOp.SUB
                    BinaryOp.MUL -> ArithOp.MUL
                    BinaryOp.DIV -> ArithOp.DIV
                    BinaryOp.REM -> ArithOp.REM
                    BinaryOp.SHL -> ArithOp.SHL
                    BinaryOp.SHR -> ArithOp.SHR
                    BinaryOp.USHR -> ArithOp.USHR
                    BinaryOp.BIT_AND -> ArithOp.AND
                    BinaryOp.BIT_OR -> ArithOp.OR
                    BinaryOp.BIT_XOR -> ArithOp.XOR
                    else -> error("Operator ${e.op} cannot be compiled outside a for loop or 'in' test")
                }
                emit(Instr.Arith(op, typeOf(e) == KiteType.Long))
            }
        }
    }

    private fun cmpKind(op: BinaryOp, operand: KiteType): CmpKind {
        val eq = op == BinaryOp.EQ
        return when {
            operand == KiteType.String -> if (eq) CmpKind.STR_EQ else CmpKind.STR_NE

            operand == KiteType.Interval || operand == KiteType.Edge -> if (eq) CmpKind.REC_EQ else CmpKind.REC_NE

            else -> when (op) {
                BinaryOp.EQ -> CmpKind.EQ
                BinaryOp.NE -> CmpKind.NE
                BinaryOp.LT -> CmpKind.LT
                BinaryOp.LE -> CmpKind.LE
                BinaryOp.GT -> CmpKind.GT
                else -> CmpKind.GE
            }
        }
    }

    private fun inRange(e: Expr.InRange) {
        val mark = nextSlot
        val tv = newSlot()
        val tl = newSlot()
        val th = newSlot()
        expr(e.value)
        emit(Instr.Store(tv))
        expr(e.low)
        emit(Instr.Store(tl))
        expr(e.high)
        emit(Instr.Store(th))
        val atoms = nodeAtoms[e.id]
        emit(Instr.Load(tv))
        emit(Instr.Load(tl))
        emit(Instr.Compare(CmpKind.GE, atoms?.getOrNull(0) ?: -1))
        emit(Instr.Dup)
        val skip = emitJump(false)
        emit(Instr.Pop)
        emit(Instr.Load(tv))
        emit(Instr.Load(th))
        emit(Instr.Compare(CmpKind.LE, atoms?.getOrNull(1) ?: -1))
        patch(skip)
        if (e.negated) emit(Instr.Not)
        nextSlot = mark
    }

    private fun call(e: Expr.Call) {
        val receiver = e.receiver
        val user = bindingOf(e.id)?.let { functionIndexById[it] }
        if (receiver == null && user != null) {
            e.args.forEach { expr(it) }
            emit(Instr.Call(user, e.args.size))
            return
        }
        if (receiver == null) {
            e.args.forEach { expr(it) }
            emit(Instr.Builtin(functionId(e.callee, typeOf(e)), e.args.size))
            return
        }
        val receiverType = typeOf(receiver)
        expr(receiver)
        if (e.callee == "toLong" || e.callee == "toInt") {
            emit(Instr.Convert(toLong = e.callee == "toLong"))
            return
        }
        e.args.forEach { expr(it) }
        emit(Instr.Builtin(methodId(e.callee, receiverType), e.args.size + 1))
    }

    private fun functionId(name: String, result: KiteType): BuiltinId = when (name) {
        "maxOf" -> if (result == KiteType.Long) BuiltinId.MAX_LONG else BuiltinId.MAX_INT
        "minOf" -> if (result == KiteType.Long) BuiltinId.MIN_LONG else BuiltinId.MIN_INT
        "abs" -> if (result == KiteType.Long) BuiltinId.ABS_LONG else BuiltinId.ABS_INT
        "IntArray" -> BuiltinId.NEW_INT_ARRAY
        "LongArray" -> BuiltinId.NEW_LONG_ARRAY
        "BooleanArray" -> BuiltinId.NEW_BOOL_ARRAY
        "intArrayOf" -> BuiltinId.INT_ARRAY_OF
        "longArrayOf" -> BuiltinId.LONG_ARRAY_OF
        "booleanArrayOf" -> BuiltinId.BOOL_ARRAY_OF
        "sortedByStart" -> BuiltinId.SORTED_BY_START
        "sortedByEnd" -> BuiltinId.SORTED_BY_END
        "mutableListOf" -> BuiltinId.NEW_LIST
        "listOf" -> BuiltinId.LIST_OF
        "Interval" -> BuiltinId.NEW_INTERVAL
        "Edge" -> BuiltinId.NEW_EDGE
        "IntMap" -> BuiltinId.NEW_INT_MAP
        "swap" -> BuiltinId.SWAP
        "require" -> BuiltinId.REQUIRE
        "check" -> BuiltinId.CHECK
        "error" -> BuiltinId.ERROR
        else -> error("No lowering for built-in function '$name'")
    }

    private fun methodId(name: String, receiver: KiteType): BuiltinId = when (name) {
        "copyOf" -> BuiltinId.COPY_OF
        "fill" -> BuiltinId.FILL
        "reverse" -> BuiltinId.REVERSE
        "sum" -> if (receiver == KiteType.LongArray) BuiltinId.SUM_LONG else BuiltinId.SUM_INT
        "sort" -> BuiltinId.SORT
        "substring" -> BuiltinId.STR_SUBSTRING
        "reversed" -> BuiltinId.STR_REVERSED
        "add" -> BuiltinId.LIST_ADD
        "removeLast" -> BuiltinId.LIST_REMOVE_LAST
        "last" -> BuiltinId.LIST_LAST
        "isEmpty" -> BuiltinId.LIST_IS_EMPTY
        "isNotEmpty" -> BuiltinId.LIST_IS_NOT_EMPTY
        "clear" -> BuiltinId.LIST_CLEAR
        "degree" -> BuiltinId.GRAPH_DEGREE
        "neighbor" -> BuiltinId.GRAPH_NEIGHBOR
        "weight" -> BuiltinId.GRAPH_WEIGHT
        "edge" -> BuiltinId.GRAPH_EDGE
        "get" -> BuiltinId.MAP_GET
        "put" -> BuiltinId.MAP_PUT
        "containsKey" -> BuiltinId.MAP_CONTAINS
        else -> error("No lowering for method '$name' on $receiver")
    }

    private fun member(e: Expr.Member) {
        val target = e.target
        if (target is Expr.Name && bindingOf(target.id) == null && Builtins.staticReceiver(target.name) != null) {
            emit(Instr.Const(staticConstant(target.name, e.name)))
            return
        }
        val type = typeOf(target)
        expr(target)
        val id = when (e.name) {
            "size" -> if (type == KiteType.IntMap) BuiltinId.MAP_SIZE else BuiltinId.SIZE
            "lastIndex" -> BuiltinId.LAST_INDEX
            "length" -> BuiltinId.STR_LENGTH
            "code" -> BuiltinId.CODE
            "start" -> BuiltinId.INTERVAL_START
            "end" -> BuiltinId.INTERVAL_END
            "u" -> BuiltinId.EDGE_U
            "v" -> BuiltinId.EDGE_V
            "w" -> BuiltinId.EDGE_W
            "n" -> BuiltinId.GRAPH_N
            "m" -> BuiltinId.GRAPH_M
            else -> error("No lowering for property '${e.name}' on $type")
        }
        emit(Instr.Builtin(id, 1))
    }

    private fun staticConstant(type: String, name: String): Long = when (type to name) {
        "Int" to "MAX_VALUE" -> Int.MAX_VALUE.toLong()
        "Int" to "MIN_VALUE" -> Int.MIN_VALUE.toLong()
        "Long" to "MAX_VALUE" -> Long.MAX_VALUE
        "Long" to "MIN_VALUE" -> Long.MIN_VALUE
        else -> error("Unknown constant $type.$name")
    }

    /** A `when` branch constant, compiled without the atom hook (its atom is the `subject == c` comparison). */
    private fun constant(c: Expr) {
        when (c) {
            is Expr.Member -> member(c)
            else -> exprBody(c)
        }
    }

    private fun getOp(container: KiteType): HeapOpKind = when (container) {
        KiteType.String -> HeapOpKind.STR_GET
        is KiteType.ListOf -> HeapOpKind.LIST_GET
        else -> HeapOpKind.ARRAY_GET
    }

    // ------------------------------------------------------------------ sites and atoms

    private fun addSite(s: Stmt): Int {
        val id = sites.size
        val (kind, text) = describe(s)
        sites += SiteInfo(id, fnIndex, s.span.line, s.span.column, kind, text, StableHash.fnv64("$kind|$text"))
        siteOfStmt[s.id] = id
        return id
    }

    private fun describe(s: Stmt): Pair<String, String> {
        fun p(e: Expr) = ExprPrinter.print(e)
        return when (s) {
            is Stmt.VarDecl -> "vardecl" to "${if (s.mutable) "var" else "val"} ${s.name} = ${p(s.init)}"
            is Stmt.Assign -> "assign" to "${p(s.target)} ${s.op.symbol} ${p(s.value)}"
            is Stmt.IncDec -> "incdec" to "${p(s.target)}${if (s.increment) "++" else "--"}"
            is Stmt.If -> "if" to "if (${p(s.condition)})"
            is Stmt.While -> "while" to "while (${p(s.condition)})"
            is Stmt.For -> "for" to "for (${s.variable} in ${iterableText(s.iterable)})"
            is Stmt.When -> "when" to "when (${p(s.subject)})"
            is Stmt.Return -> "return" to (s.value?.let { "return ${p(it)}" } ?: "return")
            is Stmt.Break -> "break" to "break"
            is Stmt.Continue -> "continue" to "continue"
            is Stmt.Guard -> "guard" to "${s.kind.keyword}(${p(s.condition)})"
            is Stmt.ExprStmt -> "expr" to p(s.expr)
            is Stmt.TargetGhost -> "target" to "//@target ${p(s.condition)}"
        }
    }

    private fun iterableText(it: ForIterable): String = when (it) {
        is ForIterable.Range -> {
            val range = if (it.kind == RangeKind.RANGE_TO) {
                "${ExprPrinter.print(it.start)}..${ExprPrinter.print(it.end)}"
            } else {
                "${ExprPrinter.print(it.start)} ${it.kind.symbol} ${ExprPrinter.print(it.end)}"
            }
            it.step?.let { step -> "$range step ${ExprPrinter.print(step)}" } ?: range
        }

        is ForIterable.Each -> ExprPrinter.print(it.collection)
    }

    /** Rewrites each atom's AST site id into the index of the enclosing statement's [SiteInfo]. */
    private fun remapAtoms(): List<AtomInfo> {
        val enclosing = HashMap<Int, Int>()
        for (f in program.functions) {
            forEachStmt(f.body) { s ->
                enclosing[s.id] = s.id
                for (e in s.expressions()) forEachExpr(e) { enclosing[it.id] = s.id }
                if (s is Stmt.When) s.arms.forEach { enclosing[it.id] = s.id }
            }
        }
        return checked.atoms.map { a ->
            val stmtId = enclosing[a.siteId] ?: error("Atom ${a.atomId} has no enclosing statement")
            a.copy(siteId = siteOfStmt[stmtId] ?: error("Statement $stmtId has no site"))
        }
    }

    // ------------------------------------------------------------------ emission helpers

    private fun typeOf(e: Expr): KiteType = checked.exprTypes[e.id] ?: error("No type recorded for node ${e.id}")

    private fun bindingOf(id: Int): Int? = checked.bindings[id]

    private fun slotFor(name: Expr.Name): Int {
        val decl = bindingOf(name.id) ?: error("Unbound name '${name.name}'")
        return slotOf[decl] ?: error("No slot for '${name.name}'")
    }

    private fun newSlot(): Int {
        val s = nextSlot++
        if (nextSlot > maxSlot) maxSlot = nextSlot
        return s
    }

    private fun string(s: String): Int = stringIndex.getOrPut(s) {
        strings += s
        strings.size - 1
    }

    private fun emit(ins: Instr): Int {
        if (ins is Instr.Const) {
            constantIndex.getOrPut(ins.value) {
                constants += ins.value
                constants.size - 1
            }
        }
        instrs += ins
        instrSites += siteStack.lastOrNull() ?: -1
        return instrs.size - 1
    }

    private fun emitJump(whenValue: Boolean?): Int = emit(Instr.Jump(-1, whenValue))

    private fun patch(at: Int, target: Int = instrs.size) {
        val jump = instrs[at] as Instr.Jump
        instrs[at] = jump.copy(target = target)
    }

    private fun lower(): IntArray {
        val code = IntArray(instrs.size * Op.WIDTH)
        for ((i, ins) in instrs.withIndex()) {
            val o = i * Op.WIDTH
            var a = 0
            var b = 0
            code[o] = when (ins) {
                is Instr.Const -> {
                    a = constantIndex.getValue(ins.value)
                    Op.CONST
                }

                is Instr.LoadString -> {
                    a = ins.index
                    Op.STR
                }

                is Instr.Load -> {
                    a = ins.slot
                    Op.LOAD
                }

                is Instr.Store -> {
                    a = ins.slot
                    Op.STORE
                }

                is Instr.Arith -> {
                    a = ins.op.ordinal
                    b = if (ins.wide) 1 else 0
                    Op.ARITH
                }

                is Instr.Convert -> {
                    a = if (ins.toLong) 1 else 0
                    Op.CONV
                }

                is Instr.Compare -> {
                    a = ins.kind.ordinal
                    b = ins.atomId
                    Op.CMP
                }

                is Instr.BoolAtom -> {
                    a = ins.atomId
                    Op.BATOM
                }

                is Instr.Jump -> {
                    check(ins.target >= 0) { "Unpatched jump at $i" }
                    a = ins.target * Op.WIDTH
                    when (ins.whenValue) {
                        null -> Op.JUMP
                        true -> Op.JUMP_TRUE
                        false -> Op.JUMP_FALSE
                    }
                }

                is Instr.Call -> {
                    a = ins.function
                    b = ins.argc
                    Op.CALL
                }

                is Instr.Builtin -> {
                    a = ins.id.ordinal
                    b = ins.argc
                    Op.BUILTIN
                }

                is Instr.HeapOp -> {
                    a = ins.op.ordinal
                    Op.HEAP
                }

                is Instr.Step -> {
                    a = ins.siteId
                    Op.STEP
                }

                is Instr.Return -> {
                    a = if (ins.hasValue) 1 else 0
                    Op.RETURN
                }

                is Instr.Trap -> {
                    a = ins.kind.ordinal
                    b = ins.message
                    Op.TRAP
                }

                Instr.Not -> Op.NOT

                Instr.Pop -> Op.POP

                Instr.Dup -> Op.DUP

                is Instr.Ghost -> if (ins.enter) {
                    a = ins.exit * Op.WIDTH
                    Op.GHOST_ENTER
                } else {
                    Op.GHOST_EXIT
                }
            }
            code[o + 1] = a
            code[o + 2] = b
        }
        return code
    }
}

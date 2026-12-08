package ohi.andre.consolelauncher.managers.lua.vm

import party.iroiro.luajava.JFunction
import party.iroiro.luajava.Lua
import party.iroiro.luajava.LuaException
import party.iroiro.luajava.lua54.Lua54
import java.nio.ByteBuffer
import java.util.IdentityHashMap

/**
 * One sandboxed Lua 5.4 state. Not thread safe: the caller serialises access.
 *
 * Kotlin functions reach Lua through a single dispatcher that only the prelude holds, so scripts
 * never see a Java object. Every [HOOK_INSTRUCTIONS] instructions a hook checks the memory cap and
 * calls [onCheck], which throws [LuaError] to stop a script that has run too long.
 */
class LuaVm(private val onCheck: () -> Unit = {}) : AutoCloseable {
    private val lua: Lua = Lua54()
    private val hosts = ArrayList<VarArgFunction>()
    private val hostIds = IdentityHashMap<VarArgFunction, Int>()
    private val makeStub: Int
    private var closed = false

    init {
        lua.openLibraries()
        lua.load(PRELUDE)
        lua.push(JFunction { state -> dispatch(state) })
        lua.pCall(1, 1)
        makeStub = lua.ref()
    }

    /** Runs a chunk. [chunkName] shows in error messages as `name:line:`. */
    fun run(source: String, chunkName: String) {
        guarded {
            load(source, chunkName)
            lua.pCall(0, 0)
        }
    }

    /** Compiles a chunk without running it; throws [LuaError] on a syntax error. */
    fun check(source: String, chunkName: String) {
        guarded { load(source, chunkName) }
    }

    private fun load(source: String, chunkName: String) {
        val bytes = source.toByteArray(Charsets.UTF_8)
        val buffer = ByteBuffer.allocateDirect(bytes.size).put(bytes)
        buffer.flip()
        lua.load(buffer, "=$chunkName")
    }

    fun setGlobal(name: String, value: LuaValue) = guarded {
        write(lua, value, 0)
        lua.setGlobal(name)
    }

    fun getGlobal(name: String): LuaValue = guarded {
        lua.getGlobal(name)
        read(lua, -1)
    }

    fun isFunction(name: String): Boolean = guarded {
        lua.getGlobal(name)
        lua.isFunction(-1)
    }

    /** Calls a global function if it exists. Returns false when there is none. */
    fun call(name: String, args: Array<out LuaValue?>): Boolean = guarded {
        lua.getGlobal(name)
        if (!lua.isFunction(-1)) return@guarded false
        for (arg in args) write(lua, arg ?: LuaValue.NIL, 0)
        lua.pCall(args.size, 0)
        true
    }

    /** A Kotlin view of a global table whose reads and writes go straight to Lua. */
    fun globalTable(name: String): LuaTable = LiveGlobalTable(name)

    /** Kilobytes the Lua heap is using. */
    fun memoryKb(): Double = guarded {
        lua.getGlobal("__retui_mem")
        if (lua.isFunction(-1)) { lua.pCall(0, 1); lua.toNumber(-1) } else 0.0
    }

    override fun close() {
        if (closed) return
        closed = true
        lua.close()
    }

    private inline fun <T> guarded(block: () -> T): T {
        if (closed) throw LuaError("Lua state is closed")
        val top = lua.top
        try {
            return block()
        } catch (e: LuaException) {
            throw LuaError(cleanMessage(e.message))
        } finally {
            if (!closed) lua.top = top
        }
    }

    private fun dispatch(state: Lua): Int {
        val top = state.top
        val id = state.toInteger(1).toInt()
        return try {
            if (id == 0) {
                onCheck()
                state.push(true)
                return 1
            }
            val function = hosts[id - 1]
            val args = ArrayList<LuaValue>(top - 1)
            for (i in 2..top) args.add(read(state, i))
            val out = function.invoke(Varargs.of(args)) ?: LuaValue.NIL
            state.push(true)
            if (out.narg() > 0) {
                write(state, out.arg1(), 0)
                2
            } else 1
        } catch (t: Throwable) {
            state.top = top
            state.push(false)
            state.push(if (t is LuaError) (t.message ?: "error") else t.javaClass.simpleName + (t.message?.let { ": $it" } ?: ""))
            2
        }
    }

    private class ReadContext {
        var seen = 0
        val tables = ArrayList<LuaTable>()
        var entries = 0
    }

    private fun read(state: Lua, index: Int): LuaValue {
        val context = ReadContext()
        val value = read(state, absolute(state, index), context)
        if (context.seen != 0) state.remove(context.seen)
        return value
    }

    private fun read(state: Lua, index: Int, context: ReadContext): LuaValue = when (state.type(index)) {
        Lua.LuaType.BOOLEAN -> LuaValue.valueOf(state.toBoolean(index))
        Lua.LuaType.NUMBER -> LuaValue.valueOf(state.toNumber(index))
        Lua.LuaType.STRING -> LuaValue.valueOf(state.toString(index) ?: "")
        Lua.LuaType.TABLE -> readTable(state, index, context)
        Lua.LuaType.FUNCTION -> LuaFunctionRef
        else -> LuaValue.NIL
    }

    private fun readTable(state: Lua, index: Int, context: ReadContext): LuaTable {
        if (context.seen == 0) {
            state.newTable()
            context.seen = state.top
        }
        state.pushValue(index)
        state.rawGet(context.seen)
        if (!state.isNil(-1)) {
            val known = context.tables[state.toInteger(-1).toInt()]
            state.pop(1)
            return known
        }
        state.pop(1)
        val table = LuaTable()
        context.tables.add(table)
        state.pushValue(index)
        state.push((context.tables.size - 1).toLong())
        state.rawSet(context.seen)
        state.pushNil()
        while (state.next(index) != 0) {
            if (++context.entries > MAX_READ_ENTRIES) throw LuaError("table too large to pass to the launcher")
            val key = read(state, state.top - 1, context)
            val value = read(state, state.top, context)
            if (!key.isnil() && !value.isnil()) table.set(key, value)
            state.pop(1)
        }
        return table
    }

    private fun write(state: Lua, value: LuaValue, depth: Int) {
        if (depth > MAX_WRITE_DEPTH) throw LuaError("table nested too deeply")
        when (value) {
            is LuaBoolean -> state.push(value.value)
            is LuaNumber -> pushNumber(state, value.value)
            is LuaString -> state.push(value.value)
            is VarArgFunction -> pushFunction(state, value, 0)
            is LiveGlobalTable -> state.getGlobal(value.name)
            is LuaTable -> {
                state.newTable()
                val table = state.top
                for ((key, item) in value.entries()) {
                    write(state, key, depth + 1)
                    if (item is VarArgFunction) pushFunction(state, item, table) else write(state, item, depth + 1)
                    state.rawSet(table)
                }
            }
            else -> state.pushNil()
        }
    }

    private fun pushNumber(state: Lua, number: Double) {
        if (number == Math.rint(number) && kotlin.math.abs(number) < MAX_EXACT_INTEGER) state.push(number.toLong())
        else state.push(number as Number)
    }

    private fun pushFunction(state: Lua, function: VarArgFunction, owner: Int) {
        val id = hostIds.getOrPut(function) { hosts.add(function); hosts.size }
        state.refGet(makeStub)
        state.push(id.toLong())
        if (owner > 0) state.pushValue(owner) else state.pushNil()
        state.pCall(2, 1)
    }

    private inner class LiveGlobalTable(val name: String) : LuaTable() {
        private var snapshot: LuaValue = LuaValue.NIL

        override fun get(key: LuaValue): LuaValue = guarded {
            lua.getGlobal(name)
            if (!lua.isTable(-1)) return@guarded LuaValue.NIL
            write(lua, key, 0)
            lua.rawGet(-2)
            read(lua, -1)
        }

        override fun set(key: LuaValue, value: LuaValue?) = guarded {
            lua.getGlobal(name)
            if (!lua.isTable(-1)) return@guarded
            val table = lua.top
            write(lua, key, 0)
            val item = value ?: LuaValue.NIL
            if (item is VarArgFunction) pushFunction(lua, item, table) else write(lua, item, 0)
            lua.rawSet(table)
        }

        override fun length(): Int = guarded {
            lua.getGlobal(name)
            if (lua.isTable(-1)) lua.rawLength(-1) else 0
        }

        override fun next(key: LuaValue): Varargs {
            if (key.isnil() || !snapshot.istable()) snapshot = getGlobal(name)
            return snapshot.next(key)
        }
    }

    companion object {
        private const val HOOK_INSTRUCTIONS = 10_000
        private const val MEMORY_LIMIT_KB = 32 * 1024
        private const val MAX_READ_ENTRIES = 200_000
        private const val MAX_WRITE_DEPTH = 64
        private const val MAX_EXACT_INTEGER = 9_007_199_254_740_992.0

        private fun absolute(state: Lua, index: Int) = if (index < 0) state.top + index + 1 else index

        private fun cleanMessage(message: String?): String {
            val text = message ?: "Lua error"
            return text.removePrefix("RUNTIME: ").removePrefix("SYNTAX: ").removePrefix("MEMORY: ").trim()
        }

        private val PRELUDE = """
            local host = ...
            local sethook, gc, error, rawequal, select = debug.sethook, collectgarbage, error, rawequal, select
            gc("generational")
            for _, name in ipairs({ "io", "os", "package", "require", "debug", "load", "loadfile", "dofile",
                "loadstring", "collectgarbage", "coroutine", "java", "luajava", "jit" }) do
              _G[name] = nil
            end
            string.dump = nil
            __retui_mem = function() return gc("count") end
            sethook(function()
              if gc("count") > $MEMORY_LIMIT_KB then error("memory limit exceeded", 0) end
              local ok, message = host(0)
              if not ok then error(message, 0) end
            end, "", $HOOK_INSTRUCTIONS)
            return function(id, owner)
              return function(...)
                local ok, result
                if owner ~= nil and rawequal((...), owner) then
                  ok, result = host(id, select(2, ...))
                else
                  ok, result = host(id, ...)
                end
                if ok then return result end
                error(result, 2)
              end
            end
        """.trimIndent()
    }
}

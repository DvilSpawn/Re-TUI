package ohi.andre.consolelauncher.managers.lua.vm

/**
 * Plain Kotlin copies of Lua values, used on the Kotlin side of the bridge.
 * Tables are copied when they cross from Lua, except the live globals from [LuaVm.globalTable].
 * Behaves like the LuaJ values the widget API was written against: numeric strings count as
 * numbers and whole numbers print without ".0".
 */
open class Varargs internal constructor(private val values: List<LuaValue>) {
    open fun narg(): Int = values.size
    open fun arg(i: Int): LuaValue = values.getOrNull(i - 1) ?: LuaValue.NIL
    fun arg1(): LuaValue = arg(1)

    companion object {
        fun of(values: List<LuaValue>): Varargs = if (values.size == 1) values[0] else Varargs(values)
        val EMPTY = Varargs(emptyList())
    }
}

class LuaError(message: String?) : RuntimeException(message)

open class LuaValue internal constructor() : Varargs(emptyList()) {
    override fun narg(): Int = 1
    override fun arg(i: Int): LuaValue = if (i == 1) this else NIL

    open fun isnil(): Boolean = false
    open fun istable(): Boolean = false
    open fun isstring(): Boolean = false
    open fun isnumber(): Boolean = false
    open fun isboolean(): Boolean = false
    open fun isfunction(): Boolean = false
    fun isuserdata(): Boolean = false
    fun isthread(): Boolean = false

    open fun tojstring(): String = toString()
    open fun todouble(): Double = 0.0
    fun toint(): Int = todouble().toInt()
    open fun toboolean(): Boolean = true
    fun optjstring(fallback: String): String = if (isnil()) fallback else tojstring()

    open fun length(): Int = 0
    open fun get(key: LuaValue): LuaValue = NIL
    fun get(key: String): LuaValue = get(valueOf(key))
    fun get(key: Int): LuaValue = get(valueOf(key))
    open fun set(key: LuaValue, value: LuaValue?) { throw LuaError("attempt to index a ${typename()} value") }
    fun set(key: String, value: LuaValue?) = set(valueOf(key), value)
    fun set(key: Int, value: LuaValue?) = set(valueOf(key), value)
    fun set(key: String, value: String?) = set(valueOf(key), valueOf(value))
    fun set(key: String, value: Int) = set(valueOf(key), valueOf(value))
    open fun next(key: LuaValue): Varargs = NIL

    open fun typename(): String = "value"

    companion object {
        @JvmField val NIL: LuaValue = LuaNil
        @JvmField val NONE: Varargs = Varargs.EMPTY
        @JvmField val TRUE: LuaValue = LuaBoolean(true)
        @JvmField val FALSE: LuaValue = LuaBoolean(false)
        @JvmField val ZERO: LuaValue = LuaNumber(0.0)

        fun valueOf(value: Int): LuaValue = LuaNumber(value.toDouble())
        fun valueOf(value: Long): LuaValue = LuaNumber(value.toDouble())
        fun valueOf(value: Double): LuaValue = LuaNumber(value)
        fun valueOf(value: Boolean): LuaValue = if (value) TRUE else FALSE
        fun valueOf(value: String?): LuaValue = if (value == null) NIL else LuaString(value)
        fun error(message: String?): LuaValue = throw LuaError(message)
    }
}

object LuaNil : LuaValue() {
    override fun isnil() = true
    override fun toboolean() = false
    override fun tojstring() = "nil"
    override fun typename() = "nil"
}

class LuaBoolean internal constructor(val value: Boolean) : LuaValue() {
    override fun isboolean() = true
    override fun toboolean() = value
    override fun tojstring() = value.toString()
    override fun typename() = "boolean"
    override fun equals(other: Any?) = other is LuaBoolean && other.value == value
    override fun hashCode() = value.hashCode()
}

class LuaNumber internal constructor(val value: Double) : LuaValue() {
    override fun isnumber() = true
    override fun isstring() = true
    override fun todouble() = value
    override fun tojstring(): String = formatNumber(value)
    override fun typename() = "number"
    override fun equals(other: Any?) = other is LuaNumber && other.value == value
    override fun hashCode() = value.hashCode()

    companion object {
        fun formatNumber(value: Double): String {
            if (value.isNaN()) return if (value.toRawBits() < 0) "-nan" else "nan"
            if (value.isInfinite()) return if (value > 0) "inf" else "-inf"
            if (value == Math.rint(value) && kotlin.math.abs(value) < 1e15) return value.toLong().toString()
            return String.format(java.util.Locale.US, "%.14g", value).let { s ->
                if (s.contains('e')) s.replace(Regex("\\.?0+e"), "e") else s.trimEnd('0').trimEnd('.')
            }
        }
    }
}

class LuaString internal constructor(val value: String) : LuaValue() {
    private val number: Double? by lazy { parseNumber(value) }
    override fun isstring() = true
    override fun isnumber() = number != null
    override fun todouble() = number ?: 0.0
    override fun tojstring() = value
    override fun typename() = "string"
    override fun equals(other: Any?) = other is LuaString && other.value == value
    override fun hashCode() = value.hashCode()

    private companion object {
        fun parseNumber(text: String): Double? {
            val t = text.trim()
            if (t.isEmpty()) return null
            val negative = t.startsWith("-")
            val body = t.removePrefix("-").removePrefix("+")
            if (body.startsWith("0x") || body.startsWith("0X")) {
                return body.substring(2).toLongOrNull(16)?.toDouble()?.let { if (negative) -it else it }
            }
            if (body.any { it.isLetter() && it != 'e' && it != 'E' }) return null
            return t.toDoubleOrNull()
        }
    }
}

/** A Lua function seen from Kotlin. It can't be called from here and is dropped when written back. */
object LuaFunctionRef : LuaValue() {
    override fun isfunction() = true
    override fun tojstring() = "function"
    override fun typename() = "function"
}

/** A Kotlin function exposed to Lua. Lua sees a plain function; a method call's self is dropped. */
abstract class VarArgFunction : LuaValue() {
    abstract fun invoke(args: Varargs): Varargs?
    override fun isfunction() = true
    override fun tojstring() = "function"
    override fun typename() = "function"
}

open class LuaTable : LuaValue() {
    private val map = LinkedHashMap<LuaValue, LuaValue>()
    private var keys: ArrayList<LuaValue>? = null

    override fun istable() = true
    override fun typename() = "table"
    override fun tojstring() = "table"

    override fun get(key: LuaValue): LuaValue = map[normalize(key)] ?: NIL

    override fun set(key: LuaValue, value: LuaValue?) {
        val k = normalize(key)
        if (k.isnil()) throw LuaError("table index is nil")
        if (value == null || value.isnil()) {
            if (map.remove(k) != null) keys = null
        } else {
            if (map.put(k, value) == null) keys = null
        }
    }

    override fun length(): Int {
        var n = 0
        while (map.containsKey(LuaNumber((n + 1).toDouble()))) n++
        return n
    }

    override fun next(key: LuaValue): Varargs {
        val order = keys ?: ArrayList(map.keys).also { keys = it }
        val index = when {
            key.isnil() -> 0
            cursor < order.size && order[cursor] == key -> cursor + 1
            else -> order.indexOf(normalize(key)) + 1
        }
        if (index <= 0 && !key.isnil()) return NIL
        for (i in index until order.size) {
            val k = order[i]
            val v = map[k] ?: continue
            cursor = i
            return Varargs(listOf(k, v))
        }
        return NIL
    }

    private var cursor = 0

    internal fun entries(): Set<Map.Entry<LuaValue, LuaValue>> = map.entries

    private fun normalize(key: LuaValue): LuaValue = key
}

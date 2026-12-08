package ohi.andre.consolelauncher.managers.lua.vm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LuaVmTest {
    private fun fn(body: (Varargs) -> LuaValue?) = object : VarArgFunction() {
        override fun invoke(args: Varargs): Varargs? = body(args)
    }

    @Test fun sandboxHidesUnsafeGlobals() {
        LuaVm().use { vm ->
            vm.run(
                """
                local names = {}
                for _, k in ipairs({"io","os","package","require","debug","load","loadfile","dofile",
                    "collectgarbage","coroutine","java","luajava"}) do
                  if _G[k] ~= nil then names[#names + 1] = k end
                end
                leaked = table.concat(names, ",")
                dump = tostring(string.dump)
                """.trimIndent(), "probe"
            )
            assertEquals("", vm.getGlobal("leaked").tojstring())
            assertEquals("nil", vm.getGlobal("dump").tojstring())
        }
    }

    @Test fun hostFunctionsTakeDotAndColonCalls() {
        LuaVm().use { vm ->
            val api = LuaTable()
            api.set("join", fn { args -> LuaValue.valueOf((1..args.narg()).joinToString("|") { args.arg(it).tojstring() }) })
            vm.setGlobal("api", api)
            vm.run("a = api.join('x', 2, 2.5) b = api:join('y') c = api.join()", "calls")
            assertEquals("x|2|2.5", vm.getGlobal("a").tojstring())
            assertEquals("y", vm.getGlobal("b").tojstring())
            assertEquals("", vm.getGlobal("c").tojstring())
        }
    }

    @Test fun tablesCrossBothWaysWithCycles() {
        LuaVm().use { vm ->
            var seen: LuaValue = LuaValue.NIL
            val api = LuaTable()
            api.set("take", fn { args -> seen = args.arg1(); LuaValue.NIL })
            api.set("give", fn {
                LuaTable().apply {
                    set(1, LuaValue.valueOf("one"))
                    set("n", LuaValue.valueOf(3.0))
                    set("half", LuaValue.valueOf(0.5))
                    set("nested", LuaTable().apply { set("ok", LuaValue.TRUE) })
                }
            })
            vm.setGlobal("api", api)
            vm.run(
                """
                local t = { 10, 20, name = "n", f = function() end }
                t.self = t
                api.take(t)
                local g = api.give()
                out = g[1] .. " " .. tostring(g.n) .. " " .. tostring(g.half) .. " " .. tostring(g.nested.ok) .. " " .. math.type(g.n)
                """.trimIndent(), "tables"
            )
            assertEquals("one 3 0.5 true integer", vm.getGlobal("out").tojstring())
            assertTrue(seen.istable())
            assertEquals(2, seen.length())
            assertEquals("n", seen.get("name").tojstring())
            assertTrue(seen.get("f").isfunction())
            assertTrue(seen.get("self") === seen)
        }
    }

    @Test fun hostErrorsCarryTheScriptLine() {
        LuaVm().use { vm ->
            val api = LuaTable()
            api.set("deny", fn { throw LuaError("Permission required") })
            vm.setGlobal("api", api)
            try {
                vm.run("local x = 1\napi.deny()", "mod")
                fail()
            } catch (e: LuaError) {
                assertEquals("mod:2: Permission required", e.message)
            }
            vm.run("ok, msg = pcall(api.deny)", "mod")
            assertFalse(vm.getGlobal("ok").toboolean())
        }
    }

    @Test fun runawayScriptIsStopped() {
        var calls = 0
        LuaVm { if (++calls > 5) throw LuaError("timeout") }.use { vm ->
            try {
                vm.run("while true do end", "loop")
                fail()
            } catch (e: LuaError) {
                assertEquals("timeout", e.message)
            }
            vm.run("x = 1", "after")
            assertEquals("1", vm.getGlobal("x").tojstring())
        }
    }

    @Test fun memoryCapStopsHoarding() {
        LuaVm().use { vm ->
            try {
                vm.run("local t = {} for i = 1, 1e8 do t[i] = string.rep('x', 64) .. i end", "hog")
                fail()
            } catch (e: LuaError) {
                assertTrue(e.message!!.contains("memory limit"))
            }
        }
    }

    @Test fun liveGlobalTableReadsAndWritesLua() {
        LuaVm().use { vm ->
            vm.setGlobal("prefs", LuaTable().apply { set("count", LuaValue.valueOf(2)) })
            val prefs = vm.globalTable("prefs")
            prefs.set("flag", LuaValue.TRUE)
            prefs.set("hello", fn { LuaValue.valueOf("hi") })
            vm.run("prefs.count = prefs.count + 1 said = prefs.hello() said2 = prefs:hello()", "live")
            assertEquals(3, prefs.get("count").toint())
            assertTrue(prefs.get("flag").toboolean())
            assertEquals("hi", vm.getGlobal("said2").tojstring())
            val keys = mutableListOf<String>()
            var key: LuaValue = LuaValue.NIL
            while (true) {
                val next = prefs.next(key)
                key = next.arg1()
                if (key.isnil()) break
                keys += key.tojstring()
            }
            assertEquals(setOf("count", "flag", "hello"), keys.toSet())
        }
    }

    @Test fun callsGlobalsWithArguments() {
        LuaVm().use { vm ->
            vm.run("function on_click(i, t) got = i .. ':' .. t.k end", "cb")
            assertTrue(vm.call("on_click", arrayOf(LuaValue.valueOf(3), LuaTable().apply { set("k", "v") })))
            assertFalse(vm.call("missing", arrayOf()))
            assertEquals("3:v", vm.getGlobal("got").tojstring())
        }
    }

    @Test fun numbersPrintLikeBefore() {
        assertEquals("3", LuaValue.valueOf(3.0).tojstring())
        assertEquals("0.5", LuaValue.valueOf(0.5).tojstring())
        assertEquals("1e+20", LuaValue.valueOf(1e20).tojstring())
        assertTrue(LuaValue.valueOf("12").isnumber())
        assertFalse(LuaValue.valueOf("abc").isnumber())
    }
}

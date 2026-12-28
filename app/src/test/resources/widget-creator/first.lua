-- name = "First"
-- type = "module"
-- retui = "1"
-- size = "2x2"
-- bare = "true"
-- permissions = "active-tick"
-- Made with the widget creator: widget creator first
-- Saving changes to this script by hand makes it a code widget the creator no longer opens.

local W, H = 64, 64
local DAYS = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"}
local WEEKDAYS = {"SUNDAY", "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY"}
local MONTHS = {"JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"}
local cache = {}
local draw
local function two(n) return string.format("%02d", n) end
local function h12(t) local h = t.hour % 12; if h == 0 then h = 12 end return h .. ":" .. two(t.min) .. (t.hour < 12 and " AM" or " PM") end
local function bat() if not cache.bat then cache.bat = system:battery_info() or {} end return cache.bat end

function draw()
  cache = {}
  local t = os.date("*t")
  local ops = {}
  ops[#ops + 1] = {"text", 4, 20, string.upper(DAYS[t.wday] .. " " .. two(t.day) .. " " .. MONTHS[t.month]), "fg", size = 2, align = "left"}
  ops[#ops + 1] = {"arc", 32, 32, 14, (bat().percent or 0) / 100, "accent", "dim", thick = 3}
  ui:set_tick(5)
  ui:layout({type = "canvas", w = W, h = H, draw = ops})
end

function on_load() draw() end
function on_resume() draw() end
function on_tick() draw() end

--[==[widget-creator
{"name":"First","layers":[{"size":2,"ink":"fg","name":"text 1","x":4,"y":20,"text":"HELLO","type":"text","align":"left","value":"date.short"},{"ink":"accent","w":28,"name":"ring 1","x":18,"y":18,"back":"dim","type":"ring","value":"battery.pct","thick":3}],"rows":2,"cols":2}
]==]

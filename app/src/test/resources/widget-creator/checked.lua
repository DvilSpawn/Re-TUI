-- name = "Checked"
-- type = "module"
-- retui = "1"
-- size = "4x2"
-- permissions = "active-tick"
-- Made with the widget creator: widget creator checked
-- Saving changes to this script by hand makes it a code widget the creator no longer opens.

local W, H = 256, 128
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
  ops[#ops + 1] = {"text", 8, 58, string.upper(two(t.hour) .. ":" .. two(t.min)), "fg", size = 4, align = "left"}
  ops[#ops + 1] = {"arc", 128, 64, 28, (bat().percent or 0) / 100, "accent", "dim", thick = 6}
  ui:set_tick(5)
  ui:layout({type = "canvas", w = W, h = H, draw = ops})
end

function on_load() draw() end
function on_resume() draw() end
function on_tick() draw() end

--[==[widget-creator
{"v":2,"name":"Checked","layers":[{"size":4,"ink":"fg","name":"text 1","x":8,"y":58,"text":"HELLO","type":"text","align":"left","value":"time.hm"},{"ink":"accent","w":56,"name":"ring 1","x":100,"y":36,"back":"dim","type":"ring","value":"battery.pct","thick":6}],"rows":2,"cols":4,"pill":true}
]==]
-- Creator check: 3e8dbcff76d177c9

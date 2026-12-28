-- name = "My [old] \"card\""
-- type = "module"
-- retui = "1"
-- size = "4x2"
-- permissions = "network, location, media, active-tick"
-- Made with the widget creator: widget creator my_old_card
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
local function song() if not cache.song then cache.song = music:now() or {} end return cache.song end
local asking = false
local SKY = {[0] = "CLEAR", [1] = "FAIR", [2] = "PART CLOUD", [3] = "CLOUDY", [45] = "FOG", [48] = "FOG"}
local function sky(code)
  if code == nil then return "--" end
  if SKY[code] then return SKY[code] end
  if code >= 95 then return "STORM" elseif (code >= 71 and code <= 77) or code == 85 or code == 86 then return "SNOW" end
  return "RAIN"
end
local function wx()
  if ui:preview() then return {t = 18, code = 2} end
  if cache.wx then return cache.wx end
  local d = prefs.wx and json:decode(prefs.wx) or {}
  local age = os.time() - (tonumber(prefs.wx_at or "0") or 0)
  if age > 1800 and not asking then
    local at = system:location()
    if at then
      asking = true
      http:get("https://api.open-meteo.com/v1/forecast?latitude=" .. at.lat .. "&longitude=" .. at.lon ..
        "&current=temperature_2m,weather_code" .. (at.units == "imperial" and "&temperature_unit=fahrenheit" or ""), "wx")
    end
  end
  cache.wx = d
  return d
end
function on_network_result_wx(body, code)
  asking = false
  local f = code == 200 and json:decode(body)
  if f and f.current then
    prefs.wx = json:encode({t = f.current.temperature_2m, code = f.current.weather_code})
    prefs.wx_at = tostring(os.time())
    draw()
  end
end
function on_network_error_wx() asking = false end


function draw()
  cache = {}
  local t = os.date("*t")
  local ops = {}
  ops[#ops + 1] = {"text", 8, 58, string.upper("A]]B %d \\ \"Q\" é"), "fg", size = 4, align = "left"}
  ops[#ops + 1] = {"text", 8, 58, string.upper(two(t.hour) .. ":" .. two(t.min) .. ":" .. two(t.sec)), "#FF102030", size = 4, align = "center"}
  ops[#ops + 1] = {"text", 8, 58, string.upper((wx().t and (math.floor(wx().t + 0.5) .. "°") or "--")), "fg", size = 4, align = "left"}
  ops[#ops + 1] = {"fill", 64, 32, 128, 64, "fg", r = 6, corners = "top"}
  ops[#ops + 1] = {"circle", 128, 64, 20, "fg", fill = true}
  ops[#ops + 1] = {"bar", 8, 108, 240, 8, ((song().duration or 0) > 0 and song().position / song().duration or 0), "fg", "dim"}
  ops[#ops + 1] = {"arc", 128, 64, 28, (bat().percent or 0) / 100, "accent", "dim", thick = 6}
  ops[#ops + 1] = {"line", 8, 64, 247, 65, "dim"}
  ui:set_tick(1)
  ui:layout({type = "canvas", w = W, h = H, draw = ops})
end

function on_load() draw() end
function on_resume() draw() end
function on_tick() draw() end

--[==[widget-creator
{"v":2,"name":"My [old] \"card\"","layers":[{"size":4,"ink":"fg","name":"text 1","x":8,"y":58,"text":"A]]B %d \\ \"Q\" é","type":"text","align":"left","value":"text"},{"size":4,"ink":"#FF102030","name":"text 2","x":8,"y":58,"text":"HELLO","type":"text","align":"center","value":"time.hms"},{"size":4,"ink":"fg","name":"text 3","x":8,"y":58,"text":"HELLO","type":"text","align":"left","value":"weather.temp"},{"r":6,"corners":"top","ink":"fg","w":128,"name":"rect 1","x":64,"h":64,"y":32,"type":"rect","fill":true},{"ink":"fg","w":40,"name":"circle 1","x":108,"y":44,"type":"circle","fill":true},{"ink":"fg","w":240,"name":"bar 1","x":8,"h":8,"y":108,"back":"dim","type":"bar","value":"music.line"},{"ink":"accent","w":56,"name":"ring 1","x":100,"y":36,"back":"dim","type":"ring","value":"battery.pct","thick":6},{"ink":"dim","w":240,"name":"line 1","x":8,"h":2,"y":64,"type":"line"}],"rows":2,"cols":4,"pill":true}
]==]

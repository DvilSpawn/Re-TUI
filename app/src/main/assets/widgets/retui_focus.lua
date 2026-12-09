-- name = "Focus"
-- type = "module"
-- retui = "1"
-- permissions = "active-tick"
-- option_minutes = "25|15|45|60|5"

local prefs = require "prefs"
local SOFT = "#99e8e8e8"
local W, H = 64, 58

local function minutes() return tonumber(ui:option("minutes")) or 25 end
local function today() return os.date("%Y-%m-%d") end
local function sessions() return prefs.day == today() and (tonumber(prefs.count) or 0) or 0 end

local function ring(ops, frac)
  for i = 0, 59 do
    local a = -math.pi / 2 + i / 60 * math.pi * 2
    ops[#ops + 1] = {"fill", math.floor(32 + math.cos(a) * 27 + 0.5) - 1, math.floor(29 + math.sin(a) * 27 + 0.5) - 1, 2, 2,
      i / 60 < frac and "accent" or "dim"}
  end
end

local function button(text, action) return {text = text, color = "accent", action = action, grow = false, button = true} end
local function pad() return {text = "", grow = true} end

local function draw()
  local left = math.max(0, (tonumber(prefs.ends) or 0) - os.time())
  local total = (tonumber(prefs.length) or minutes()) * 60
  if (tonumber(prefs.ends) or 0) > 0 and left == 0 then
    -- the session ran out since the last draw: count it once
    prefs.ends = 0
    prefs.count = sessions() + 1
    prefs.day = today()
  end
  local ops = {}
  local count = sessions()
  local done = count == 1 and "1 TODAY" or (count .. " TODAY")
  local controls
  if left > 0 then
    ring(ops, left / total)
    ops[#ops + 1] = {"text", 32, 15, "FOCUS", SOFT, align = "center"}
    ops[#ops + 1] = {"text", 32, 24, string.format("%d:%02d", left // 60, left % 60), "fg", align = "center", size = 2}
    ops[#ops + 1] = {"text", 32, 38, done, SOFT, align = "center"}
    controls = {pad(), button("stop", "stop"), button("+5 min", "more"), pad()}
    ui:set_tick(1)
  else
    ring(ops, 0)
    ops[#ops + 1] = {"text", 32, 15, "FOCUS", SOFT, align = "center"}
    ops[#ops + 1] = {"text", 32, 24, minutes() .. ":00", "fg", align = "center", size = 2}
    ops[#ops + 1] = {"text", 32, 38, done, SOFT, align = "center"}
    controls = {pad(), button("start", "start"), pad()}
    ui:set_tick(60)
  end
  ui:layout({type = "column", children = {
    {type = "canvas", w = W, h = H, weight = 1, draw = ops},
    {type = "row", children = controls}}})
end

function on_load() draw() end
function on_resume() draw() end
function on_tick() draw() end

function on_action(value)
  if value == "start" then
    prefs.length = minutes()
    prefs.ends = os.time() + minutes() * 60
  elseif value == "stop" then
    prefs.ends = 0
  elseif value == "more" and (tonumber(prefs.ends) or 0) > 0 then
    prefs.ends = prefs.ends + 300
    prefs.length = (tonumber(prefs.length) or minutes()) + 5
  end
  draw()
end

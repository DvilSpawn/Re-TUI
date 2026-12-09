-- name = "Habits"
-- type = "module"
-- retui = "1"
-- permissions = "active-tick"
-- wide = "week"
-- option_face = "week"
-- option_habits = "text:read,stretch,walk outside,drink water"

local prefs = require "prefs"
local KEEP = 60

-- the date `back` days ago, counted from noon so a clock change never skips a day
local function day(back)
  local t = os.date("*t")
  local noon = os.time({year = t.year, month = t.month, day = t.day, hour = 12})
  return os.date("%Y-%m-%d", noon - back * 86400)
end

local function names()
  local list = {}
  for raw in (ui:option("habits") or ""):gmatch("[^,]+") do
    local name = raw:match("^%s*(.-)%s*$")
    if name ~= "" then list[#list + 1] = name end
  end
  return list
end

-- history: {["2026-12-09"] = {read = true}}, the last KEEP days only
local function history()
  local old, kept = prefs.history or {}, {}
  for back = 0, KEEP - 1 do
    local key = day(back)
    if old[key] then kept[key] = old[key] end
  end
  return kept
end

local function done(h, back, name) local d = h[day(back)]; return d ~= nil and d[name] == true end

local function streak(h, name)
  local back, n = done(h, 0, name) and 0 or 1, 0
  while back < KEEP and done(h, back, name) do n = n + 1; back = back + 1 end
  return n
end

local function draw()
  local h, list = history(), names()
  local count = 0
  for _, name in ipairs(list) do if done(h, 0, name) then count = count + 1 end end
  local rows = {{type = "text", text = string.lower(os.date("%a %d %b")) .. " · " .. count .. " of " .. #list .. " done", color = "soft"}}
  if #list == 0 then
    rows[#rows + 1] = {type = "text", text = "add habits in the tile settings", color = "soft"}
  end
  for _, name in ipairs(list) do
    local week = {}
    for back = 6, 0, -1 do week[#week + 1] = done(h, back, name) and "■" or "·" end
    local s = streak(h, name)
    local today = done(h, 0, name)
    rows[#rows + 1] = {type = "row", action = "toggle:" .. name, children = {
      {text = today and "[x]" or "[ ]", color = today and "accent" or "fg", grow = false},
      {text = name, grow = true},
      {text = table.concat(week), color = "accent", grow = false},
      {text = s > 0 and string.format("%3s", s .. "d") or "   ", color = "soft", grow = false}}}
  end
  if count == 0 and #list > 0 and #list <= 3 then
    rows[#rows + 1] = {type = "text", text = "tap a habit to tick it", color = "soft"}
  end
  rows[#rows + 1] = {type = "spacer"}
  ui:layout({type = "column", children = rows})
end

function on_load() ui:set_tick(60); draw() end
function on_resume() draw() end
function on_tick() draw() end

function on_action(value)
  local name = value:match("^toggle:(.+)$")
  if name then
    local h = history()
    local key = day(0)
    local d = h[key] or {}
    d[name] = not d[name] or nil
    h[key] = d
    prefs.history = h
  end
  draw()
end

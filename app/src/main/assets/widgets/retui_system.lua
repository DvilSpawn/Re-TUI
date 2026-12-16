-- name = "System"
-- type = "module"
-- retui = "1"
-- permissions = "active-tick"
-- wide = "dashboard"
-- option_face = "bars|rings|battery|dashboard"

local LOW = "#ffe0a040"
local SOFT = "#99e8e8e8"

local function frame()
  local s = ui:size()
  local w, h = 64, 64
  if s.cols > s.rows then w = 64 * s.cols // s.rows elseif s.rows > s.cols then h = 64 * s.rows // s.cols end
  return w, h
end

local function gb(bytes)
  local g = bytes / 1073741824
  if g >= 10 then return string.format("%.0f", g) end
  return (string.format("%.1f", g):gsub("%.0$", ""))
end
local function usage(u) return gb(u.used or 0) .. "/" .. gb(u.total or 0) .. "G" end
local function net(s) return s.network.connected and string.upper(s.network.type or "?") or "OFFLINE" end
local function up(s) return "UP " .. (s.uptime // 3600) .. "H" end

local function bars(ops, s, x0, y0)
  local rows = {{"BAT", s.battery.percent or 0}, {"RAM", s.memory.percent or 0}, {"DSK", s.storage.percent or 0}}
  for i, r in ipairs(rows) do
    local y = y0 + 5 + (i - 1) * 12
    local warn = (r[1] == "BAT" and r[2] <= 15 and not s.battery.charging) or (r[1] ~= "BAT" and r[2] >= 90)
    ops[#ops + 1] = {"text", x0 + 4, y, r[1], "fg"}
    ops[#ops + 1] = {"bar", x0 + 18, y, 30, 5, r[2] / 100, warn and LOW or "accent", "dim"}
    ops[#ops + 1] = {"text", x0 + 60, y, tostring(r[2]), "fg", align = "right"}
  end
  ops[#ops + 1] = {"line", x0 + 4, y0 + 43, x0 + 59, y0 + 43, "dim"}
  ops[#ops + 1] = {"text", x0 + 4, y0 + 49, net(s), "accent"}
  ops[#ops + 1] = {"text", x0 + 60, y0 + 49, up(s), SOFT, align = "right"}
  ops[#ops + 1] = {"text", x0 + 4, y0 + 57, s.battery.charging and "CHARGING" or "ON BATTERY", SOFT}
end

local function arc(ops, cx, cy, r, frac, color)
  local n = math.floor(2 * math.pi * r * 1.4 + 0.5)
  for i = 0, n - 1 do
    local f = i / n
    local a = f * math.pi * 2
    local x, y = cx + math.floor(math.sin(a) * r + 0.5), cy - math.floor(math.cos(a) * r + 0.5)
    if f < frac then ops[#ops + 1] = {"fill", x, y, 2, 2, color}
    elseif i % 3 == 0 then ops[#ops + 1] = {"pixel", x, y, "dim"} end
  end
end

local function rings(ops, s, cx, cy)
  local bat = s.battery.percent or 0
  arc(ops, cx - 1, cy - 1, 28, bat / 100, (bat <= 15 and not s.battery.charging) and LOW or "accent")
  arc(ops, cx - 1, cy - 1, 22, (s.memory.percent or 0) / 100, "fg")
  arc(ops, cx - 1, cy - 1, 16, (s.storage.percent or 0) / 100, "#99e8e8e8")
  ops[#ops + 1] = {"text", cx, cy - 7, tostring(bat), "fg", size = 2, align = "center"}
  ops[#ops + 1] = {"text", cx, cy + 5, s.battery.charging and "+ BAT" or "BAT", "accent", align = "center"}
end

local BOLT = {"0011", "0110", "1111", "0110", "1100"}

local function battery(ops, s, cx, cy)
  local x0, y0 = cx - 32, cy - 32
  local bat = s.battery.percent or 0
  ops[#ops + 1] = {"rect", x0 + 6, y0 + 12, 48, 26, "fg"}
  ops[#ops + 1] = {"fill", x0 + 54, y0 + 20, 3, 10, "fg"}
  ops[#ops + 1] = {"fill", x0 + 8, y0 + 14, math.floor(44 * bat / 100 + 0.5), 22,
    (bat <= 15 and not s.battery.charging) and LOW or "accent", dither = 0.55}
  ops[#ops + 1] = {"text", x0 + 30, y0 + 19, bat .. "%", "fg", size = 2, align = "center"}
  if s.battery.charging then
    for y, row in ipairs(BOLT) do
      for x = 1, 4 do
        if row:sub(x, x) == "1" then ops[#ops + 1] = {"fill", x0 + 57 + x, y0 + 1 + y * 2, 1, 2, "accent"} end
      end
    end
  end
  ops[#ops + 1] = {"text", cx, y0 + 46, s.battery.charging and "CHARGING" or "DISCHARGING", "fg", align = "center"}
  ops[#ops + 1] = {"text", cx, y0 + 55, string.format("%dC %.1fV", math.floor((s.battery.temp or 0) + 0.5), s.battery.volt or 0),
    SOFT, align = "center"}
end

local function dashboard(ops, s, w)
  local bat = s.battery.percent or 0
  ops[#ops + 1] = {"text", 4, 4, tostring(bat), "fg", size = 5}
  if bat < 100 then
    ops[#ops + 1] = {"text", 44, 4, "%", "accent", size = 2}
    if s.battery.charging then ops[#ops + 1] = {"text", 44, 18, "+", "accent", size = 2} end
  end
  ops[#ops + 1] = {"bar", 4, 32, 56, 4, bat / 100, (bat <= 15 and not s.battery.charging) and LOW or "accent", "dim"}
  ops[#ops + 1] = {"text", 4, 42, s.battery.charging and "CHARGING" or "ON BATTERY", SOFT}
  ops[#ops + 1] = {"line", 66, 4, 66, 59, "dim"}
  local right = w - 4
  for i, r in ipairs({{"RAM", s.memory}, {"DSK", s.storage}}) do
    local y = 4 + (i - 1) * 20
    ops[#ops + 1] = {"text", 72, y, r[1], "fg"}
    ops[#ops + 1] = {"text", right, y, usage(r[2]), SOFT, align = "right"}
    ops[#ops + 1] = {"bar", 72, y + 8, right - 72, 4, (r[2].percent or 0) / 100, (r[2].percent or 0) >= 90 and LOW or "fg", "dim"}
  end
  ops[#ops + 1] = {"text", 72, 46, net(s), "accent"}
  ops[#ops + 1] = {"text", right, 46, up(s), SOFT, align = "right"}
  ops[#ops + 1] = {"text", 4, 55, os.date("%H:%M"), SOFT}
end

local function draw()
  local w, h = frame()
  local s = system.snapshot()
  local face = ui:option("face")
  local ops = {}
  local cx, cy = w // 2, h // 2
  if face == "rings" then rings(ops, s, cx, cy)
  elseif face == "battery" then battery(ops, s, cx, cy)
  elseif face == "dashboard" and w >= 128 then dashboard(ops, s, w)
  else bars(ops, s, cx - 32, cy - 32) end
  ui:layout({type = "canvas", w = w, h = h, draw = ops})
end

function on_load() ui:set_tick(5); draw() end
function on_resume() draw() end
function on_tick() draw() end

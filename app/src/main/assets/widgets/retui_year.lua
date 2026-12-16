-- name = "Year"
-- type = "module"
-- retui = "1"
-- permissions = "active-tick"
-- option_face = "dots|bars"

local SOFT = "#99e8e8e8"

local function frame()
  local s = ui:size()
  local w, h = 64, 64
  if s.cols > s.rows then w = 64 * s.cols // s.rows elseif s.rows > s.cols then h = 64 * s.rows // s.cols end
  return w, h
end

local function leap(y) return y % 4 == 0 and (y % 100 ~= 0 or y % 400 == 0) end

local function now()
  local t = os.date("*t")
  local days = {31, leap(t.year) and 29 or 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31}
  local total = leap(t.year) and 366 or 365
  local dayf = (t.hour * 3600 + t.min * 60 + t.sec) / 86400
  return t, days, total, dayf
end

-- one dot per day of the year: past days lit, today in accent
local function dots(ops, x0, y0)
  local t, _, total, dayf = now()
  local today = t.yday - 1
  ops[#ops + 1] = {"text", x0 + 1, y0 + 1, tostring(t.year), "accent"}
  ops[#ops + 1] = {"text", x0 + 63, y0 + 1, math.floor((today + dayf) / total * 100) .. "%", SOFT, align = "right"}
  for d = 0, total - 1 do
    local c, r = d % 21, d // 21
    ops[#ops + 1] = {"fill", x0 + 1 + c * 3, y0 + 9 + r * 3, 2, 2, d == today and "accent" or (d < today and "fg" or "dim")}
  end
end

-- day, week, month and year as bars, like the System bars face
local function bars(ops, x0, y0)
  local t, days, total, dayf = now()
  local rows = {
    {"DAY", dayf},
    {"WEEK", ((t.wday + 5) % 7 + dayf) / 7},
    {"MONTH", (t.day - 1 + dayf) / days[t.month]},
    {"YEAR", (t.yday - 1 + dayf) / total}}
  for i, r in ipairs(rows) do
    local y = y0 + 3 + (i - 1) * 15
    ops[#ops + 1] = {"text", x0 + 2, y, r[1], i == 4 and "accent" or SOFT}
    ops[#ops + 1] = {"text", x0 + 62, y, math.floor(r[2] * 100) .. "%", "fg", align = "right"}
    ops[#ops + 1] = {"bar", x0 + 2, y + 7, 60, 3, r[2], i == 4 and "accent" or "fg", "dim"}
  end
end

local function draw()
  local w, h = frame()
  local ops = {}
  local x0, y0 = w // 2 - 32, h // 2 - 32
  if ui:option("face") == "bars" then bars(ops, x0, y0) else dots(ops, x0, y0) end
  ui:layout({type = "canvas", w = w, h = h, draw = ops})
end

function on_load() ui:set_tick(60); draw() end
function on_resume() draw() end
function on_tick() draw() end

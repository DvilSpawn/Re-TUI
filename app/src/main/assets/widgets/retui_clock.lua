-- name = "Clock"
-- type = "module"
-- retui = "1"
-- permissions = "active-tick"
-- wide = "world"
-- option_face = "digits|analog|words|binary|world"
-- option_hours = "24h|12h"
-- option_cities = "text:America/New_York,Asia/Tokyo"

local SOFT = "#99e8e8e8"
local DAYS = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"}
local MONTHS = {"JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"}

-- The drawing frame: 64 cells on the short side, longer along the tile's long side.
local function frame()
  local s = ui:size()
  local w, h = 64, 64
  if s.cols > s.rows then w = 64 * s.cols // s.rows elseif s.rows > s.cols then h = 64 * s.rows // s.cols end
  return w, h
end

local function two(n) return string.format("%02d", n) end

local function hm(hour, min)
  if ui:option("hours") == "12h" then hour = hour % 12; if hour == 0 then hour = 12 end end
  return two(hour) .. ":" .. two(min)
end

local function digits(ops, t, cx, cy)
  ops[#ops + 1] = {"text", cx, cy - 20, hm(t.hour, t.min), "fg", size = 3, align = "center"}
  ops[#ops + 1] = {"text", cx, cy + 2, DAYS[t.wday] .. " " .. two(t.day) .. " " .. MONTHS[t.month], "accent", align = "center"}
  ops[#ops + 1] = {"bar", cx - 28, cy + 20, 56, 3, t.sec / 60, "fg", "dim"}
  if ui:option("hours") == "12h" then ops[#ops + 1] = {"text", cx - 28, cy + 25, t.hour < 12 and "AM" or "PM", SOFT} end
  ops[#ops + 1] = {"text", cx + 28, cy + 25, two(t.sec), SOFT, align = "right"}
end

local function analog(ops, t, cx, cy)
  cy = cy - 3
  ops[#ops + 1] = {"circle", cx, cy, 27, "dim"}
  for i = 0, 11 do
    local a = i / 12 * math.pi * 2
    local x, y = cx + math.floor(math.sin(a) * 24 + 0.5), cy - math.floor(math.cos(a) * 24 + 0.5)
    if i % 3 == 0 then ops[#ops + 1] = {"fill", x - 1, y - 1, 2, 2, "accent"} else ops[#ops + 1] = {"pixel", x, y, "fg"} end
  end
  local m = t.min + t.sec / 60
  local h = t.hour % 12 + m / 60
  local function hand(v, len)
    local a = v * math.pi * 2
    ops[#ops + 1] = {"line", cx, cy, cx + math.floor(math.sin(a) * len + 0.5), cy - math.floor(math.cos(a) * len + 0.5), "fg"}
  end
  hand(h / 12, 13); hand(m / 60, 20)
  local sa = t.sec / 60 * math.pi * 2
  ops[#ops + 1] = {"pixel", cx + math.floor(math.sin(sa) * 22 + 0.5), cy - math.floor(math.cos(sa) * 22 + 0.5), "accent"}
  ops[#ops + 1] = {"pixel", cx, cy, "accent"}
  ops[#ops + 1] = {"text", cx, cy + 30, two(t.day) .. " " .. MONTHS[t.month], SOFT, align = "center"}
end

local GRID = {"ITRISUHALFXW", "TENQUARTERZB", "TWENTYFIVEXA", "XPASTYTOLMNE", "ONETWOTHREEK",
  "FOURFIVESIXJ", "SEVENEIGHTQD", "NINETENVGRSU", "ELEVENTWELVE", "WOCLOCKZPMHY"}
local WORDS = {IT = {0, 0, 2}, IS = {0, 3, 2}, HALF = {0, 6, 4}, TEN_M = {1, 0, 3}, QUARTER = {1, 3, 7},
  TWENTY = {2, 0, 6}, FIVE_M = {2, 6, 4}, PAST = {3, 1, 4}, TO = {3, 6, 2}, OCLOCK = {9, 1, 6},
  H1 = {4, 0, 3}, H2 = {4, 3, 3}, H3 = {4, 6, 5}, H4 = {5, 0, 4}, H5 = {5, 4, 4}, H6 = {5, 8, 3},
  H7 = {6, 0, 5}, H8 = {6, 5, 5}, H9 = {7, 0, 4}, H10 = {7, 4, 3}, H11 = {8, 0, 6}, H12 = {8, 6, 6}}
local MINUTE_WORDS = {[0] = {}, [5] = {"FIVE_M"}, [10] = {"TEN_M"}, [15] = {"QUARTER"}, [20] = {"TWENTY"},
  [25] = {"TWENTY", "FIVE_M"}, [30] = {"HALF"}}

local function words(ops, t, cx, cy)
  local m = t.min // 5 * 5
  local h = t.hour
  local lit = {"IT", "IS"}
  local function add(list) for _, w in ipairs(list) do lit[#lit + 1] = w end end
  if m == 0 then lit[#lit + 1] = "OCLOCK"
  elseif m <= 30 then add(MINUTE_WORDS[m]); lit[#lit + 1] = "PAST"
  else add(MINUTE_WORDS[60 - m]); lit[#lit + 1] = "TO"; h = h + 1 end
  local h12 = h % 12; if h12 == 0 then h12 = 12 end
  lit[#lit + 1] = "H" .. h12
  local on = {}
  for _, w in ipairs(lit) do local r, c, l = WORDS[w][1], WORDS[w][2], WORDS[w][3]; for i = 0, l - 1 do on[r * 12 + c + i] = true end end
  for r, row in ipairs(GRID) do
    for c = 1, #row do
      ops[#ops + 1] = {"text", cx - 29 + (c - 1) * 5, cy - 29 + (r - 1) * 6, row:sub(c, c),
        on[(r - 1) * 12 + c - 1] and "accent" or "#33e8e8e8"}
    end
  end
end

local function binary(ops, t, cx, cy)
  local s = two(t.hour) .. two(t.min) .. two(t.sec)
  local left = cx - 32
  for i = 1, 6 do
    local d = tonumber(s:sub(i, i))
    local x = left + 5 + (i - 1) * 9 + (i - 1) // 2 * 3
    for b = 0, 3 do
      local y = cy + 8 - b * 9
      if (d >> b) & 1 == 1 then ops[#ops + 1] = {"fill", x, y, 6, 6, i > 4 and "fg" or "accent"}
      else ops[#ops + 1] = {"rect", x, y, 6, 6, "dim"} end
    end
    ops[#ops + 1] = {"text", x + 1, cy + 20, s:sub(i, i), SOFT}
  end
  ops[#ops + 1] = {"text", left + 11, cy - 32, "H", SOFT}
  ops[#ops + 1] = {"text", left + 32, cy - 32, "M", SOFT}
  ops[#ops + 1] = {"text", left + 53, cy - 32, "S", SOFT}
end

local CODES = {New_York = "NYC", Los_Angeles = "LAX", London = "LON", Paris = "PAR", Tokyo = "TYO", Berlin = "BER",
  Sydney = "SYD", Kolkata = "DEL", Shanghai = "SHA", Hong_Kong = "HKG", Singapore = "SIN", Dubai = "DXB",
  Chicago = "CHI", Sao_Paulo = "SAO", Moscow = "MOW", Madrid = "MAD", Rome = "ROM", Seoul = "SEL"}

local function code(zone)
  local city = zone:match("([^/]+)$") or zone
  return CODES[city] or city:sub(1, 3):upper()
end

local function world(ops, w, h)
  local rows = {{"HERE", system.zone_time("")}}
  for zone in (ui:option("cities") or ""):gmatch("[^,%s]+") do
    if #rows < 3 then
      local z = system.zone_time(zone)
      rows[#rows + 1] = {z.valid and code(zone) or "?", z}
    end
  end
  local wide = w >= 128
  local size = wide and 2 or 1
  local pitch = (h - 4) // 3
  for i, row in ipairs(rows) do
    local z = row[2]
    local y = 2 + (i - 1) * pitch + (wide and 0 or 4)
    ops[#ops + 1] = {"text", 4, y, row[1], i == 1 and "accent" or "fg", size = size}
    ops[#ops + 1] = {"text", w - 4, y, hm(z.hour, z.min), "fg", size = size, align = "right"}
    local sy = y + 5 * size + 3
    local span = w - 8
    for x = 0, span - 1 do
      local hh = x / span * 24
      ops[#ops + 1] = {"pixel", 4 + x, sy, (hh >= 7 and hh < 19) and "#66e8e8e8" or "dim"}
    end
    ops[#ops + 1] = {"fill", 4 + math.floor((z.hour + z.min / 60) / 24 * span) - 1, sy - 1, 2, 3, "accent"}
  end
end

local function draw()
  local w, h = frame()
  local t = os.date("*t")
  local face = ui:option("face")
  local ops = {}
  local cx, cy = w // 2, h // 2
  if face == "analog" then analog(ops, t, cx, cy)
  elseif face == "words" then words(ops, t, cx, cy)
  elseif face == "binary" then binary(ops, t, cx, cy)
  elseif face == "world" then world(ops, w, h)
  else digits(ops, t, cx, cy) end
  ui:set_tick((face == "words" or face == "world") and 10 or 1)
  ui:layout({type = "canvas", w = w, h = h, draw = ops})
end

function on_load() draw() end
function on_resume() draw() end
function on_tick() draw() end

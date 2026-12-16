-- name = "Weather"
-- type = "module"
-- retui = "1"
-- permissions = "network, location, active-tick"
-- option_face = "now|hours|week"
-- option_place = "text:here"

-- The forecast from open-meteo (no key needed) for the launcher's weather location, or a place typed in.
-- It asks again every half hour and keeps the last answer, so a phone offline still shows something.
local SOFT = "#99e8e8e8"
local DAYS = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"}
local SAMPLE = {place = "LISBON", units = "metric", now = {t = 18, code = 2, day = 1, wind = 14, hum = 62},
  hours = {16, 17, 18, 18, 19, 18, 17, 16, 15, 14, 14, 13, 13}, hour_codes = {2, 2, 1, 1, 0, 0, 0, 1, 2, 3, 3, 61, 61}, start = 14,
  days = {{2, 19, 12}, {61, 16, 11}, {63, 15, 10}, {3, 17, 11}, {1, 20, 12}, {0, 21, 13}, {2, 19, 12}}, wday = 4}

local function frame()
  local s = ui:size()
  local w, h = 64, 64
  if s.cols > s.rows then w = 64 * s.cols // s.rows elseif s.rows > s.cols then h = 64 * s.rows // s.cols end
  return w, h
end

-- open-meteo's WMO codes, down to the seven things worth drawing
local function kind(code)
  code = code or 0
  if code == 0 then return "sun" elseif code <= 2 then return "part" elseif code == 3 then return "cloud"
  elseif code == 45 or code == 48 then return "fog" elseif code >= 95 then return "storm"
  elseif (code >= 71 and code <= 77) or code == 85 or code == 86 then return "snow" else return "rain" end
end
local WORDS = {sun = "CLEAR", part = "PART CLOUD", cloud = "CLOUDY", fog = "FOG", rain = "RAIN", snow = "SNOW", storm = "STORM"}

local function cloud(ops, x, y, s, color)
  ops[#ops + 1] = {"fill", x + 2 * s, y + 2 * s, 9 * s, 4 * s, color}
  ops[#ops + 1] = {"circle", x + 5 * s, y + 2 * s, 2 * s, color, fill = true}
  ops[#ops + 1] = {"circle", x + 8 * s, y + 2 * s, 3 * s, color, fill = true}
end

-- a weather picture 12×10 cells at scale s, its corner at (x, y)
local function icon(ops, k, x, y, s, night)
  if k == "sun" or k == "part" then
    local cx, cy = x + (k == "part" and 4 or 6) * s, y + (k == "part" and 3 or 5) * s
    if night then
      ops[#ops + 1] = {"circle", cx, cy, 3 * s, "#ffefe6c8", fill = true}
      ops[#ops + 1] = {"circle", cx + 2 * s, cy - s, 3 * s, "bg", fill = true}
    else
      ops[#ops + 1] = {"circle", cx, cy, 3 * s, "accent", fill = true}
      for i = 0, 7 do
        local a = i / 8 * math.pi * 2
        ops[#ops + 1] = {"pixel", cx + math.floor(math.cos(a) * 5 * s + 0.5), cy + math.floor(math.sin(a) * 5 * s + 0.5), "accent"}
      end
    end
    if k == "part" then cloud(ops, x + s, y + 3 * s, s, "fg") end
    return
  end
  if k == "fog" then
    for i = 0, 3 do ops[#ops + 1] = {"line", x + (i % 2) * 2 * s, y + (2 + i * 2) * s, x + (10 + (i % 2) * 2) * s, y + (2 + i * 2) * s, "dim"} end
    return
  end
  cloud(ops, x, y, s, k == "cloud" and "fg" or "dim")
  if k == "rain" then
    for i = 0, 2 do ops[#ops + 1] = {"line", x + (4 + i * 3) * s, y + 7 * s, x + (3 + i * 3) * s, y + 9 * s, "accent"} end
  elseif k == "snow" then
    for i = 0, 2 do ops[#ops + 1] = {"fill", x + (3 + i * 3) * s, y + (7 + i % 2) * s, s, s, "fg"} end
  elseif k == "storm" then
    ops[#ops + 1] = {"line", x + 7 * s, y + 6 * s, x + 5 * s, y + 8 * s, "accent"}
    ops[#ops + 1] = {"line", x + 5 * s, y + 8 * s, x + 7 * s, y + 8 * s, "accent"}
    ops[#ops + 1] = {"line", x + 7 * s, y + 8 * s, x + 5 * s, y + 10 * s, "accent"}
  end
end

local function deg(v) return string.format("%d°", math.floor(v + 0.5)) end

local function now_face(ops, d, w, h)
  local n = d.now
  ops[#ops + 1] = {"text", 3, 3, d.place:upper():sub(1, (w - 6) // 4), SOFT}
  icon(ops, kind(n.code), 2, h // 2 - 14, 2, n.day == 0)
  -- the big temperature steps down a size when it would run into the picture (three digits, a minus sign)
  local t = deg(n.t)
  local big = (utf8.len(t) * 4 - 1) * 3 <= w - 30
  ops[#ops + 1] = {"text", w - 4, h // 2 - (big and 12 or 8), t, "fg", size = big and 3 or 2, align = "right"}
  ops[#ops + 1] = {"text", w - 4, h // 2 + 6, WORDS[kind(n.code)], "accent", align = "right"}
  local today = d.days[1]
  if today then ops[#ops + 1] = {"text", 3, h - 8, deg(today[2]) .. " / " .. deg(today[3]), "fg"} end
  if w >= 100 then ops[#ops + 1] = {"text", w - 4, h - 8, "WIND " .. math.floor(n.wind + 0.5) .. "  HUM " .. n.hum .. "%", SOFT, align = "right"} end
end

local function hours_face(ops, d, w, h)
  local temps = d.hours
  local lo, hi = math.huge, -math.huge
  for _, t in ipairs(temps) do lo = math.min(lo, t); hi = math.max(hi, t) end
  if hi - lo < 4 then hi = lo + 4 end
  local top, bottom, left, right = 14, h - 12, 4, w - 5
  local function px(i) return left + (right - left) * (i - 1) // (#temps - 1) end
  local function py(t) return bottom - math.floor((t - lo) / (hi - lo) * (bottom - top) + 0.5) end
  ops[#ops + 1] = {"text", 3, 3, d.place:upper():sub(1, 8), SOFT}
  ops[#ops + 1] = {"text", w - 4, 3, deg(hi) .. " " .. deg(lo), "fg", align = "right"}
  ops[#ops + 1] = {"line", left, bottom + 1, right, bottom + 1, "dim"}
  for i = 1, #temps - 1 do ops[#ops + 1] = {"line", px(i), py(temps[i]), px(i + 1), py(temps[i + 1]), "accent"} end
  for i = 1, #temps, 3 do
    local wet = kind(d.hour_codes[i]) == "rain" or kind(d.hour_codes[i]) == "storm" or kind(d.hour_codes[i]) == "snow"
    ops[#ops + 1] = {"fill", px(i) - 1, py(temps[i]) - 1, 3, 3, wet and "fg" or "accent"}
    ops[#ops + 1] = {"text", px(i), h - 8, string.format("%02d", (d.start + i - 1) % 24), SOFT, align = i == 1 and nil or "center"}
  end
end

local function week_face(ops, d, w, h)
  local lo, hi = math.huge, -math.huge
  for _, day in ipairs(d.days) do lo = math.min(lo, day[3]); hi = math.max(hi, day[2]) end
  if hi - lo < 1 then hi = lo + 1 end
  local step = math.max(8, (h - 4) // #d.days)
  local barl, barr = 30, w - 22
  for i, day in ipairs(d.days) do
    local y = 3 + (i - 1) * step
    if y + 6 > h then break end
    ops[#ops + 1] = {"text", 3, y, i == 1 and "NOW" or DAYS[(d.wday + i - 2) % 7 + 1], i == 1 and "accent" or "fg"}
    local k = kind(day[1])
    local dot = (k == "sun" or k == "part") and "accent" or (k == "cloud" or k == "fog") and "dim" or "fg"
    ops[#ops + 1] = {"fill", 19, y + 1, 4, 3, dot}
    if k == "rain" or k == "storm" or k == "snow" then ops[#ops + 1] = {"pixel", 20, y + 5, "accent"} end
    local a = barl + math.floor((day[3] - lo) / (hi - lo) * (barr - barl))
    local b = barl + math.floor((day[2] - lo) / (hi - lo) * (barr - barl))
    ops[#ops + 1] = {"line", barl, y + 2, barr, y + 2, "dim"}
    ops[#ops + 1] = {"fill", a, y + 1, math.max(2, b - a), 3, "accent"}
    ops[#ops + 1] = {"text", w - 3, y, deg(day[2]), "fg", align = "right"}
  end
end

local function message(text, hint)
  local w, h = frame()
  local ops = {{"text", w // 2, h // 2 - 6, text, "fg", align = "center"}}
  if hint then ops[#ops + 1] = {"text", w // 2, h // 2 + 3, hint, SOFT, align = "center"} end
  ui:layout({type = "canvas", w = w, h = h, draw = ops})
end

local data

local function draw()
  if not data then return end
  local w, h = frame()
  local ops = {}
  local face = ui:option("face")
  if face == "hours" then hours_face(ops, data, w, h) elseif face == "week" then week_face(ops, data, w, h) else now_face(ops, data, w, h) end
  ui:layout({type = "canvas", w = w, h = h, draw = ops})
end

local function forecast(lat, lon, place, units)
  local unit = units == "imperial" and "&temperature_unit=fahrenheit&wind_speed_unit=mph" or ""
  prefs.place_name = place
  prefs.units = units
  http:get("https://api.open-meteo.com/v1/forecast?latitude=" .. lat .. "&longitude=" .. lon ..
    "&current=temperature_2m,weather_code,is_day,wind_speed_10m,relative_humidity_2m" ..
    "&hourly=temperature_2m,weather_code&forecast_hours=13" ..
    "&daily=weather_code,temperature_2m_max,temperature_2m_min&forecast_days=7&timezone=auto" .. unit, "forecast")
end

local function fetch()
  local typed = ui:option("place") or "here"
  if typed == "" or typed:lower() == "here" then
    local at = system:location()
    if not at then
      if not data then message("NO LOCATION", "SET A PLACE") end
      return
    end
    forecast(at.lat, at.lon, at.place ~= "" and at.place or "HERE", at.units)
  else
    http:get("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" .. typed:gsub(" ", "+"), "place")
  end
end

function on_network_result_place(body, code)
  local found = code == 200 and json:decode(body)
  local r = found and found.results and found.results[1]
  if not r then message("NOT FOUND", (ui:option("place") or ""):upper()); return end
  local at = system:location()
  forecast(r.latitude, r.longitude, r.name, at and at.units or "metric")
end

function on_network_result_forecast(body, code)
  local f = code == 200 and json:decode(body)
  if not f or not f.current then if not data then message("NO FORECAST", "TRY LATER") end return end
  local d = {place = prefs.place_name or "", units = prefs.units or "metric",
    now = {t = f.current.temperature_2m, code = f.current.weather_code, day = f.current.is_day,
      wind = f.current.wind_speed_10m or 0, hum = f.current.relative_humidity_2m or 0},
    hours = f.hourly.temperature_2m, hour_codes = f.hourly.weather_code,
    start = tonumber(f.hourly.time[1]:sub(12, 13)) or 0, days = {}, wday = tonumber(os.date("%w")) + 1}
  for i = 1, #f.daily.time do d.days[i] = {f.daily.weather_code[i], f.daily.temperature_2m_max[i], f.daily.temperature_2m_min[i]} end
  data = d
  prefs.data = json:encode(d)
  prefs.at = tostring(os.time())
  prefs.key = ui:option("place") or ""
  draw()
end

function on_network_error_forecast() if not data then message("OFFLINE", "TRY LATER") end end
on_network_error_place = on_network_error_forecast

local function refresh()
  if ui:preview() then data = SAMPLE; draw(); return end
  if not data and prefs.data and prefs.key == (ui:option("place") or "") then data = json:decode(prefs.data) end
  draw()
  local age = os.time() - (tonumber(prefs.at or "0") or 0)
  if not data or age > 1800 or prefs.key ~= (ui:option("place") or "") then fetch() end
end

function on_load() ui:set_tick(600); if not data and not ui:preview() and not prefs.data then message("WEATHER", "LOADING") end refresh() end
function on_resume() refresh() end
function on_tick() refresh() end
function on_touch(x, y, kind) if kind == "tap" then prefs.at = "0"; refresh() end end

-- name = "Departures"
-- type = "module"
-- retui = "1"
-- permissions = "network, location, active-tick"
-- option_stop = "text:nearest"

-- The next departures from a stop, live where the operator shares it, from Transitous (community-run, worldwide,
-- no key). "nearest" means the stop closest to the launcher's weather location. Refreshes every two minutes.
local SAMPLE = {stop = "Alexanderplatz", list = {{"U2", "Pankow", 2, true}, {"M4", "Hackescher Markt", 4, false},
  {"S5", "Spandau", 6, true}, {"U5", "Hönow", 9, true}, {"200", "Michelangelostr.", 12, false}}}

-- the lines the host says fit, or about five a grid row before it knows
local function lines() local s = ui:size(); return s.lines or s.rows * 5 end

local function utc(s)
  local y, m, d, h, mi, sec = s:match("(%d+)-(%d+)-(%d+)T(%d+):(%d+):?(%d*)")
  if not y then return nil end
  y, m, d = tonumber(y), tonumber(m), tonumber(d)
  if m <= 2 then y = y - 1 end
  local era = y // 400
  local yoe = y - era * 400
  local doy = (153 * ((m + 9) % 12) + 2) // 5 + d - 1
  local doe = yoe * 365 + yoe // 4 - yoe // 100 + doy
  return (era * 146097 + doe - 719468) * 86400 + tonumber(h) * 3600 + tonumber(mi) * 60 + (tonumber(sec) or 0)
end

local function enc(s) return (s:gsub("[^%w%-_%.~]", function(c) return string.format("%%%02X", c:byte()) end)) end

local data

local function say(text)
  ui:layout({type = "column", children = {{type = "text", text = text, color = "soft"}}})
end

local function draw()
  if not data then return end
  local rows = {{type = "text", text = data.stop:lower(), color = "soft", action = "refresh"}}
  local now = os.time()
  for _, d in ipairs(data.list) do
    if #rows >= lines() then break end
    local mins = d[3] or 0
    if d[5] then mins = (d[5] - now) // 60 end
    if mins >= 0 then
      -- a long line name ("Linha de Sintra") becomes its initials ("LS"), so the destination keeps the room
      local line = d[1]
      if utf8.len(line) and utf8.len(line) > 6 then
        local short = line:gsub("%f[%w](%u)%w*", "%1"):gsub("[^%u%d]", "")
        line = short ~= "" and short:sub(1, 4) or line:sub(1, 6)
      end
      local when = mins == 0 and "now" or mins < 60 and (mins .. "'") or (d[5] and os.date("%H:%M", d[5]) or (mins .. "'"))
      rows[#rows + 1] = {type = "row", children = {{text = line, color = "accent"}, {text = d[2], grow = true},
        {text = when, color = d[4] and "fg" or "soft", grow = false}}}
    end
  end
  if #rows == 1 then rows[2] = {type = "text", text = "no departures soon", color = "soft"} end
  ui:layout({type = "column", children = rows})
end

local function departures(id, name)
  prefs.stop_id = id
  prefs.stop_name = name
  http:get("https://api.transitous.org/api/v1/stoptimes?n=" .. math.max(6, lines()) .. "&stopId=" .. enc(id), "times")
end

function on_network_result_find(body, code)
  local d = code == 200 and json:decode(body)
  if type(d) ~= "table" then say("stop search failed"); return end
  for _, p in ipairs(d) do
    if p.type == "STOP" and p.id then
      prefs.stop_for = ui:option("stop")
      departures(p.id, p.name)
      return
    end
  end
  say("no stop found")
end

function on_network_result_times(body, code)
  local d = code == 200 and json:decode(body)
  if not d or not d.stopTimes then say("no departures"); return end
  local list = {}
  for _, t in ipairs(d.stopTimes) do
    if not t.cancelled then
      local at = utc(t.place.departure or t.place.scheduledDeparture or "")
      list[#list + 1] = {t.routeShortName or t.displayName or "", t.headsign or "", 0, t.realTime == true, at}
    end
  end
  data = {stop = (d.place and d.place.name) or prefs.stop_name or "", list = list}
  prefs.data = json:encode(data)
  prefs.at = tostring(os.time())
  draw()
end
function on_network_error_times() if not data then say("offline") end end
on_network_error_find = on_network_error_times

local function fetch()
  local stop = ui:option("stop") or "nearest"
  if prefs.stop_id and prefs.stop_for == stop then departures(prefs.stop_id, prefs.stop_name or ""); return end
  if stop == "" or stop:lower() == "nearest" then
    local at = system:location()
    if not at then say("type a stop in settings"); return end
    http:get("https://api.transitous.org/api/v1/reverse-geocode?type=STOP&place=" .. at.lat .. "," .. at.lon, "find")
  else
    http:get("https://api.transitous.org/api/v1/geocode?type=STOP&text=" .. enc(stop), "find")
  end
end

local function refresh()
  if ui:preview() then data = SAMPLE; draw(); return end
  if not data and prefs.data and prefs.stop_for == ui:option("stop") then data = json:decode(prefs.data) end
  -- saved by an older version, or damaged: start again rather than trip over it
  if data and (type(data.list) ~= "table" or (data.list[1] and type(data.list[1][1]) ~= "string")) then data = nil end
  if prefs.stop_for ~= ui:option("stop") then data = nil end
  draw()
  if not data or os.time() - (tonumber(prefs.at or "0") or 0) > 110 then fetch() end
end

function on_load() ui:set_tick(60); if not ui:preview() then say("loading…") end refresh() end
function on_resume() refresh() end
function on_tick() refresh() end
function on_action(value) if value == "refresh" then prefs.at = "0"; refresh() end end

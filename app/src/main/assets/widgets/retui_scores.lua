-- name = "Scores"
-- type = "module"
-- retui = "1"
-- permissions = "network, active-tick"
-- option_face = "scores|table"
-- option_league = "premier|laliga|bundesliga|seriea|ligue1|mls|champions|nba|nfl|nhl|mlb"

-- This round's results and fixtures, or the league table, from ESPN's public scoreboard (no key needed).
-- Scores refresh every two minutes while a game is on and every half hour otherwise.
local LEAGUES = {premier = "soccer/eng.1", laliga = "soccer/esp.1", bundesliga = "soccer/ger.1", seriea = "soccer/ita.1",
  ligue1 = "soccer/fra.1", mls = "soccer/usa.1", champions = "soccer/uefa.champions", nba = "basketball/nba",
  nfl = "football/nfl", nhl = "hockey/nhl", mlb = "baseball/mlb"}
local SAMPLE = {games = {{"ARS", "2", "CHE", "1", "FT", "post"}, {"LIV", "1", "MCI", "1", "67'", "in"},
  {"TOT", "", "NEW", "", "SAT 15:00", "pre"}, {"AVL", "", "BHA", "", "SUN 14:00", "pre"}},
  table = {{"1", "ARS", "14", "31"}, {"2", "MCI", "14", "29"}, {"3", "LIV", "14", "27"}, {"4", "CHE", "14", "25"}, {"5", "AVL", "14", "24"}}}

-- the lines the host says fit, or about five a grid row before it knows
local function lines() local s = ui:size(); return s.lines or s.rows * 5 end

-- "2026-12-12T15:00Z" as epoch seconds
local function utc(s)
  local y, m, d, h, mi = s:match("(%d+)-(%d+)-(%d+)T(%d+):(%d+)")
  if not y then return nil end
  y, m, d = tonumber(y), tonumber(m), tonumber(d)
  if m <= 2 then y = y - 1 end
  local era = y // 400
  local yoe = y - era * 400
  local doy = (153 * ((m + 9) % 12) + 2) // 5 + d - 1
  local doe = yoe * 365 + yoe // 4 - yoe // 100 + doy
  return (era * 146097 + doe - 719468) * 86400 + tonumber(h) * 3600 + tonumber(mi) * 60
end

local data, live = nil, false

local function draw()
  if not data then return end
  local rows = {}
  local league = ui:option("league")
  if ui:option("face") == "table" then
    rows[1] = {type = "row", children = {{text = "#", color = "soft"}, {text = league:upper(), color = "soft", grow = true},
      {text = data.table[1] and data.table[1][3] == "" and "" or "P", color = "soft", grow = false},
      {text = data.table[1] and data.table[1][3] == "" and "W-L" or "PTS", color = "soft", grow = false}}}
    for _, t in ipairs(data.table) do
      if #rows >= lines() then break end
      rows[#rows + 1] = {type = "row", children = {{text = string.format("%2s", t[1]), color = "accent"}, {text = t[2], grow = true},
        {text = string.format("%3s", t[3]), color = "soft", grow = false}, {text = string.format("%3s", t[4]), grow = false}}}
    end
  else
    for _, g in ipairs(data.games) do
      if #rows >= lines() then break end
      local score = g[6] == "pre" and "v" or (g[2] .. "-" .. g[4])
      rows[#rows + 1] = {type = "row", children = {{text = g[1]}, {text = score, color = g[6] == "in" and "accent" or "fg"},
        {text = g[3], grow = true}, {text = g[5], color = g[6] == "in" and "accent" or "soft", grow = false}}}
    end
    if #rows == 0 then rows[1] = {type = "text", text = "no games this week", color = "soft"} end
  end
  ui:layout({type = "column", children = rows})
end

local function fetch()
  local path = LEAGUES[ui:option("league")] or LEAGUES.premier
  if ui:option("face") == "table" then
    http:get("https://site.api.espn.com/apis/v2/sports/" .. path .. "/standings", "table")
  else
    http:get("https://site.api.espn.com/apis/site/v2/sports/" .. path .. "/scoreboard", "games")
  end
end

local function store()
  prefs.data = json:encode(data)
  prefs.at = tostring(os.time())
  prefs.key = ui:option("face") .. ui:option("league")
  draw()
end

function on_network_result_games(body, code)
  local d = code == 200 and json:decode(body)
  if not d or not d.events then return end
  local games = {}
  live = false
  for _, e in ipairs(d.events) do
    local c = e.competitions and e.competitions[1]
    if c and c.competitors and #c.competitors == 2 then
      local home, away = c.competitors[1], c.competitors[2]
      if home.homeAway == "away" then home, away = away, home end
      local state = e.status.type.state
      local when = e.status.type.shortDetail or ""
      if state == "pre" then
        local at = utc(e.date)
        when = at and os.date("%a %H:%M", at):upper() or when
      elseif state == "post" then when = "FT" else live = true; when = e.status.displayClock or when end
      games[#games + 1] = {home.team.abbreviation, home.score or "", away.team.abbreviation, away.score or "", when, state}
    end
  end
  data = {games = games, table = data and data.table or {}}
  store()
end

function on_network_result_table(body, code)
  local d = code == 200 and json:decode(body)
  if not d then return end
  local groups = d.children or {d}
  local list = {}
  for _, g in ipairs(groups) do
    for _, e in ipairs((g.standings or {}).entries or {}) do
      local s = {}
      for _, stat in ipairs(e.stats or {}) do s[stat.name] = stat.displayValue end
      -- football tables count points; the US leagues rank by win percentage and show the record
      local us = s.overall ~= nil and s.gamesPlayed == nil
      list[#list + 1] = {s.rank or s.playoffSeed or tostring(#list + 1), e.team.abbreviation, us and "" or (s.gamesPlayed or ""),
        us and s.overall or (s.points or ""), tonumber(us and ("0" .. (s.winPercent or "")) or s.points or "0") or 0}
    end
  end
  if #groups > 1 or (list[1] and list[1][3] == "") then table.sort(list, function(a, b) return a[5] > b[5] end) for i, t in ipairs(list) do t[1] = tostring(i) end end
  data = {games = data and data.games or {}, table = list}
  store()
end

local function refresh()
  if ui:preview() then data = SAMPLE; draw(); return end
  local key = ui:option("face") .. ui:option("league")
  if not data and prefs.data and prefs.key == key then data = json:decode(prefs.data) end
  draw()
  local age = os.time() - (tonumber(prefs.at or "0") or 0)
  if prefs.key ~= key or age > (live and 110 or 1800) then fetch() end
end

function on_load()
  ui:set_tick(120)
  if not prefs.data and not ui:preview() then ui:layout({type = "column", children = {{type = "text", text = "loading…", color = "soft"}}}) end
  refresh()
end
function on_resume() refresh() end
function on_tick() refresh() end

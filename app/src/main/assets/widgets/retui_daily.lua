-- name = "Daily"
-- type = "module"
-- retui = "1"
-- permissions = "network, active-tick, intents"
-- option_face = "quote|word"

-- Wikiquote's quote of the day, or Wiktionary's word of the day. One small download a day; tap to read more.
local SAMPLE = {quote = {"The best way out is always through.", "Robert Frost"}, word = {"gelt", "n", "Money; especially, gold coins."}}
local MONTHS = {"January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"}
local ENTITIES = {amp = "&", lt = "<", gt = ">", quot = "\"", apos = "'", nbsp = " "}

local function clean(s)
  s = (s or ""):gsub("<style.-</style>", ""):gsub("<[^>]+>", "")
  s = s:gsub("&#(%d+);", function(n) return utf8.char(tonumber(n)) end):gsub("&(%a+);", function(e) return ENTITIES[e] or "" end)
  return (s:gsub("%s+", " "):gsub("^ ", ""):gsub(" $", ""))
end

-- words laid into lines no longer than `width` characters
local function wrap(text, width)
  local out, line = {}, ""
  for word in text:gmatch("%S+") do
    if line == "" then line = word
    elseif utf8.len(line) + 1 + utf8.len(word) <= width then line = line .. " " .. word
    else out[#out + 1] = line; line = word end
  end
  if line ~= "" then out[#out + 1] = line end
  return out
end

local function today() return os.date("%Y-%m-%d") end
local data

local function draw()
  if not data then return end
  local s = ui:size()
  local width, max = s.chars or s.cols * 9, s.lines or s.rows * 5
  local rows = {}
  local function add(text, color) if #rows < max then rows[#rows + 1] = {type = "text", text = text, color = color, action = "more"} end end
  if ui:option("face") == "word" and data.word then
    add(data.word[1], "accent")
    add(data.word[2], "soft")
    for _, l in ipairs(wrap(data.word[3], width)) do add(l) end
  elseif data.quote then
    local lines = wrap("“" .. data.quote[1] .. "”", width)
    for i, l in ipairs(lines) do
      if #rows == max - 1 and i < #lines then add(l:sub(1, math.max(1, #l - 1)) .. "…"); break end
      add(l)
    end
    add("— " .. data.quote[2], "accent")
  end
  ui:layout({type = "column", children = rows})
end

local function page(face)
  local t = os.date("*t")
  if face == "word" then return "https://en.wiktionary.org/wiki/Wiktionary:Word_of_the_day/" .. t.year .. "/" .. MONTHS[t.month] .. "_" .. t.day end
  return "https://en.wikiquote.org/wiki/Wikiquote:Quote_of_the_day/" .. MONTHS[t.month] .. "_" .. t.day .. ",_" .. t.year
end

local function api(face)
  local url = page(face)
  local host, title = url:match("^(https://[^/]+)/wiki/(.+)$")
  return host .. "/w/api.php?action=parse&prop=text&format=json&formatversion=2&page=" .. title:gsub(",", "%%2C")
end

local function store()
  prefs.data = json:encode(data)
  prefs.day = today()
  draw()
end

local function failed(why)
  if data then return end
  ui:layout({type = "column", children = {{type = "text", text = why, color = "soft"}, {type = "text", text = "tap to try again", color = "accent", action = "retry"}}})
end
function on_network_error_quote() failed("offline") end
on_network_error_word = on_network_error_quote

function on_network_result_quote(body, code)
  local d = code == 200 and json:decode(body)
  local html = d and d.parse and d.parse.text
  if not html then failed("no quote today (" .. code .. ")"); return end
  local text = html:match('padding:4px 10px;">(.-)</td>')
  local who = html:match("<cite[^>]*>(.-)</cite>")
  if not text then return end
  data = data or {}
  data.quote = {clean(text), (clean(who or ""):gsub("^—%s*", ""))}
  store()
end

function on_network_result_word(body, code)
  local d = code == 200 and json:decode(body)
  local html = d and d.parse and d.parse.text
  if not html then failed("no word today (" .. code .. ")"); return end
  local word = html:match('id="WOTD%-rss%-title">(.-)</span>')
  local kind = html:match('id="WOTD%-rss%-title">.-</a></b>%s*<i>(.-)</i>')
  local sense = html:match('id="WOTD%-rss%-description">.-<li>(.-)</li>') or html:match('id="WOTD%-rss%-description">(.-)</div>')
  if not word then return end
  data = data or {}
  data.word = {clean(word), clean(kind or ""), (clean((sense or ""):gsub("<ol>.*", "")):gsub("%b()%s*", ""))}
  store()
end

function refresh()
  if ui:preview() then data = SAMPLE; draw(); return end
  if not data and prefs.data and prefs.day == today() then data = json:decode(prefs.data) end
  if prefs.day ~= today() then data = nil end
  draw()
  local face = ui:option("face") == "word" and "word" or "quote"
  if not data or not data[face] then http:get(api(face), face) end
end

function on_load()
  ui:set_tick(1800)
  if not ui:preview() and prefs.day ~= today() then ui:layout({type = "column", children = {{type = "text", text = "loading…", color = "soft"}}}) end
  refresh()
end
function on_resume() refresh() end
function on_tick() refresh() end
function on_action(value)
  if value == "retry" then refresh(); return end
  if value == "more" then system:open_url(page(ui:option("face"))) end
end

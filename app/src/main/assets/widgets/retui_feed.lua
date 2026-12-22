-- name = "Feed"
-- type = "module"
-- retui = "1"
-- permissions = "network, active-tick, intents"
-- option_feed = "text:https://hnrss.org/frontpage"

-- The newest headlines from any RSS or Atom feed; tap one to open it. Checked every half hour.
local SAMPLE = {title = "Hacker News", items = {{"A new pixel font for tiny screens", ""}, {"Show HN: a launcher for terminals", ""},
  {"The quiet joy of plain text", ""}, {"Why the koi pond is a cellular automaton", ""}, {"Notes on e-ink refresh", ""}}}

-- the lines the host says fit, or about five a grid row before it knows
local function lines() local s = ui:size(); return s.lines or s.rows * 5 end

local ENTITIES = {amp = "&", lt = "<", gt = ">", quot = "\"", apos = "'", nbsp = " "}
local function clean(s)
  s = (s or ""):gsub("<!%[CDATA%[(.-)%]%]>", "%1"):gsub("<[^>]+>", "")
  s = s:gsub("&#(%d+);", function(n) return utf8.char(tonumber(n)) end):gsub("&(%a+);", function(e) return ENTITIES[e] or "" end)
  return (s:gsub("%s+", " "):gsub("^ ", ""):gsub(" $", ""))
end

local function parse(xml)
  local items = {}
  local title = clean(xml:match("<title[^>]*>(.-)</title>"))
  for block in xml:gmatch("<item[%s>].-</item>") do
    items[#items + 1] = {clean(block:match("<title[^>]*>(.-)</title>")), clean(block:match("<link[^>]*>(.-)</link>"))}
  end
  if #items == 0 then
    for block in xml:gmatch("<entry[%s>].-</entry>") do
      local link = block:match("<link[^>]-rel=\"alternate\"[^>]-href=\"([^\"]+)\"") or block:match("<link[^>]-href=\"([^\"]+)\"")
      items[#items + 1] = {clean(block:match("<title[^>]*>(.-)</title>")), link or ""}
    end
  end
  return {title = title, items = items}
end

local data

local function draw()
  if not data then return end
  local rows = {{type = "text", text = data.title ~= "" and data.title:lower() or "feed", color = "soft"}}
  for i, item in ipairs(data.items) do
    if #rows >= lines() then break end
    rows[#rows + 1] = {type = "row", action = "open:" .. i, children = {{text = "›", color = "accent"}, {text = item[1]}}}
  end
  if #data.items == 0 then rows[2] = {type = "text", text = "nothing in this feed", color = "soft"} end
  ui:layout({type = "column", children = rows})
end

local function say(text)
  if data then return end
  ui:layout({type = "column", children = {{type = "text", text = text, color = "soft"}}})
end

function on_network_result_feed(body, code)
  if code ~= 200 then say("feed answered " .. code); return end
  local parsed = parse(body)
  if #parsed.items == 0 then say("not an RSS or Atom feed"); return end
  while #parsed.items > 40 do table.remove(parsed.items) end
  data = parsed
  prefs.data = json:encode(data)
  prefs.at = tostring(os.time())
  prefs.key = ui:option("feed")
  draw()
end
function on_network_error_feed(e) say("could not reach the feed") end

local function refresh()
  if ui:preview() then data = SAMPLE; draw(); return end
  local url = ui:option("feed")
  if not data and prefs.data and prefs.key == url then data = json:decode(prefs.data) end
  draw()
  if prefs.key ~= url then data = nil end
  if not url:match("^https?://") then say("set a feed address in settings"); return end
  if not data or os.time() - (tonumber(prefs.at or "0") or 0) > 1800 then http:get(url, "feed") end
end

function on_load() ui:set_tick(900); say("loading…"); refresh() end
function on_resume() refresh() end
function on_tick() refresh() end
function on_action(value)
  local i = tonumber(value:match("^open:(%d+)$") or "")
  local item = data and i and data.items[i]
  if item and item[2]:match("^https?://") then system:open_url(item[2]) end
end

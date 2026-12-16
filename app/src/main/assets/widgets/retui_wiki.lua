-- name = "Wiki"
-- type = "module"
-- retui = "1"
-- permissions = "termux"
-- option_face = "today|search"
-- option_folder = "text:~/wiki"
-- option_find = "text:linux"

-- An offline wiki kept as Markdown files in Termux. "today" shows a different page each day; "search" lists the
-- pages that mention a word. Tap a page to open it in Termux's less.
local SAMPLE = {title = "Lua patterns", body = {"Patterns are not regular expressions.", "%a letters, %d digits, %s spaces,",
  "%w alphanumerics. A dash is a lazy *.", "Anchor with ^ and $."}, hits = {"lua-patterns", "termux-tips", "ssh-keys"}}

-- the lines the host says fit, or about five a grid row before it knows
local function lines() local s = ui:size(); return s.lines or s.rows * 5 end
local data = {}

local function folder()
  local p = ui:option("folder") or "~/wiki"
  if not p:match("^[~%w/%._%- ]+$") then return nil end
  return (p:gsub("^~", "$HOME"))
end

local function say(text, hint)
  local rows = {{type = "text", text = text, color = "soft"}}
  if hint then rows[2] = {type = "text", text = hint, color = "accent"} end
  ui:layout({type = "column", children = rows})
end

local function draw()
  local rows = {}
  if ui:option("face") == "search" then
    if not data.hits then return end
    rows[1] = {type = "text", text = #data.hits .. " pages with \"" .. ui:option("find") .. "\"", color = "soft"}
    for i, h in ipairs(data.hits) do
      if #rows >= lines() then break end
      rows[#rows + 1] = {type = "row", action = "open:" .. i, children = {{text = "›", color = "accent"}, {text = h, grow = true}}}
    end
  else
    if not data.title then return end
    rows[1] = {type = "text", text = data.title, color = "accent", action = "open:0"}
    for _, l in ipairs(data.body) do
      if #rows >= lines() then break end
      rows[#rows + 1] = {type = "text", text = l, action = "open:0"}
    end
  end
  ui:layout({type = "column", children = rows})
end

function on_termux_result_today(out, err, code, hint)
  local name, rest = out:match("^PAGE ([^\n]+)\n(.*)$")
  if not name then say("no pages yet", "add .md files to " .. ui:option("folder")); return end
  local body = {}
  for l in rest:gmatch("[^\n]+") do
    l = l:gsub("^#+%s*", ""):gsub("%*%*", ""):gsub("`", "")
    if l:match("%S") then body[#body + 1] = l end
  end
  data.file = name
  data.title = table.remove(body, 1) or name:gsub("%.md$", "")
  data.body = body
  draw()
end

function on_termux_result_search(out, err, code, hint)
  local hits = {}
  for f in out:gmatch("[^\n]+") do hits[#hits + 1] = (f:gsub("^.*/", ""):gsub("%.md$", "")) end
  data.hits = hits
  draw()
end

local function refresh()
  if ui:preview() then data = SAMPLE; draw(); return end
  local dir = folder()
  if not dir then say("set a folder in settings"); return end
  if ui:option("face") == "search" then
    local word = (ui:option("find") or ""):gsub("[^%w%s%-_]", "")
    termux:run('grep -ril --include="*.md" -- "' .. word .. '" "' .. dir .. '" | head -n 30', "search")
  else
    -- the day of the year picks the page, so it stays put all day and moves on tomorrow
    termux:run('cd "' .. dir .. '" 2>/dev/null && set -- $(ls *.md 2>/dev/null) && [ $# -gt 0 ] && i=$(( $(date +%j | sed "s/^0*//") % $# + 1 )) && ' ..
      'eval f=\\${$i} && echo "PAGE $f" && head -n 30 "$f"', "today")
  end
end

function on_load() if not ui:preview() then say("reading…") end refresh() end
-- the last state stays up (or a placeholder) while Termux is asked again
function on_resume()
  if ui:preview() then refresh(); return end
  if data.title or data.hits then draw() else say("checking…") end
  refresh()
end
function on_action(value)
  local i = tonumber(value:match("^open:(%d+)$") or "")
  if not i or ui:preview() then return end
  local name = i == 0 and data.file or (data.hits and data.hits[i] and data.hits[i] .. ".md")
  if name and name:match("^[%w%._%- ]+$") then termux:open('less "' .. folder() .. "/" .. name .. '"') end
end

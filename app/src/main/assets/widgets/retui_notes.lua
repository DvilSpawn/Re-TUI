-- name = "Notes"
-- type = "module"
-- retui = "1"
-- permissions = "termux, active-tick"
-- option_face = "checklist|recent"
-- option_file = "text:~/notes/todo.md"

-- Markdown notes kept in Termux. "checklist" shows the - [ ] lines of one file and ticks them off when tapped;
-- "recent" shows the newest .md files in that file's folder with their first line.
local SAMPLE = {items = {{3, false, "buy oat milk"}, {4, true, "call the dentist"}, {5, false, "fix the koi frame"}, {6, false, "read chapter 4"}},
  recent = {{"todo.md", "Today"}, {"ideas.md", "Pixel pond wallpaper"}, {"retui.md", "Widgets wave 3"}}}

-- the lines the host says fit, or about five a grid row before it knows
local function lines() local s = ui:size(); return s.lines or s.rows * 5 end
local data = {}

local function path()
  local p = ui:option("file") or "~/notes/todo.md"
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
  if ui:option("face") == "recent" then
    if not data.recent then return end
    for _, f in ipairs(data.recent) do
      if #rows >= lines() then break end
      rows[#rows + 1] = {type = "row", children = {{text = f[1]:gsub("%.md$", ""), color = "accent"}, {text = f[2], color = "soft", grow = true}}}
    end
    if #rows == 0 then say("no notes in that folder"); return end
  else
    if not data.items then return end
    local open = 0
    for _, it in ipairs(data.items) do if not it[2] then open = open + 1 end end
    rows[1] = {type = "text", text = open .. " to do", color = "soft"}
    for _, it in ipairs(data.items) do
      if #rows >= lines() then break end
      rows[#rows + 1] = {type = "row", action = "tick:" .. it[1], children = {{text = it[2] and "[x]" or "[ ]", color = "accent"},
        {text = it[3], color = it[2] and "soft" or "fg", grow = true}}}
    end
    if #data.items == 0 then rows[2] = {type = "text", text = "no - [ ] lines in the file", color = "soft"} end
  end
  ui:layout({type = "column", children = rows})
end

function on_termux_result_items(out, err, code, hint)
  if code ~= 0 then say("no such file", ui:option("file")); return end
  local items = {}
  for n, mark, text in out:gmatch("(%d+):%s*[-*] %[([ xX])%] ([^\n]*)") do items[#items + 1] = {tonumber(n), mark ~= " ", text} end
  data.items = items
  draw()
end

function on_termux_result_recent(out, err, code, hint)
  local list = {}
  for name, first in out:gmatch("F ([^\n]+)\n([^\n]*)") do list[#list + 1] = {name, (first:gsub("^#+%s*", ""))} end
  data.recent = list
  draw()
end

function on_termux_result_ticked() refresh() end

function refresh()
  if ui:preview() then data = SAMPLE; draw(); return end
  local p = path()
  if not p then say("set a file in settings"); return end
  if ui:option("face") == "recent" then
    termux:run('cd "$(dirname "' .. p .. '")" && for f in $(ls -t *.md 2>/dev/null | head -n 12); do echo "F $f"; head -n 1 "$f"; echo; done', "recent")
  else
    termux:run('grep -n -E "^[[:space:]]*[-*] \\[[ xX]\\] " "' .. p .. '"', "items")
  end
end

function on_load() ui:set_tick(300); if not ui:preview() then say("reading…") end refresh() end
-- the last state stays up (or a placeholder) while Termux is asked again
function on_resume()
  if ui:preview() then refresh(); return end
  if data.items or data.recent then draw() else say("checking…") end
  refresh()
end
function on_tick() refresh() end
function on_action(value)
  local n = tonumber(value:match("^tick:(%d+)$") or "")
  if not n or ui:preview() then return end
  for _, it in ipairs(data.items or {}) do
    if it[1] == n then
      it[2] = not it[2]
      draw()
      local from, to = it[2] and "\\[ \\]" or "\\[[xX]\\]", it[2] and "[x]" or "[ ]"
      termux:run("sed -i '" .. n .. "s/" .. from .. "/" .. to .. "/' \"" .. path() .. "\"", "ticked")
    end
  end
end

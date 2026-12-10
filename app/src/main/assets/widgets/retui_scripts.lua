-- name = "Scripts"
-- type = "module"
-- retui = "1"
-- permissions = "termux"

-- Your Termux scripts in ~/.shortcuts (the same folder Termux:Widget uses): tap one to run it in the background,
-- and its last line of output shows beside it.
local SAMPLE = {"backup-notes", "sync-photos", "update-all", "wake-desktop"}
local scripts, last, running = nil, {}, {}

-- the lines the host says fit, or about five a grid row before it knows
local function lines() local s = ui:size(); return s.lines or s.rows * 5 end

local function draw()
  if not scripts then return end
  local rows = {}
  if #scripts == 0 then
    rows[1] = {type = "text", text = "no scripts yet", color = "soft"}
    rows[2] = {type = "text", text = "put them in ~/.shortcuts", color = "accent"}
  end
  for i, name in ipairs(scripts) do
    if #rows >= lines() then break end
    local note = running[name] and "running…" or last[name] or ""
    rows[#rows + 1] = {type = "row", action = "run:" .. i, children = {{text = "▶", color = "accent"}, {text = name, grow = true},
      {text = note, color = "soft", grow = false}}}
  end
  ui:layout({type = "column", children = rows})
end

function on_termux_result_list(out, err, code, hint)
  scripts = {}
  for name in out:gmatch("[^\n]+") do
    if name:match("^[%w%._%- ]+$") then scripts[#scripts + 1] = name end
  end
  draw()
end

function on_termux_result(out, err, code, hint)
  local name = out:match("^RETUI_SCRIPT ([^\n]+)")
  if not name then return end
  running[name] = nil
  local tail = out:gsub("^RETUI_SCRIPT [^\n]+\n?", ""):match("([^\n]+)%s*$")
  last[name] = (code == 0 and "" or ("exit " .. code .. " ")) .. ((tail or (code == 0 and "done" or "")):sub(1, 24))
  draw()
end

local function list()
  if ui:preview() then scripts = SAMPLE; draw(); return end
  termux:run("ls -1 ~/.shortcuts 2>/dev/null", "list")
end

function on_load() list() end
-- the last state stays up (or a placeholder) while Termux is asked again
function on_resume()
  if ui:preview() then list(); return end
  if scripts then draw() else ui:layout({type = "column", children = {{type = "text", text = "checking…", color = "soft"}}}) end
  list()
end
function on_action(value)
  local i = tonumber(value:match("^run:(%d+)$") or "")
  local name = scripts and i and scripts[i]
  if not name or ui:preview() or running[name] then return end
  running[name] = true
  draw()
  termux:run("echo 'RETUI_SCRIPT " .. name .. "'; sh ~/.shortcuts/'" .. name .. "' 2>&1 | tail -n 3", "")
end

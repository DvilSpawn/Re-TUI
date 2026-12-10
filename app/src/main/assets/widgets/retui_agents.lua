-- name = "Agents"
-- type = "module"
-- retui = "1"
-- permissions = "termux, active-tick"
-- option_face = "sessions|usage"

-- Coding agents running in Termux (Claude Code, Codex, Gemini, Aider, opencode) and how long each has run,
-- or Claude Code's current 5-hour usage block read with ccusage (npm i -g ccusage). Checked every minute.
local SAMPLE = {sessions = {{"claude", 4210}, {"codex", 610}}, usage = {cost = 4.82, tokens = 1840000, left = 132, burn = 0.9}}
local AGENTS = "claude|codex|gemini|aider|opencode|cursor-agent|amp"

-- the lines the host says fit, or about five a grid row before it knows
local function lines() local s = ui:size(); return s.lines or s.rows * 5 end

local function age(s)
  if s >= 3600 then return string.format("%dh%02d", s // 3600, s % 3600 // 60) end
  return string.format("%dm", s // 60)
end

local function short(n)
  if n >= 1e6 then return string.format("%.1fM", n / 1e6) elseif n >= 1e3 then return string.format("%.0fk", n / 1e3) end
  return tostring(n)
end

local data = {}

local function say(text, hint)
  local rows = {{type = "text", text = text, color = "soft"}}
  if hint and hint ~= "" then rows[2] = {type = "text", text = hint, color = "accent"} end
  ui:layout({type = "column", children = rows})
end

local function draw()
  local rows = {}
  if ui:option("face") == "usage" then
    local u = data.usage
    if not u then return end
    if u.idle then say("no active usage block", "the next prompt starts one"); return end
    rows[1] = {type = "text", text = "claude code · 5h block", color = "soft"}
    rows[2] = {type = "row", children = {{text = "cost", color = "soft"}, {text = string.format("$%.2f", u.cost), grow = false}}}
    rows[3] = {type = "row", children = {{text = "tokens", color = "soft"}, {text = short(u.tokens), grow = false}}}
    rows[4] = {type = "row", children = {{text = "resets in", color = "soft"}, {text = age(u.left * 60), color = "accent", grow = false}}}
  else
    local list = data.sessions
    if not list then return end
    if #list == 0 then say("no agents running"); return end
    rows[1] = {type = "text", text = #list .. " running", color = "soft"}
    for _, s in ipairs(list) do
      if #rows >= lines() then break end
      rows[#rows + 1] = {type = "row", children = {{text = "●", color = "accent"}, {text = s[1], grow = true}, {text = age(s[2]), color = "soft", grow = false}}}
    end
  end
  ui:layout({type = "column", children = rows})
end

function on_termux_result_sessions(out, err, code, hint)
  if code ~= 0 and out == "" and err ~= "" then say(err) return end
  local list = {}
  for secs, args in out:gmatch("%s*(%d+)%s+([^\n]+)") do
    -- the program, or the script node or python runs, named after a known agent
    local first, second = args:match("^(%S+)%s*(%S*)")
    local function base(p) return (p or ""):match("([^/]+)$") or "" end
    local prog = base(first)
    if prog == "node" or prog:match("^python") or prog == "bun" then prog = base(second) end
    for name in AGENTS:gmatch("[^|]+") do
      if prog == name then list[#list + 1] = {name, tonumber(secs)}; break end
    end
  end
  data.sessions = list
  draw()
end

function on_termux_result_usage(out, err, code, hint)
  if code == 127 or out == "" then say("needs ccusage", hint ~= "" and hint or "npm i -g ccusage"); return end
  local d = json:decode(out)
  local block
  for _, b in ipairs(d and d.blocks or {}) do if b.isActive then block = b end end
  if not block then data.usage = {idle = true}; draw(); return end
  local left = block.projection and block.projection.remainingMinutes
  data.usage = {cost = block.costUSD or 0, tokens = block.totalTokens or 0, left = left or 0}
  draw()
end

local function refresh()
  if ui:preview() then data = SAMPLE; draw(); return end
  if ui:option("face") == "usage" then
    termux:run("ccusage blocks --active --json --offline 2>/dev/null || ccusage blocks --active --json", "usage")
  else
    termux:run("ps -eo etimes=,args= 2>/dev/null", "sessions")
  end
end

function on_load() ui:set_tick(60); if not ui:preview() then say("checking…") end refresh() end
-- the last state stays up (or a placeholder) while Termux is asked again
function on_resume()
  if ui:preview() then refresh(); return end
  if data.sessions or data.usage then draw() else say("checking…") end
  refresh()
end
function on_tick() refresh() end

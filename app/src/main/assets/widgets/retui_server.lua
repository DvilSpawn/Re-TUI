-- name = "Server"
-- type = "module"
-- retui = "1"
-- permissions = "termux, active-tick"
-- option_host = "text:user@server"

-- A server checked over SSH from Termux every five minutes: up or down, load, memory and disk. It needs key-based
-- login (ssh-copy-id), since a widget cannot type a password.
local SAMPLE = {up = true, host = "user@nas", load = "0.42", mem = 38, disk = 71, uptime = "41 days", ms = 84}
local data

local function say(text, hint)
  local rows = {{type = "text", text = text, color = "soft"}}
  if hint and hint ~= "" then rows[2] = {type = "text", text = hint, color = "accent"} end
  ui:layout({type = "column", children = rows})
end

local function bar(p)
  local n = math.floor((p or 0) / 10 + 0.5)
  return string.rep("█", n) .. string.rep("░", 10 - n)
end

local function draw()
  if not data then return end
  local rows = {{type = "row", action = "check", children = {{text = data.up and "●" or "○", color = "accent"}, {text = data.host, grow = true},
    {text = data.up and (data.ms .. "ms") or "down", color = data.up and "soft" or "accent", grow = false}}}}
  if data.up then
    rows[#rows + 1] = {type = "row", children = {{text = "load", color = "soft"}, {text = data.load, grow = false}}}
    rows[#rows + 1] = {type = "row", children = {{text = "mem ", color = "soft"}, {text = bar(data.mem), grow = true}, {text = data.mem .. "%", grow = false}}}
    rows[#rows + 1] = {type = "row", children = {{text = "disk", color = "soft"}, {text = bar(data.disk), grow = true}, {text = data.disk .. "%", grow = false}}}
    rows[#rows + 1] = {type = "text", text = "up " .. data.uptime, color = "soft"}
  else
    rows[#rows + 1] = {type = "text", text = data.why or "", color = "soft"}
  end
  ui:layout({type = "column", children = rows})
end

function on_termux_result_check(out, err, code, hint)
  local host = ui:option("host")
  if code == 127 then say("needs openssh", hint ~= "" and hint or "pkg install openssh"); return end
  local ms = tonumber(out:match("MS (%d+)")) or 0
  if not out:match("RETUI_OK") then
    data = {up = false, host = host, why = (err:match("[^\n]+$") or "no answer"):sub(1, 60)}
    draw()
    return
  end
  local total, used = out:match("Mem:%s+(%d+)%s+(%d+)")
  data = {up = true, host = host, ms = ms,
    load = out:match("load averages?:%s*([%d%.]+)") or "?",
    uptime = (out:match("up%s+([^,]+)") or "?"):gsub("%s+$", ""),
    mem = total and math.floor(tonumber(used) * 100 / tonumber(total) + 0.5) or 0,
    disk = tonumber(out:match("(%d+)%%%s+/%s*\n") or out:match("(%d+)%%%s+/$") or "0") or 0}
  draw()
end

local function check()
  if ui:preview() then data = SAMPLE; draw(); return end
  local host = ui:option("host") or ""
  if host == "" or host == "user@server" or not host:match("^[%w@%.%-_:]+$") then say("set the server in settings", "user@host"); return end
  local port = host:match(":(%d+)$")
  local target = host:gsub(":%d+$", "")
  termux:run("s=$(date +%s%3N); ssh -o BatchMode=yes -o ConnectTimeout=6 -o StrictHostKeyChecking=accept-new " ..
    (port and ("-p " .. port .. " ") or "") .. target .. " 'echo RETUI_OK; uptime; free -m; df -P /' && echo MS $(( $(date +%s%3N) - s ))", "check")
end

function on_load() ui:set_tick(300); if not ui:preview() then say("checking…") end check() end
-- the last state stays up (or a placeholder) while Termux is asked again
function on_resume()
  if ui:preview() then check(); return end
  if data then draw() else say("checking…") end
  check()
end
function on_tick() check() end
function on_action(value) if value == "check" then check() end end

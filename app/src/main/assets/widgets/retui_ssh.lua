-- name = "SSH server"
-- type = "module"
-- retui = "1"
-- permissions = "termux, active-tick"

-- Termux's own SSH server (pkg install openssh): whether it is running, the address to reach it on, and a button
-- to start or stop it.
local SAMPLE = {on = true, user = "u0_a312", ip = "192.168.1.24"}
local data

local function say(text, hint)
  local rows = {{type = "text", text = text, color = "soft"}}
  if hint and hint ~= "" then rows[2] = {type = "text", text = hint, color = "accent"} end
  ui:layout({type = "column", children = rows})
end

local function draw()
  if not data then return end
  local rows = {{type = "row", children = {{text = data.on and "●" or "○", color = "accent"}, {text = data.on and "sshd running" or "sshd stopped", grow = true}}}}
  if data.on then
    rows[2] = {type = "text", text = "ssh -p 8022", color = "soft"}
    rows[3] = {type = "text", text = data.user .. "@" .. (data.ip ~= "" and data.ip or "this-phone")}
  end
  rows[#rows + 1] = {type = "row", children = {{text = data.on and "stop" or "start", button = true, grow = false, action = data.on and "stop" or "start"}}}
  ui:layout({type = "column", children = rows})
end

function on_termux_result_status(out, err, code, hint)
  if out == "" then say("could not ask Termux", err); return end
  local on = out:match("ON") ~= nil
  local user = out:match("USER (%S+)") or ""
  local ip = out:match("IP (%d+%.%d+%.%d+%.%d+)") or ""
  local missing = out:match("NOSSHD") ~= nil
  if missing and not on then say("needs openssh", "pkg install openssh"); return end
  data = {on = on, user = user, ip = ip}
  draw()
end

function on_termux_result_toggle(out, err, code, hint)
  if code == 127 then say("needs openssh", hint ~= "" and hint or "pkg install openssh"); return end
  refresh()
end

function refresh()
  if ui:preview() then data = SAMPLE; draw(); return end
  termux:run("pgrep -x sshd >/dev/null && echo ON; command -v sshd >/dev/null || echo NOSSHD; echo USER $(whoami); " ..
    "echo IP $(ifconfig 2>/dev/null | grep -A1 wlan0 | grep -o 'inet [0-9.]*' | cut -d' ' -f2)", "status")
end

function on_load() ui:set_tick(120); if not ui:preview() then say("checking…") end refresh() end
-- the last state stays up (or a placeholder) while Termux is asked again
function on_resume()
  if ui:preview() then refresh(); return end
  if data then draw() else say("checking…") end
  refresh()
end
function on_tick() refresh() end
function on_action(value)
  if ui:preview() then return end
  if value == "start" then termux:run("sshd", "toggle") elseif value == "stop" then termux:run("pkill -x sshd", "toggle") end
end

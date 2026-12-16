-- name = "Downloads"
-- type = "module"
-- retui = "1"
-- permissions = "termux, clipboard, active-tick"

-- yt-dlp in Termux (pkg install yt-dlp): copy a video's link, tap "get copied link", and it downloads into
-- Download/ in the background with its progress here. Needs termux-setup-storage once for that folder.
local SAMPLE = {state = "running", title = "A walk through the koi garden", pct = 46, speed = "3.1MiB/s", eta = "00:21"}
local state

local function say(text, hint)
  local rows = {{type = "text", text = text, color = "soft"}}
  if hint then rows[2] = {type = "text", text = hint, color = "accent"} end
  rows[#rows + 1] = {type = "row", children = {{text = "get copied link", button = true, grow = false, action = "get"}}}
  ui:layout({type = "column", children = rows})
end

local function draw()
  if not state then return end
  if state.state == "running" then
    local n = math.floor((state.pct or 0) / 10 + 0.5)
    ui:layout({type = "column", children = {
      {type = "text", text = state.title ~= "" and state.title or "downloading…"},
      {type = "row", children = {{text = string.rep("█", n) .. string.rep("░", 10 - n), color = "accent", grow = true},
        {text = string.format("%d%%", math.floor(state.pct or 0)), grow = false}}},
      {type = "text", text = (state.speed or "") .. "  eta " .. (state.eta or "?"), color = "soft"},
      {type = "row", children = {{text = "stop", button = true, grow = false, action = "stop"}}}}})
    ui:set_tick(2)
  else
    ui:set_tick(60)
    if state.state == "done" then say("saved to Download/", state.title)
    elseif state.state == "failed" then say("download failed", state.why)
    else say("copy a video link, then") end
  end
end

-- the log's last lines say where yt-dlp is
function on_termux_result_poll(out, err, code, hint)
  local running = out:match("RUNNING") ~= nil
  local title = out:match("Destination: [^\n]-([^/\n]+)%.[%w]+\n") or out:match("%[download%] ([^\n]+) has already been downloaded") or (state and state.title) or ""
  title = title:gsub("%.f%d+$", "")
  local pct, speed, eta
  for p, sp, e in out:gmatch("%[download%]%s+([%d%.]+)%% of[^\n]- at%s+(%S+)%s+ETA%s+(%S+)") do pct, speed, eta = p, sp, e end
  if running then
    state = {state = "running", title = title, pct = tonumber(pct) or 0, speed = speed, eta = eta}
  elseif out:match("ERROR:") then
    state = {state = "failed", title = title, why = (out:match("ERROR: ([^\n]+)") or ""):sub(1, 60)}
  elseif out:match("%[download%]") then
    state = {state = "done", title = title}
  else
    state = {state = "idle"}
  end
  draw()
end

function on_termux_result_start(out, err, code, hint)
  if code == 127 or out:match("NOYTDLP") then state = {state = "failed", why = "pkg install yt-dlp"}; draw(); return end
  poll()
end

function poll()
  if ui:preview() then state = SAMPLE; draw(); return end
  termux:run("tail -c 3000 ~/.retui-ytdlp.log 2>/dev/null | tr '\\r' '\\n' | tail -n 12; pgrep -f '[y]t-dlp --newline' >/dev/null && echo RUNNING", "poll")
end

function on_load() poll() end
-- the last state stays up (or a placeholder) while Termux is asked again
function on_resume()
  if ui:preview() then poll(); return end
  if state then draw() else say("copy a video link, then") end
  poll()
end
function on_tick() poll() end
function on_action(value)
  if ui:preview() then return end
  if value == "stop" then termux:run("pkill -f '[y]t-dlp --newline'", "poll"); return end
  if value ~= "get" then return end
  local link = system:clipboard() or ""
  link = link:match("https?://[%w%-%._~:/%?#%[%]@!%$&%(%)%*%+,;=%%]+") or ""
  if link == "" or link:find("'", 1, true) then say("no link copied", "copy a video's address first"); return end
  state = {state = "running", title = "", pct = 0}
  draw()
  termux:run("command -v yt-dlp >/dev/null || { echo NOYTDLP; exit 127; }; d=~/storage/downloads; [ -d \"$d\" ] || d=~; cd \"$d\" && " ..
    "nohup yt-dlp --newline -o '%(title).80s.%(ext)s' '" .. link .. "' > ~/.retui-ytdlp.log 2>&1 &", "start")
end

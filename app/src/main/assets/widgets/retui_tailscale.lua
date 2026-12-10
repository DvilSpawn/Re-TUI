-- name = "Tailscale"
-- type = "module"
-- retui = "1"
-- permissions = "termux, active-tick"

-- Your tailnet as Termux's tailscale sees it (pkg install tailscale, then tailscaled in userspace mode):
-- this device and each peer, online ones first. Checked every two minutes.
local SAMPLE = {me = {"phone", true, "100.101.12.4"}, peers = {{"laptop", true, "linux"}, {"nas", true, "linux"}, {"desk", false, "windows"}}}

-- the lines the host says fit, or about five a grid row before it knows
local function lines() local s = ui:size(); return s.lines or s.rows * 5 end
local data

local function say(text, hint)
  local rows = {{type = "text", text = text, color = "soft"}}
  if hint and hint ~= "" then rows[2] = {type = "text", text = hint, color = "accent"} end
  ui:layout({type = "column", children = rows})
end

local function draw()
  if not data then return end
  local rows = {{type = "row", children = {{text = data.me[2] and "●" or "○", color = "accent"}, {text = data.me[1], grow = true},
    {text = data.me[3], color = "soft", grow = false}}}}
  local up = 0
  for _, p in ipairs(data.peers) do if p[2] then up = up + 1 end end
  rows[2] = {type = "text", text = up .. " of " .. #data.peers .. " peers online", color = "soft"}
  for _, p in ipairs(data.peers) do
    if #rows >= lines() then break end
    rows[#rows + 1] = {type = "row", children = {{text = p[2] and "●" or "○", color = p[2] and "accent" or "soft"},
      {text = p[1], color = p[2] and "fg" or "soft", grow = true}, {text = p[3], color = "soft", grow = false}}}
  end
  ui:layout({type = "column", children = rows})
end

function on_termux_result_status(out, err, code, hint)
  local d = out ~= "" and json:decode(out)
  if not d or not d.Self then
    if code == 127 then say("needs tailscale", hint ~= "" and hint or "pkg install tailscale")
    else say("tailscale is not running", "start tailscaled in Termux") end
    return
  end
  local self = d.Self
  local peers = {}
  for _, p in pairs(d.Peer or {}) do peers[#peers + 1] = {(p.HostName or "?"):lower(), p.Online == true, (p.OS or ""):lower()} end
  table.sort(peers, function(a, b) if a[2] ~= b[2] then return a[2] end return a[1] < b[1] end)
  data = {me = {(self.HostName or "this phone"):lower(), self.Online ~= false and d.BackendState == "Running", (self.TailscaleIPs or {})[1] or ""}, peers = peers}
  draw()
end

local function refresh()
  if ui:preview() then data = SAMPLE; draw(); return end
  termux:run("tailscale status --json", "status")
end

function on_load() ui:set_tick(120); if not ui:preview() then say("checking…") end refresh() end
-- the last state stays up (or a placeholder) while Termux is asked again
function on_resume()
  if ui:preview() then refresh(); return end
  if data then draw() else say("checking…") end
  refresh()
end
function on_tick() refresh() end

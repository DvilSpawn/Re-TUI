-- name = "System"
-- type = "module"
-- retui = "1"
-- permissions = "active-tick"


local function draw()
  local s = ui:size()
  local w, h = s.w, s.h
  local snap = system.snapshot()
  local rows = {
    {"BAT", snap.battery.percent or 0},
    {"RAM", snap.memory.percent or 0},
    {"DSK", snap.storage.percent or 0},
  }
  local ops = {{"rect", 0, 0, w, h, "fg"}}
  for i, r in ipairs(rows) do
    local y = 6 + (i - 1) * 12
    ops[#ops + 1] = {"text", 5, y, r[1], "fg"}
    ops[#ops + 1] = {"bar", 22, y, w - 46, 5, r[2] / 100, "accent", "dim"}
    ops[#ops + 1] = {"text", w - 4, y, tostring(r[2]), "fg", align = "right"}
  end
  local net = snap.network.connected and string.upper(snap.network.type or "?") or "OFFLINE"
  ops[#ops + 1] = {"text", 5, h - 10, net, "accent"}
  ops[#ops + 1] = {"text", w - 4, h - 10, "UP " .. (snap.uptime // 3600) .. "H", "dim", align = "right"}
  ui:layout({type = "canvas", w = w, h = h, draw = ops})
end

function on_load() ui:set_tick(5); draw() end
function on_resume() draw() end
function on_tick() draw() end

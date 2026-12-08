-- name = "Now playing"
-- type = "module"
-- retui = "1"
-- permissions = "media, active-tick"
-- option_face = "deck|mini"

local SOFT = "#99e8e8e8"

local function clock(s) return string.format("%d:%02d", s // 60, s % 60) end

local function idle()
  ui:set_tick(5)
  ui:layout({type = "column", children = {
    {type = "spacer"},
    {type = "text", text = "nothing playing", color = "soft"},
    {type = "text", text = "tap to open music", color = "accent", action = "open"},
    {type = "spacer"}}})
end

-- previous, play/pause and next, centred at cx on a band starting at y
local function controls(ops, cx, y, playing)
  ops[#ops + 1] = {"fill", cx - 24, y, 1, 7, "fg"}
  for i = 0, 3 do ops[#ops + 1] = {"line", cx - 23 + i, y + 3 - i, cx - 23 + i, y + 3 + i, "fg"} end
  if playing then
    ops[#ops + 1] = {"fill", cx - 3, y, 2, 7, "accent"}
    ops[#ops + 1] = {"fill", cx + 1, y, 2, 7, "accent"}
  else
    for i = 0, 4 do ops[#ops + 1] = {"line", cx - 2 + i, y + i * 3 // 4, cx - 2 + i, y + 6 - i * 3 // 4, "accent"} end
  end
  for i = 0, 3 do ops[#ops + 1] = {"line", cx + 20 + i, y + i, cx + 20 + i, y + 6 - i, "fg"} end
  ops[#ops + 1] = {"fill", cx + 24, y, 1, 7, "fg"}
end

-- narrow, so the canvas scales up and the controls stay easy to hit
local W = 64

local function deck(n)
  local ops = {}
  ops[#ops + 1] = {"bar", 2, 2, W - 4, 1, n.duration > 0 and n.position / n.duration or 0, "accent", "dim"}
  ops[#ops + 1] = {"text", 2, 6, clock(n.position), SOFT}
  if n.duration > 0 then ops[#ops + 1] = {"text", W - 2, 6, clock(n.duration), SOFT, align = "right"} end
  controls(ops, W // 2, 14, n.playing)
  ui:layout({type = "column", children = {
    {type = "text", text = n.title},
    {type = "text", text = n.artist .. (n.app ~= "" and (" · " .. n.app) or ""), color = "soft"},
    {type = "canvas", w = W, h = 23, weight = 1, draw = ops}}})
end

-- an equaliser as sprite frames, so it moves without the widget redrawing
local function eq_frames(playing)
  local frames = {}
  local count = playing and 6 or 1
  for f = 1, count do
    local heights = {}
    for i = 1, 10 do heights[i] = playing and (3 + (i * 7 + f * 5 + (i * f) % 4) % 14) or 3 end
    local rows = {}
    for y = 16, 1, -1 do
      local row = {}
      for i = 1, 10 do row[#row + 1] = (heights[i] >= y) and "###." or "...." end
      rows[#rows + 1] = table.concat(row)
    end
    frames[#frames + 1] = rows
  end
  return frames
end

local function mini(n)
  ui:layout({type = "column", children = {
    {type = "canvas", w = 48, h = 20, weight = 1, draw = {
      {"sprite", 4, 2, eq_frames(n.playing), "accent", fps = 6},
      {"line", 4, 18, 43, 18, "dim"}}},
    {type = "text", text = n.title},
    {type = "text", text = n.artist, color = "soft"},
    {type = "row", children = {
      {text = n.playing and "pause" or "play", color = "accent", action = "toggle", grow = false, button = true},
      {text = "next", color = "accent", action = "next", grow = false, button = true},
      {text = "", grow = true}}}}})
end

local function no_access()
  ui:set_tick(5)
  ui:layout({type = "column", children = {
    {type = "spacer"},
    {type = "text", text = "needs notification access", color = "soft"},
    {type = "text", text = "tap to allow", color = "accent", action = "allow"},
    {type = "spacer"}}})
end

local function draw()
  if not music:allowed() then no_access(); return end
  local n = music:now()
  if not n then idle(); return end
  ui:set_tick(n.playing and 1 or 5)
  if ui:option("face") == "mini" then mini(n) else deck(n) end
end

function on_load() draw() end
function on_resume() draw() end
function on_tick() draw() end

function on_touch(x, y, kind)
  if kind ~= "tap" or y < 11 then return end
  local cx = W // 2
  if x < cx - 12 then music:send("previous") elseif x > cx + 12 then music:send("next") else music:send("toggle") end
  draw()
end

function on_action(value)
  if value == "open" then music:open() elseif value == "allow" then music:allow() else music:send(value) end
  draw()
end

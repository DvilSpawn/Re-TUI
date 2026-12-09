-- name = "Pet"
-- type = "module"
-- retui = "1"
-- permissions = "active-tick"
-- wide = "cat"
-- option_face = "blob|cat"

-- A small creature with a day of its own. It never gets hungry, sick or sad: tap it and it hops, it naps while the
-- phone charges and sleeps at night. Each species is hand-drawn below as rows of characters, # for its body.
local SOFT = "#99e8e8e8"
local EYES = "#ff1b2410"
local HEART_INK = "#ffe8708a"

local BLOB = {".....####.....", "...########...", "..##########..", ".############.", ".##oo####oo##.",
  "###oo####oo###", "##############", "##############", "##############", ".############.", "..##.####.##.."}
local CAT = {"#...#...........", "##.##...........", "#####........#..", "#o#o#.........#.", "#####.........#.",
  ".##############.", "..############..", "..############..", "..#.#......#.#..", "..#.#......#.#.."}
local CAT_STEP = {"#...#...........", "##.##...........", "#####........#..", "#o#o#.........#.", "#####.........#.",
  ".##############.", "..############..", "..############..", "...#.#....#.#...", "...#.#....#.#..."}
local CAT_NAP = {"..#...#.........", "..##.##.........", "..#####.#######.", ".#--#--#########", ".###############",
  ".###############", "..##############", "...############."}
local HEART = {".#.#.", "#####", ".###.", "..#.."}
local Z = {"###", "..#", ".#.", "#..", "###"}
local PLANT = {"..#..#..", ".##.##..", "..###.#.", "#.###...", "..##....", ".....##.", "...##..."}

-- rows with every character and row repeated s times
local function scale(rows, s)
  local out = {}
  for _, r in ipairs(rows) do
    local line = r:gsub(".", function(c) return c:rep(s) end)
    for _ = 1, s do out[#out + 1] = line end
  end
  return out
end

local function blank(width) return string.rep(".", width) end

-- the eyes shut: o becomes body, or - for a sleeping line
local function shut(rows, mark)
  local out = {}
  for i, r in ipairs(rows) do out[i] = r:gsub("o", mark) end
  return out
end

-- rows placed inside a taller frame, lifted `up` rows from the bottom
local function lift(rows, up, height)
  local out, width = {}, #rows[1]
  for _ = 1, height - #rows - up do out[#out + 1] = blank(width) end
  for _, r in ipairs(rows) do out[#out + 1] = r end
  for _ = 1, up do out[#out + 1] = blank(width) end
  return out
end

-- rows placed `dx` columns into a wider frame
local function slide(rows, dx, width)
  local out = {}
  for i, r in ipairs(rows) do out[i] = blank(dx) .. r .. blank(width - dx - #r) end
  return out
end

local function frame()
  local s = ui:size()
  local w, h = 64, 64
  if s.cols > s.rows then w = 64 * s.cols // s.rows elseif s.rows > s.cols then h = 64 * s.rows // s.cols end
  return w, h
end

local tapped_at = -100
local spot, walking_from = nil, nil

local function asleep()
  local hour = tonumber(os.date("%H"))
  return hour >= 22 or hour < 7
end

local function charging()
  local ok, s = pcall(system.snapshot)
  return ok and s and s.battery and s.battery.charging == true
end

-- Zs drifting up from (x, y)
local function zs(ops, x, y)
  local frames = {}
  for f = 0, 5 do
    local rows = {}
    for _ = 1, 20 do rows[#rows + 1] = blank(9) end
    for k = 0, 1 do
      local p = (f + k * 3) % 6
      local zx, zy = p, 14 - p * 2
      for j, r in ipairs(Z) do
        local row = rows[zy + j]
        if row then rows[zy + j] = row:sub(1, zx) .. r .. row:sub(zx + #r + 1) end
      end
    end
    frames[#frames + 1] = rows
  end
  ops[#ops + 1] = {"sprite", x, y, frames, SOFT, fps = 2}
end

-- a hop and a heart that floats up, for a couple of seconds after a tap
local function hop(ops, body, x, floor, color, palette)
  local frames = {}
  for _, up in ipairs({0, 3, 6, 8, 6, 3, 0, 0, 3, 6, 8, 6, 3, 0, 0, 0}) do frames[#frames + 1] = lift(body, up, #body + 8) end
  ops[#ops + 1] = {"sprite", x, floor - #body - 8, frames, color, fps = 10, palette = palette}
  local hearts = {}
  for f = 0, 9 do
    local rows = {}
    for _ = 1, 14 do rows[#rows + 1] = blank(5) end
    for j, r in ipairs(HEART) do rows[10 - f + j] = r end
    hearts[#hearts + 1] = rows
  end
  ops[#ops + 1] = {"sprite", x + #body[1] // 2 - 2, floor - #body - 22, hearts, HEART_INK, fps = 5}
end

local function night_sky(ops, w)
  for i, p in ipairs({{6, 6}, {14, 14}, {w - 12, 22}, {w - 24, 4}, {24, 9}, {w - 6, 12}}) do
    ops[#ops + 1] = {"pixel", p[1], p[2], SOFT}
  end
  ops[#ops + 1] = {"circle", w - 8, 8, 3, "#ffefe6c8", fill = true}
end

local function blob(ops, w, h)
  local body = scale(BLOB, 2)
  local x, floor = w // 2 - 14, 54
  local palette = {o = EYES, ["-"] = EYES}
  ops[#ops + 1] = {"fill", x - 2, floor, 32, 2, "dim", dither = 0.5}
  if os.time() - tapped_at < 2 then
    hop(ops, body, x, floor, "accent", palette)
    ui:set_tick(2)
    return
  end
  if asleep() or charging() then
    if asleep() then night_sky(ops, w) end
    if charging() then ops[#ops + 1] = {"fill", x - 2, floor - 2, 32, 3, "accent", dither = 0.5} end
    local nap = scale(shut(BLOB, "#"), 2)
    nap[11] = scale({"###--####--###"}, 2)[1]; nap[12] = nap[11]
    ops[#ops + 1] = {"sprite", x, floor - #nap - (charging() and 2 or 0), {nap, lift(nap, 1, #nap + 1)}, "accent", fps = 1, palette = palette}
    zs(ops, x + 26, floor - 40)
  else
    local frames = {}
    for _ = 1, 7 do frames[#frames + 1] = body end
    frames[#frames + 1] = scale(shut(BLOB, "#"), 2)
    ops[#ops + 1] = {"sprite", x, floor - #body, frames, "accent", fps = 3, palette = palette}
  end
  ui:set_tick(60)
end

local SPOTS = {30, 56, 76}

local function cat(ops, w, h)
  local floor = 54
  ops[#ops + 1] = {"line", 2, floor, w - 3, floor, "dim"}
  ops[#ops + 1] = {"fill", 92, floor - 7, 18, 7, "fg"}
  ops[#ops + 1] = {"fill", 94, floor - 9, 14, 2, "#ffc8923c"}
  ops[#ops + 1] = {"fill", 10, floor - 10, 8, 10, "#ffb06a3a"}
  ops[#ops + 1] = {"sprite", 6, floor - 24, scale(PLANT, 2), "accent"}
  local palette = {o = EYES, ["-"] = EYES}
  local body = scale(CAT, 2)
  spot = spot or SPOTS[2]
  if os.time() - tapped_at < 2 then
    hop(ops, body, spot, floor, "fg", palette)
    ui:set_tick(2)
    return
  end
  local sleepy, plugged = asleep(), charging()
  if sleepy or plugged then
    if sleepy then night_sky(ops, w) end
    if plugged then ops[#ops + 1] = {"text", w - 4, 3, "CHARGING", "accent", align = "right"} end
    ops[#ops + 1] = {"fill", 36, floor - 4, 40, 4, "accent", dither = 0.5}
    local nap = scale(CAT_NAP, 2)
    ops[#ops + 1] = {"sprite", 40, floor - 4 - #nap, {nap, lift(nap, 1, #nap + 1)}, "fg", fps = 0.7, palette = palette}
    zs(ops, 74, floor - 38)
    ui:set_tick(60)
    return
  end
  if walking_from then
    -- walk from the last spot to this one, then sit
    local from, to = walking_from, spot
    local left = math.min(from, to)
    local width = math.abs(to - from) + #body[1]
    local step = scale(CAT_STEP, 2)
    local frames = {}
    local n = math.abs(to - from) // 2
    for i = 0, n do
      local at = (to > from) and (from + i * 2) or (from - i * 2)
      frames[#frames + 1] = slide(i % 2 == 0 and body or step, at - left, width)
    end
    for _ = 1, 8 do frames[#frames + 1] = slide(body, to - left, width) end
    ops[#ops + 1] = {"sprite", left, floor - #body, frames, "fg", fps = 8, palette = palette, flip = to < from}
    walking_from = nil
    ui:set_tick(math.max(1, (n + 1) // 8 + 1))
    return
  end
  local frames = {}
  for _ = 1, 7 do frames[#frames + 1] = body end
  frames[#frames + 1] = scale(shut(CAT, "#"), 2)
  ops[#ops + 1] = {"sprite", spot, floor - #body, frames, "fg", fps = 3, palette = palette}
  ui:set_tick(20)
end

local function draw()
  local w, h = frame()
  local ops = {}
  if ui:option("face") == "cat" and w >= 128 then cat(ops, w, h) else blob(ops, w, h) end
  ui:layout({type = "canvas", w = w, h = h, draw = ops})
end

function on_load() draw() end
function on_resume() draw() end

function on_tick()
  -- now and then the cat gets up and wanders to another spot
  if ui:option("face") == "cat" and not walking_from and math.random() < 0.5 and not asleep() then
    local next_spot = SPOTS[math.random(#SPOTS)]
    if next_spot ~= spot then walking_from, spot = spot, next_spot end
  end
  draw()
end

function on_touch(x, y, kind)
  if kind ~= "tap" then return end
  tapped_at = os.time()
  draw()
end

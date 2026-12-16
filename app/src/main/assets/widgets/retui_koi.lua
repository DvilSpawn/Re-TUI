-- name = "Koi"
-- type = "module"
-- retui = "1"
-- permissions = ""
-- size = "4x2"
-- bare = "true"
-- option_fish1 = "orange|white|gold|red|black|accent|text"
-- option_fish2 = "white|orange|gold|red|black|accent|text"
-- option_fish3 = "gold|orange|white|red|black|accent|text"

-- Three koi over the wallpaper, among lily pads. The pond moves and answers taps by itself; the widget only
-- tells it the fish colours.
local COLORS = {
  orange = "#f07a2c", white = "#f4f1ea", gold = "#f2c53d", red = "#e0393e", black = "#161616",
  accent = "accent", text = "fg"}

local function frame()
  local s = ui:size()
  -- The pond fills the tile edge to edge: 64 cells on its short side, as many as its shape gives on the long one.
  local w, h = 64, 64
  if s.w >= s.h then w = 64 * s.w // s.h else h = 64 * s.h // s.w end
  return w, h
end

local function draw()
  local w, h = frame()
  local fish = {}
  for i = 1, 3 do fish[i] = COLORS[ui:option("fish" .. i) or ""] or "accent" end
  ui:layout({type = "canvas", w = w, h = h, draw = {{"pond", fish = fish}}})
end

function on_load() draw() end
function on_resume() draw() end

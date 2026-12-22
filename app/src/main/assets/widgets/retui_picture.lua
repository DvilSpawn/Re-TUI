-- name = "Picture"
-- type = "module"
-- retui = "1"
-- permissions = "network, active-tick, intents"
-- option_caption = "on|off"

-- Wikimedia Commons' picture of the day, cropped to the panel: in colour, or dithered in Mono's one ink.
-- One small download a day; tap it to open the picture's page.
local SOFT = "#99e8e8e8"

-- the panel's own shape (its cells need not be square), 128 dots on the short side, to fill it edge to edge
local function frame()
  local s = ui:size()
  if s.w >= s.h then return math.min(256, 128 * s.w // s.h), 128 end
  return 128, math.min(256, 128 * s.h // s.w)
end

local function today() return os.date("%Y-%m-%d") end
local data
local failed

local function draw()
  local w, h = frame()
  local ops = {}
  if data and data.url then
    -- edge to edge over the whole panel, with the picture's name along the bottom
    local caption = ui:option("caption") ~= "off" and data.name:upper():gsub("[^%w%s%-%.,']", "") or nil
    ops[#ops + 1] = {"image", data.url, 0, 0, w, h, fill = true, caption = caption}
  else
    ops[#ops + 1] = {"text", w // 2, h // 2 - 3, ui:preview() and "PICTURE OF THE DAY" or failed or "LOADING", SOFT, align = "center"}
  end
  ui:layout({type = "canvas", w = w, h = h, draw = ops})
end

function on_network_result_potd(body, code)
  local d = code == 200 and json:decode(body)
  local pages = d and d.query and d.query.pages
  local p = pages and pages[1]
  local info = p and p.imageinfo and p.imageinfo[1]
  if not info or not info.thumburl then failed = "NO PICTURE (" .. code .. ")"; draw(); return end
  local meta = info.extmetadata or {}
  local name = (meta.ObjectName and meta.ObjectName.value) or p.title:gsub("^File:", ""):gsub("%.%w+$", "")
  data = {url = info.thumburl, page = info.descriptionurl or "", name = name:gsub("<[^>]+>", "")}
  prefs.data = json:encode(data)
  prefs.day = today()
  draw()
end

local function refresh()
  if ui:preview() then draw(); return end
  if not data and prefs.data and prefs.day == today() then data = json:decode(prefs.data) end
  draw()
  if prefs.day ~= today() then
    http:get("https://commons.wikimedia.org/w/api.php?action=query&generator=images&titles=Template:Potd/" .. today() ..
      "&prop=imageinfo&iiprop=url%7Cextmetadata&iiextmetadatafilter=ObjectName&iiurlwidth=512&format=json&formatversion=2", "potd")
  end
end

function on_network_error_potd() failed = "OFFLINE"; draw() end

function on_load() ui:set_tick(1800); refresh() end
function on_resume() refresh() end
function on_tick() refresh() end
function on_touch(x, y, kind) if kind == "tap" and data and data.page ~= "" then system:open_url(data.page) end end

-- name = "Notifications"
-- type = "module"
-- retui = "1"
-- permissions = "notifications-read, active-tick"
-- option_face = "feed|counts"

-- the lines the host says fit, or about five a grid row before it knows
local function lines() local s = ui:size(); return s.lines or s.rows * 5 end

-- app names stay short so the message keeps the room
local function app_name(app)
  app = string.lower(app)
  if utf8.len(app) and utf8.len(app) > 10 then app = app:sub(1, utf8.offset(app, 10) - 1) .. "…" end
  return app
end

-- "new" means it arrived after the visit before this one
local function since() return tonumber(prefs.prev_seen or "0") or 0 end

local function feed(list)
  local rows, max, fresh = {}, lines() - 1, since()
  for i, n in ipairs(list) do
    if #rows >= max then
      rows[#rows + 1] = {type = "text", text = "+ " .. (#list - i + 1) .. " more · swipe a row to clear", color = "soft"}
      break
    end
    local what = n.title
    if n.text ~= "" then what = (what ~= "" and (what .. ": ") or "") .. n.text end
    rows[#rows + 1] = {type = "row", action = "open:" .. n.key, swipe = "clear:" .. n.key, children = {
      {text = n.time > fresh and "•" or " ", color = "accent"},
      {text = os.date("%H:%M", math.floor(n.time)), color = "soft"},
      {text = app_name(n.app), color = "accent"},
      {text = what}}}
  end
  ui:layout({type = "column", children = rows})
end

local function counts(list)
  local by, order = {}, {}
  for _, n in ipairs(list) do
    if not by[n.app] then by[n.app] = {count = 0, newest = n}; order[#order + 1] = n.app end
    by[n.app].count = by[n.app].count + 1
  end
  local rows = {{type = "text", text = #list .. " unread", color = "soft"}}
  for _, app in ipairs(order) do
    if #rows >= lines() then break end
    local a = by[app]
    rows[#rows + 1] = {type = "row", action = "open:" .. a.newest.key, children = {
      {text = string.format("%2d", a.count), color = "accent"},
      {text = app_name(app), grow = true},
      {text = os.date("%H:%M", math.floor(a.newest.time)), color = "soft", grow = false}}}
  end
  ui:layout({type = "column", children = rows})
end

local function draw()
  if not notifications:allowed() then
    ui:layout({type = "column", children = {
      {type = "text", text = "needs notification access", color = "soft"},
      {type = "text", text = "tap to allow", color = "accent", action = "allow"}}})
    return
  end
  local list = notifications:list()
  if #list == 0 then
    ui:layout({type = "column", children = {{type = "text", text = "no notifications", color = "soft"}}})
    return
  end
  if ui:option("face") == "counts" then counts(list) else feed(list) end
end

function on_load() ui:set_tick(5); draw() end
function on_resume()
  prefs.prev_seen = prefs.seen or tostring(os.time())
  prefs.seen = tostring(os.time())
  draw()
end
function on_tick() draw() end

function on_action(value)
  if value == "allow" then notifications:allow(); return end
  local verb, key = value:match("^(%a+):(.+)$")
  if verb == "open" then notifications:open(key) elseif verb == "clear" then notifications:clear(key) end
  draw()
end

-- name = "Calendar"
-- type = "module"
-- retui = "1"
-- permissions = "calendar, active-tick"
-- option_face = "agenda|month|next"

local SOFT = "#99e8e8e8"

-- the lines the host says fit, or about five a grid row before it knows
local function lines() local s = ui:size(); return s.lines or s.rows * 5 end

local function day_key(t) return os.date("%Y%m%d", t) end

local function day_label(t)
  local today, tomorrow = day_key(os.time()), day_key(os.time() + 86400)
  local key = day_key(t)
  local name = string.lower(os.date("%a %d %b", math.floor(t)))
  if key == today then return "today · " .. name end
  if key == tomorrow then return "tomorrow · " .. name end
  return name
end

local function no_access()
  ui:layout({type = "column", children = {
    {type = "text", text = "needs calendar access", color = "soft"},
    {type = "text", text = "tap to allow", color = "accent", action = "allow"}}})
end

local function agenda()
  local items = {}
  for _, e in ipairs(calendar:events(7)) do items[#items + 1] = {at = e.begin, event = e} end
  for _, r in ipairs(calendar:reminders()) do items[#items + 1] = {at = r.at, reminder = r} end
  table.sort(items, function(a, b)
    if day_key(a.at) ~= day_key(b.at) then return a.at < b.at end
    -- reminders count as timed, so the order stays consistent both ways
    local ad, bd = (a.event and a.event.all_day) or false, (b.event and b.event.all_day) or false
    if ad ~= bd then return not ad end -- timed first, then all-day
    return a.at < b.at
  end)
  local rows, day = {}, nil
  local max = lines()
  for _, item in ipairs(items) do
    if #rows >= max - 1 then break end
    local key = day_key(item.at)
    if key ~= day then
      day = key
      rows[#rows + 1] = {type = "text", text = day_label(item.at), color = "accent"}
    end
    if item.event then
      local e = item.event
      local title = e.title ~= "" and e.title or "(untitled)"
      if e.location ~= "" and ui:size().cols >= 4 then title = title .. " · " .. e.location end
      rows[#rows + 1] = {type = "row", action = "open:" .. string.format("%d", e.id), children = {
        {text = e.all_day and "all day" or os.date("%H:%M", math.floor(e.begin)), color = e.all_day and "soft" or "fg"},
        {text = title}}}
    else
      rows[#rows + 1] = {type = "row", children = {
        {text = os.date("%H:%M", math.floor(item.at)) .. " rem", color = "soft"},
        {text = item.reminder.title, color = "soft"}}}
    end
  end
  if #rows == 0 then rows = {{type = "text", text = "nothing in the next 7 days", color = "soft"}} end
  ui:layout({type = "column", children = rows})
end

local function frame()
  local s = ui:size()
  local w, h = 64, 64
  if s.cols > s.rows then w = 64 * s.cols // s.rows elseif s.rows > s.cols then h = 64 * s.rows // s.cols end
  return w, h
end

local MONTHS = {"JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"}

local function month()
  local w, h = frame()
  local now = os.date("*t")
  local first = os.time({year = now.year, month = now.month, day = 1, hour = 12})
  local offset = (os.date("*t", first).wday + 5) % 7 -- Monday first
  local days = 28
  while days < 31 and os.date("*t", first + days * 86400).month == now.month do days = days + 1 end
  local busy = {}
  for _, e in ipairs(calendar:events(days)) do
    local t = os.date("*t", math.floor(e.begin))
    if t.month == now.month then busy[t.day] = true end
  end
  local x0, y0 = w // 2 - 32, h // 2 - 32
  local ops = {{"text", x0 + 32, y0 + 1, MONTHS[now.month] .. " " .. now.year, "accent", align = "center"}}
  for i, d in ipairs({"M", "T", "W", "T", "F", "S", "S"}) do ops[#ops + 1] = {"text", x0 + 5 + (i - 1) * 9, y0 + 9, d, SOFT} end
  for d = 1, days do
    local k = offset + d - 1
    local c, r = k % 7, k // 7
    local x, y = x0 + 3 + c * 9 + (d < 10 and 2 or 0), y0 + 17 + r * 8
    if d == now.day then
      ops[#ops + 1] = {"fill", x0 + 2 + c * 9, y - 1, 9, 7, "accent"}
      ops[#ops + 1] = {"text", x, y, tostring(d), "#ff1b2410"}
    else
      ops[#ops + 1] = {"text", x, y, tostring(d), c >= 5 and SOFT or "fg"}
      if busy[d] then ops[#ops + 1] = {"pixel", x0 + 6 + c * 9, y + 6, "accent"} end
    end
  end
  ui:layout({type = "canvas", w = w, h = h, draw = ops})
end

local function span(seconds)
  local m = math.max(0, seconds // 60)
  if m < 60 then return m .. "M" end
  if m < 48 * 60 then return (m // 60) .. "H" end
  return (m // 1440) .. "D"
end

local function next_face()
  local now = os.time()
  local nxt
  for _, e in ipairs(calendar:events(30)) do
    if not e.all_day and e.begin > now then nxt = e; break end
  end
  if not nxt then
    ui:layout({type = "column", children = {{type = "text", text = "nothing coming up", color = "soft"}}})
    return
  end
  local left = nxt.begin - now
  local w = 64
  ui:layout({type = "column", children = {
    {type = "canvas", w = w, h = 40, weight = 2, draw = {
      {"text", 2, 2, "NEXT IN", SOFT},
      {"text", 2, 10, span(left), "fg", size = 4},
      {"bar", 2, 34, 60, 3, 1 - math.min(left, 3600) / 3600, "accent", "dim"}}},
    {type = "text", text = nxt.title ~= "" and nxt.title or "(untitled)", action = "open:" .. string.format("%d", nxt.id)},
    {type = "text", color = "soft", text = os.date("%H:%M", math.floor(nxt.begin)) .. (nxt.location ~= "" and (" · " .. nxt.location) or "")}}})
end

local function draw()
  if not calendar:allowed() then no_access(); return end
  local face = ui:option("face")
  if face == "month" then month() elseif face == "next" then next_face() else agenda() end
end

function on_load() ui:set_tick(60); draw() end
function on_resume() draw() end
function on_tick() draw() end
function on_touch(x, y, kind) if kind == "tap" then calendar:open(-1) end end
function on_action(value)
  if value == "allow" then calendar:allow(); return end
  local id = value:match("^open:(%-?%d+)$")
  if id then calendar:open(tonumber(id)) end
  draw()
end

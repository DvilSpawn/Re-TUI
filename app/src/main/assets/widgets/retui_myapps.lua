-- name = "My apps"
-- type = "module"
-- retui = "1"
-- permissions = "apps"
-- option_group = "text:home"

-- The apps you pick, nothing chosen for you. They live in a launcher group (the `group` command's), so
-- `group -add home <app>` fills it too. Tap a chip to open it, hold it to move or remove it (tap it again when done), "+ add" to pick by letter.
local SAMPLE = {"Signal", "Maps", "Camera", "Spotify", "Termux"}
local members, all = {}, nil
local mode, sel, letter, page = "list", nil, nil, 1

local function lines() local s = ui:size(); return s.lines or s.rows * 5 end
local function group()
  local g = ui:option("group") or "home"
  if g == "" or g:find("%s") then return "home" end
  return g
end

local function load()
  if ui:preview() then
    members = {}
    for i, name in ipairs(SAMPLE) do members[i] = {label = name, id = name} end
    return
  end
  members = apps.group(group())
end

local function have(label)
  for _, m in ipairs(members) do if m.label == label then return true end end
  return false
end

-- apps not in the group yet, filtered by the first letter ("#" for anything else)
local function candidates(first)
  if not all then all = ui:preview() and {} or apps.list(0) end
  local out = {}
  for _, a in ipairs(all) do
    local c = a.label:sub(1, 1):upper()
    if not c:match("%a") then c = "#" end
    if (not first or c == first) and not have(a.label) then out[#out + 1] = a end
  end
  return out
end

local function text(t, action, color, hold)
  return {type = "text", text = t, action = action, color = color, hold = hold}
end
local function button(t, action) return {text = t, action = action, button = true, grow = false} end

local function pager(count, per)
  local pages = math.max(1, math.ceil(count / per))
  if page > pages then page = pages end
  return pages, (page - 1) * per
end

local function draw()
  local rows, room = {}, math.max(2, lines())
  if mode == "letters" then
    local seen, letters = {}, {}
    for _, a in ipairs(candidates(nil)) do
      local c = a.label:sub(1, 1):upper()
      if not c:match("%a") then c = "#" end
      if not seen[c] then seen[c] = true; letters[#letters + 1] = c end
    end
    table.sort(letters)
    local per = 7
    for i = 1, #letters, per do
      local cells = {}
      for j = i, math.min(i + per - 1, #letters) do cells[#cells + 1] = {text = letters[j], action = "letter:" .. letters[j], grow = true} end
      for _ = #cells + 1, per do cells[#cells + 1] = {text = "", grow = true} end
      rows[#rows + 1] = {type = "row", children = cells}
    end
    if #letters == 0 then rows[#rows + 1] = text("every app is in already", nil, "soft") end
    rows[#rows + 1] = {type = "row", children = {button("cancel", "list")}}
  elseif mode == "pick" then
    local list = candidates(letter)
    local per = math.max(1, room - 2) -- the button row is about two lines tall
    local pages, skip = pager(#list, per)
    for i = skip + 1, math.min(skip + per, #list) do rows[#rows + 1] = text("+ " .. list[i].label, "add:" .. i, nil) end
    if #list == 0 then rows[#rows + 1] = text("nothing left under " .. letter, nil, "soft") end
    local bar = {button("letters", "letters")}
    if pages > 1 then bar[#bar + 1] = button("more", "next") end
    bar[#bar + 1] = button("done", "list")
    rows[#rows + 1] = {type = "row", children = bar}
  else
    if #members == 0 then
      rows[#rows + 1] = text("no apps yet", nil, "soft")
      rows[#rows + 1] = text("pick the ones you want", nil, "soft")
    else
      local chips = {}
      for i, m in ipairs(members) do chips[i] = {text = (sel == i and "• " or "") .. m.label, action = "open:" .. i, hold = "hold:" .. i} end
      rows[#rows + 1] = {type = "chips", items = chips}
    end
    if sel and members[sel] then
      -- short labels: the row has to fit a two-cell tile; tapping the held chip again finishes
      rows[#rows + 1] = {type = "row", children = {button("‹", "up"), button("›", "down"), button("×", "remove")}}
    else
      rows[#rows + 1] = text("+ add", "letters", "accent")
    end
  end
  ui:layout({type = "column", children = rows})
end

local function move(by)
  local j = sel + by
  if j < 1 or j > #members then return end
  if not ui:preview() then apps.group_move(group(), members[sel].id, by) end
  members[sel], members[j] = members[j], members[sel]
  sel = j
end

function on_load() load(); draw() end
function on_resume() if mode == "list" and not sel then load() end; draw() end

function on_action(value)
  local i = tonumber(value:match(":(%d+)$") or "")
  if value == "list" then mode, sel, page = "list", nil, 1; load()
  elseif value == "letters" then mode, sel, page = "letters", nil, 1
  elseif value == "next" then page = page + 1
    if (page - 1) * math.max(1, lines() - 2) >= #candidates(letter) then page = 1 end
  elseif value:match("^letter:") then mode, letter, page = "pick", value:sub(8), 1
  elseif value:match("^open:") and members[i] then
    if sel then sel = sel ~= i and i or nil -- while one is held, a tap picks another; the same one finishes
    elseif not ui:preview() then apps.open(members[i].id) end
  elseif value:match("^hold:") and members[i] then sel = i
  elseif value == "up" and sel then move(-1)
  elseif value == "down" and sel then move(1)
  elseif value == "remove" and sel then
    if not ui:preview() then apps.group_remove(group(), members[sel].id) end
    table.remove(members, sel); sel = nil
  elseif value:match("^add:") then
    local a = candidates(letter)[i]
    if a then
      if not ui:preview() then apps.group_add(group(), a.component) end
      members[#members + 1] = {label = a.label, id = a.component}
    end
    if #candidates(letter) == 0 then mode, page = "letters", 1 end
  end
  draw()
end

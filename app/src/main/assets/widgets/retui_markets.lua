-- name = "Markets"
-- type = "module"
-- retui = "1"
-- permissions = "network, active-tick"
-- option_face = "crypto|rates"
-- option_coins = "text:bitcoin,ethereum,solana"
-- option_currency = "text:USD"
-- option_rates = "text:EUR,GBP,JPY"

-- Coin prices with the day's change (CoinGecko), or exchange rates against your currency (open.er-api.com).
-- Both are free and need no key; prices refresh every 15 minutes, rates once an hour.
local SYMBOLS = {bitcoin = "BTC", ethereum = "ETH", solana = "SOL", dogecoin = "DOGE", cardano = "ADA", ripple = "XRP",
  litecoin = "LTC", monero = "XMR", tether = "USDT", polkadot = "DOT", tron = "TRX", chainlink = "LINK"}
local SAMPLE = {crypto = {{"BTC", 97120.5, 1.8}, {"ETH", 3604.2, -0.6}, {"SOL", 212.9, 3.1}},
  rates = {{"EUR", 0.9512}, {"GBP", 0.7931}, {"JPY", 151.22}}, base = "USD"}

-- the lines the host says fit, or about five a grid row before it knows
local function lines() local s = ui:size(); return s.lines or s.rows * 5 end

local function money(v)
  if v >= 1000 then
    local s = string.format("%.0f", v):reverse():gsub("(%d%d%d)", "%1,"):reverse()
    return (s:gsub("^,", ""))
  elseif v >= 1 then return string.format("%.2f", v) else return string.format("%.4f", v) end
end

local data

local function list(text)
  local out = {}
  for part in (text or ""):gmatch("[^,%s]+") do out[#out + 1] = part end
  return out
end

local function draw()
  if not data then return end
  local base = (ui:option("currency") or "USD"):upper()
  local rows = {}
  if ui:option("face") == "rates" then
    rows[1] = {type = "text", text = "1 " .. (data.base or base) .. " =", color = "soft"}
    for _, r in ipairs(data.rates or {}) do
      if #rows >= lines() then break end
      rows[#rows + 1] = {type = "row", children = {{text = r[1], color = "accent"}, {text = money(r[2]), grow = false}}}
    end
  else
    for _, c in ipairs(data.crypto or {}) do
      if #rows >= lines() then break end
      local change = c[3] or 0
      rows[#rows + 1] = {type = "row", children = {{text = c[1], color = "accent"}, {text = money(c[2]), grow = true},
        {text = string.format("%+.1f%%", change), color = change < 0 and "soft" or "fg", grow = false}}}
    end
    rows[#rows + 1] = {type = "text", text = "in " .. base .. " · 24h change", color = "soft"}
  end
  ui:layout({type = "column", children = rows})
end

local function key() return ui:option("face") .. ui:option("coins") .. ui:option("currency") .. ui:option("rates") end

local function store()
  prefs.data = json:encode(data)
  prefs.at = tostring(os.time())
  prefs.key = key()
  draw()
end

function on_network_result_crypto(body, code)
  local d = code == 200 and json:decode(body)
  if not d then return end
  local cur = (ui:option("currency") or "USD"):lower()
  local out = {}
  for _, id in ipairs(list(ui:option("coins"))) do
    local p = d[id:lower()]
    if p and p[cur] then out[#out + 1] = {SYMBOLS[id:lower()] or id:upper():sub(1, 5), p[cur], p[cur .. "_24h_change"] or 0} end
  end
  data = {crypto = out, rates = data and data.rates, base = data and data.base}
  store()
end

function on_network_result_rates(body, code)
  local d = code == 200 and json:decode(body)
  if not d or not d.rates then return end
  local out = {}
  for _, c in ipairs(list(ui:option("rates"))) do
    local v = d.rates[c:upper()]
    if v then out[#out + 1] = {c:upper(), v} end
  end
  data = {crypto = data and data.crypto, rates = out, base = d.base_code}
  store()
end

local function refresh()
  if ui:preview() then data = SAMPLE; draw(); return end
  if not data and prefs.data and prefs.key == key() then data = json:decode(prefs.data) end
  draw()
  local age = os.time() - (tonumber(prefs.at or "0") or 0)
  local rates = ui:option("face") == "rates"
  if prefs.key ~= key() or age > (rates and 3600 or 900) then
    local cur = (ui:option("currency") or "USD"):upper()
    if rates then http:get("https://open.er-api.com/v6/latest/" .. cur:gsub("[^%a]", ""), "rates")
    else http:get("https://api.coingecko.com/api/v3/simple/price?ids=" .. table.concat(list(ui:option("coins")), ",") ..
      "&vs_currencies=" .. cur:lower() .. "&include_24hr_change=true", "crypto") end
  end
end

function on_load()
  ui:set_tick(900)
  if not prefs.data and not ui:preview() then ui:layout({type = "column", children = {{type = "text", text = "loading…", color = "soft"}}}) end
  refresh()
end
function on_resume() refresh() end
function on_tick() refresh() end

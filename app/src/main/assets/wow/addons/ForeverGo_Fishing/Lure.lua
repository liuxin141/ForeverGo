local ns = ForeverGoUI
if not (ns and ns.app and ns.app.fishing) then return end
-- One tap puts the strongest lure the character can use on the pole: the secure button uses the item and names the main hand as its target.
-- With a lure on, without one, without the pole or in a fight the tap does nothing. The time left is the game's own cooldown display.
local Row = ns.FishRow
local T, root = Row.T, Row.root
local MAIN, HEAD, HAT, ICON = 16, 1, 259846, 134335

-- Strongest first, by the client's tables: +100, +75, +75, +60, +50, +50. The hat puts on +25 and is not used up, so before the others with +25.
local LURES = { 6533, 7307, 6532, 291005, 6530, 6811, HAT, 6529, 268880 }
-- How long one lasts in seconds, by its enchant: +100 and +60 half as long as the rest.
local LASTS, SHORT = 600, { [266] = 300, [8773] = 300 }

local button = Row.Button("ForeverGoFishingLure", 2)
button:SetAttribute("target-slot", MAIN)
local cooldown = CreateFrame("Cooldown", nil, button, "CooldownFrameTemplate")
cooldown:EnableMouse(false)
ns.Slot.Cooldown(button, cooldown, 3, true)

local function enchant() return C_PaperDollInfo.GetTemporaryEnchantmentInfo(MAIN) end

-- The hat only from the head: a secure button would put on one from the bags.
local function pick()
	for _, id in ipairs(LURES) do
		local there = id == HAT and GetInventoryItemID("player", HEAD) == HAT or id ~= HAT and C_Item.GetItemCount(id) > 0
		if there and C_Item.IsUsableItem(id) then return id end
	end

	return nil
end

local picked, on, ends
local function refresh()
	if not ns.Fishing() then return end

	local info, pole = enchant(), Row.PoleOn()
	picked, on = pick(), pole and info ~= nil
	local ready = picked and pole and not on
	button:SetAttribute("type", ready and "item" or nil)
	button:SetAttribute("item", ready and (picked == HAT and tostring(HEAD) or "item:" .. picked) or nil)
	button.icon:SetTexture(picked and C_Item.GetItemIconByID(picked) or ICON)
	button.icon:SetDesaturated(not (on or ready))
	local left = on and info.hasExpirationTime and info.remainingTimeMs / 1000 or 0
	local lasts = on and math.max(SHORT[info.enchantID] or LASTS, left) or 0
	if left > 0 then ends = GetTime() + left end
	ns.Slot.SetCooldown(cooldown, left > 0 and GetTime() + left - lasts or 0, left > 0 and lasts or 0)
end

button:SetScript("PreClick", function()
	if InCombatLockdown() then return Row.Log("refused: lure in a fight") end

	refresh()
	if on then return Row.Log("refused: a lure is on") end
	if not Row.PoleOn() then return Row.Refuse(T.noPole, "lure without the pole") end
	if not picked then return Row.Refuse(T.noLure, "no lure") end

	Row.Log("lure " .. picked)
end)
SecureHandlerWrapScript(button, "OnClick", root, "if PlayerInCombat() then return false end")

-- Once when the time of the lure is over. A pole taken off with its lure on is no end of it, and says nothing.
ns.Listen("WEAPON_ENCHANT_CHANGED", function()
	if not ends or enchant() then return end

	if ns.Fishing() and Row.PoleOn() and GetTime() >= ends - 5 then Row.Notice(T.lureOff) end
	ends = nil
end)

-- A lure takes seconds to put on. Until then the main button's cast does nothing, so a tap there can't break it off.
local cast, putting = _G.ForeverGoFishingKey, false
local function hold(now)
	if putting == now or InCombatLockdown() then return end

	putting = now
	cast:SetAttribute("type", not now and "macro" or nil)
end
ns.Listen("UNIT_SPELLCAST_START", function(unit, _, spell)
	if unit ~= "player" or not ns.Fishing() or InCombatLockdown() then return end

	for _, id in ipairs(LURES) do
		if select(2, C_Item.GetItemSpell(id)) == spell then return hold(true) end
	end
end)
local function free() hold(false) end
ns.Listen("UNIT_SPELLCAST_STOP", function(unit) if unit == "player" then free() end end)
-- Before the fight locks the button, and on every way out.
for _, event in ipairs({ "PLAYER_REGEN_DISABLED", "PLAYER_REGEN_ENABLED", "FWT_TURN", "PLAYER_ENTERING_WORLD" }) do ns.Listen(event, free) end

for _, event in ipairs({ "FWT_READY", "FWT_SCREEN", "FWT_ENABLED", "PLAYER_ENTERING_WORLD", "WEAPON_ENCHANT_CHANGED", "BAG_UPDATE_DELAYED", "PLAYER_EQUIPMENT_CHANGED", "SKILL_LINES_CHANGED" }) do
	ns.Listen(event, function() ns.AfterCombat("fishing:lure", refresh) end)
end

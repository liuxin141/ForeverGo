local ns = ForeverGoUI
if not (ns and ns.app and ns.app.fishing) then return end
-- One tap eats one cooked fish that raises Fishing. With the bonus on, while eating, without such food or in a fight the tap does nothing.
-- The button is there only when the player had some as the mode opened, so the row never changes while fishing.
local Row = ns.FishRow
local T, root = Row.T, Row.root
-- By the client's tables all of them give the same bonus (BONUS), after ten seconds of eating. The simplest food first.
local FOODS, BONUS, ICON = { 6316, 5476, 4593, 4594, 13930, 8957 }, 1249521, 133906

local button = Row.Button("ForeverGoFishingFood", 3)
local cooldown = CreateFrame("Cooldown", nil, button, "CooldownFrameTemplate")
cooldown:EnableMouse(false)
ns.Slot.Cooldown(button, cooldown, 3, true)

local function pick()
	for _, id in ipairs(FOODS) do if C_Item.GetItemCount(id) > 0 and C_Item.IsUsableItem(id) then return id end end
	return nil
end

local function aura(spell) return spell and C_UnitAuras.GetPlayerAuraBySpellID(spell) or nil end
local function eating()
	for _, id in ipairs(FOODS) do if aura((select(2, C_Item.GetItemSpell(id)))) then return true end end
	return false
end

local picked, busy
local function refresh()
	if not (ns.Fishing() and Row.food) then return end

	local bonus = aura(BONUS)
	picked, busy = pick(), bonus ~= nil or eating()
	local ready = picked and not busy
	button:SetAttribute("type", ready and "item" or nil)
	button:SetAttribute("item", ready and "item:" .. picked or nil)
	button.icon:SetTexture(picked and C_Item.GetItemIconByID(picked) or ICON)
	button.icon:SetDesaturated(not (picked or busy))
	local lasts = bonus and bonus.duration or 0
	ns.Slot.SetCooldown(cooldown, bonus and bonus.expirationTime - lasts or 0, lasts)
end

button:SetScript("PreClick", function()
	if InCombatLockdown() then return Row.Log("refused: food in a fight") end

	refresh()
	if busy then return Row.Log("refused: food is on") end
	if not picked then return Row.Refuse(T.noFood, "no food") end

	Row.Log("food " .. picked)
end)
SecureHandlerWrapScript(button, "OnClick", root, "if PlayerInCombat() then return false end")

local function decide() Row.food = pick() ~= nil end
decide()
ns.Listen("FWT_TURN", decide)

local function later() ns.AfterCombat("fishing:food", refresh) end
for _, event in ipairs({ "FWT_READY", "FWT_SCREEN", "FWT_ENABLED", "PLAYER_ENTERING_WORLD", "BAG_UPDATE_DELAYED" }) do ns.Listen(event, later) end
ns.Listen("UNIT_AURA", function(unit) if unit == "player" and ns.Fishing() then later() end end)

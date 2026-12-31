local ns = ForeverGoUI
if not (ns and ns.app and ns.app.fishing) then return end
-- The switch between the player's own gear and the fishing pole, hat, gloves and boots, and the question about it when the fishing screen comes and goes.
--
-- Only a tap equips: the switch and the question's first button run the same macro, written out of a fight.
-- What the hands held is saved per character right before the pole goes on (ns.char.fishGear: main, off = item links, on = the pole was seen
-- worn, keep = the player said no on leaving) and forgotten once both are back, or when the player puts on something else. The same for
-- each piece of armour (armor[slot]: old, piece = item links, on = the piece was seen worn). A piece for an empty slot is not saved: a
-- macro can't take anything off, so it stays on.
-- In a fight normal code can't write a macro, so a tap there turns the switch to its other macro in restricted code.
-- The game changes no armour in a fight, so only the macro of a tap outside one has it.
local Row = ns.FishRow
local T, root, log = Row.T, Row.root, Row.Log
local MAIN, OFF, WEAPON, POLE = 16, 17, 2, 20
local ARMOR, EQUIP_LOC = { 1, 8, 10 }, { INVTYPE_HEAD = 1, INVTYPE_FEET = 8, INVTYPE_HAND = 10 }
-- Fishing hats and boots whose tooltip may not say a number, by the client's tables.
local KNOWN = { [7996] = true, [19969] = true, [19972] = true, [259846] = true, [276272] = true }
local POLE_ICON, WEAPON_ICON = [[Interface\Icons\INV_Fishingpole_02]], [[Interface\Icons\INV_Sword_04]]

local function worn(slot) return GetInventoryItemLink("player", slot) end
local function idOf(link) return link and tonumber(link:match("item:(%d+)")) end

-- An item with its enchant, gems and suffix. What follows in a link changes with the player's level.
local FIELDS = "item" .. (":[^:|]*"):rep(7)
local function key(link) return link and (link:match(FIELDS) or link:match("item:%d+")) end

local function isPole(link)
	if not link then return false end

	local class, sub = select(6, C_Item.GetItemInfoInstant(idOf(link)))
	return class == WEAPON and sub == POLE
end

function Row.PoleOn() return isPole(worn(MAIN)) end

local function scan(each)
	for bag = 0, NUM_BAG_SLOTS or 4 do
		for slot = 1, C_Container.GetContainerNumSlots(bag) do
			local info = C_Container.GetContainerItemInfo(bag, slot)
			if info then each(info.hyperlink, bag, slot) end
		end
	end
end

-- The Fishing an item gives, by its tooltip: "Equip: ... Fishing ... 20", or "+20 Fishing". anyEquip: a number after "Equip:" is enough.
local function bonus(data, anyEquip)
	local best = 0
	local onEquip, name = ITEM_SPELL_TRIGGER_ONEQUIP, Row.Spell()
	for _, line in ipairs(data and data.lines or {}) do
		local text = line.leftText or ""
		local named = name and text:find(name, 1, true)
		local n = onEquip and text:find(onEquip, 1, true) and (anyEquip or named) and text:match("%d+") or named and text:match("%+(%d+)")
		best = math.max(best, tonumber(n) or 0)
	end

	return best
end

local function armorBonus(link, data) return link and math.max(bonus(data), KNOWN[idOf(link)] and 1 or 0) or 0 end

local function pieces() return ns.char.fishGear and ns.char.fishGear.armor or {} end

-- The best hat, boots and gloves in the bags, by slot, where they give more than what is worn. Not over a piece that is on already.
local function findPieces()
	local found, most = {}, {}
	for _, slot in ipairs(ARMOR) do most[slot] = armorBonus(worn(slot), C_TooltipInfo.GetInventoryItem("player", slot)) end
	scan(function(link, bag, at)
		local slot = EQUIP_LOC[(select(4, C_Item.GetItemInfoInstant(idOf(link))))]
		if not slot or pieces()[slot] and pieces()[slot].on then return end

		local gives = armorBonus(link, C_TooltipInfo.GetBagItem(bag, at))
		if gives > most[slot] then found[slot], most[slot] = { old = worn(slot), piece = link }, gives end
	end)

	return found
end

local function findPole()
	local best, most
	scan(function(link, bag, slot)
		if not isPole(link) then return end

		local gives = bonus(C_TooltipInfo.GetBagItem(bag, slot), true)
		if not best or gives > most then best, most = link, gives end
	end)

	return best
end

-- A bag for anything, not a quiver.
function Row.FreeSlot()
	for bag = 0, NUM_BAG_SLOTS or 4 do
		local free, family = C_Container.GetContainerNumFreeSlots(bag)
		if free > 0 and (family or 0) == 0 then return true end
	end

	return false
end

-- used: the places in the bags that are taken, for a macro that runs right away: it names the exact place, so of two alike each hand gets
-- its own. Without it by name: what is in which place may change before the tap.
local function equip(slot, link, used)
	if not link then return nil end

	local place
	if used then
		scan(function(one, bag, at)
			local here = bag .. " " .. at
			if place or used[here] or key(one) ~= key(link) then return end

			place, used[here] = here, true
		end)
	end
	local name = link:match("%[(.-)%]")
	return ("/equipslot %d %s"):format(slot, place or name and name ~= "" and name or "item:" .. idOf(link))
end
local function weapons(main, off, used)
	local lines = {}
	lines[1] = equip(MAIN, main, used)
	lines[#lines + 1] = equip(OFF, off, used)
	return #lines > 0 and table.concat(lines, "\n") or nil
end

-- The lines for the armour: which = "piece" puts the found ones on, "old" the player's own ones back.
local function armor(list, which, used)
	local lines = {}
	for _, slot in ipairs(ARMOR) do lines[#lines + 1] = list[slot] and equip(slot, list[slot][which], used) end
	return #lines > 0 and table.concat(lines, "\n") or nil
end
local function join(a, b) return a and b and a .. "\n" .. b or a or b end

-- The first piece of armour that is on for fishing: its own old one is still to come back.
local function pending()
	for _, slot in ipairs(ARMOR) do if pieces()[slot] and pieces()[slot].on then return pieces()[slot] end end
	return nil
end

local function prune()
	local saved = ns.char.fishGear
	if saved.armor and not next(saved.armor) then saved.armor = nil end
	if not (saved.main or saved.off or saved.armor) then ns.char.fishGear = nil end
end
local function forgetHands(why)
	log(why)
	local saved = ns.char.fishGear
	saved.main, saved.off, saved.on = nil, nil, nil
end

-- What the saved weapons are worth after a change of what is worn.
local function settleHands(saved)
	local main, off = worn(MAIN), worn(OFF)
	if isPole(main) then saved.on = true return end
	if not saved.on then return end

	local mainBack, offBack = key(main) == key(saved.main), key(off) == key(saved.off)
	if mainBack and offBack then return forgetHands("weapons are back") end
	if main and not mainBack or off and not offBack then forgetHands("other weapons put on by hand, saved ones forgotten") end
end
-- The same for the armour. In a fight too: it only reads.
local function settle()
	local saved = ns.char and ns.char.fishGear
	if not saved then return end

	settleHands(saved)
	for _, slot in ipairs(ARMOR) do
		local entry, now = pieces()[slot], key(worn(slot))
		if entry and now == key(entry.piece) then
			entry.on = true
		elseif entry and entry.on and now then
			log(("slot %d %s"):format(slot, now == key(entry.old) and "is back" or "changed by hand, forgotten"))
			saved.armor[slot] = nil
		end
	end
	if saved.on or not saved.main and not saved.off then prune() end
end

-- Sold, banked or mailed.
local function dropGone()
	local saved = ns.char and ns.char.fishGear
	if not saved then return end

	local have, any = {}, false
	local function count(link) have[key(link)] = (have[key(link)] or 0) + 1 end
	scan(function(link)
		count(link)
		any = true
	end)
	-- Bags the client has not read yet.
	if not any then return end

	for _, slot in ipairs({ MAIN, OFF, 1, 8, 10 }) do if worn(slot) then count(worn(slot)) end end
	-- Whether link is still there, once for each copy.
	local function there(link)
		local left = have[key(link)] or 0
		if left == 0 then log(("saved %s is no longer in the bags, forgotten"):format(idOf(link))) end
		have[key(link)] = left - 1
		return left > 0
	end
	if saved.on and saved.main and not there(saved.main) then saved.main = nil end
	if saved.on and saved.off and not there(saved.off) then saved.off = nil end
	for _, slot in ipairs(ARMOR) do
		local entry = pieces()[slot]
		if entry and entry.on and not there(entry.old) then saved.armor[slot] = nil end
	end
	prune()
end

local switch = Row.Button("ForeverGoFishingSwitch", 1)
root:SetFrameRef("switch", switch)

-- The question. Our own frame with the look of ns.Confirm, but its buttons are secure. LOW: under every window of the game.
local BOX = { w = 248, h = 104, pad = 14, button = 106, high = 36, up = 356 }
local box = CreateFrame("Frame", "ForeverGoFishingAsk", UIParent, "SecureHandlerBaseTemplate")
box:Hide()
box:SetFrameStrata("LOW")
box:SetFrameLevel(300)
box:EnableMouse(true)
box:SetSize(BOX.w, BOX.h)
CreateFrame("Frame", nil, box, "DialogBorderDarkTemplate"):SetAllPoints()
box.text = box:CreateFontString(nil, "ARTWORK", "GameFontHighlight")
box.text:SetPoint("TOP", 0, -BOX.pad - 4)
box.text:SetWidth(BOX.w - 2 * BOX.pad)
root:SetFrameRef("box", box)

local function choice(name, side)
	local button = CreateFrame("Button", name, box, "UIPanelButtonTemplate, SecureActionButtonTemplate")
	ns.Slotless.Release(button)
	button:SetSize(BOX.button, BOX.high)
	button:SetPoint(side < 0 and "BOTTOMLEFT" or "BOTTOMRIGHT", box, side < 0 and "BOTTOMLEFT" or "BOTTOMRIGHT", -side * BOX.pad, BOX.pad)
	return button
end
local yes, no = choice("ForeverGoFishingAskYes", -1), choice("ForeverGoFishingAskNo", 1)

-- now: what a tap puts on, "pole" or "weapons"; nil and why when it can't. The other macro waits for a tap in a fight.
-- used: see equip, for the tap that comes right now. Only that one has the armour, and with only armour to bring back, that is what it does.
local why, found
local function arm(used)
	local main, off = worn(MAIN), worn(OFF)
	local saved, on = ns.char.fishGear, isPole(main)
	local kind = box:IsShown() and box:GetAttribute("kind")
	local now, pole, back, more
	why, found = nil, nil
	if on then
		pole, back = main, saved and weapons(saved.main, saved.off, used)
		if back or pending() then now = "weapons" else why = "noWeapons" end
	elseif saved and saved.on then
		-- The game took one hand and refused the other: the next tap is for that one.
		now, pole, back = "weapons", findPole(), weapons(not main and saved.main, not off and saved.off, used)
	elseif used and pending() and kind ~= "enter" then
		now = "weapons"
	else
		pole, back = findPole(), weapons(main, off)
		if not pole then why = "noPole" elseif main and off and not Row.FreeSlot() then why = "full" else now = "pole" end
	end
	local macros = { pole = equip(MAIN, pole, used), weapons = back }
	if used and now == "weapons" then more = armor(pieces(), "old", used) end
	if used and now == "pole" then
		found = findPieces()
		more = armor(found, "piece", used)
	end
	local text = now and join(macros[now], more)
	switch:SetAttribute("now", now)
	switch:SetAttribute("pole", macros.pole)
	switch:SetAttribute("weapons", macros.weapons)
	local answers = text and now == (kind == "enter" and "pole" or "weapons")
	for button, does in pairs({ [switch] = text ~= nil and text ~= false, [yes] = answers }) do
		button:SetAttribute("type", does and "macro" or nil)
		button:SetAttribute("macrotext", does and text or nil)
	end
end

-- What a tap will put on.
local function paint(fight)
	local saved, on = ns.char and ns.char.fishGear, isPole(worn(MAIN))
	local piece = saved and pending()
	piece = piece and piece.old
	local link
	if saved and on then link = saved.main or saved.off or piece
	elseif saved and saved.on then link = not worn(MAIN) and saved.main or saved.off
	elseif not (fight or InCombatLockdown()) then link = piece end
	switch.icon:SetTexture(link and C_Item.GetItemIconByID(idOf(link)) or on and WEAPON_ICON or POLE_ICON)
	switch.icon:SetDesaturated(switch:GetAttribute("now") == nil)
end

-- "enter" or "leave" while there is something to ask.
local function question()
	if not ns.Session() then return nil end

	local saved, on = ns.char.fishGear, isPole(worn(MAIN))
	if ns.Fishing() then return not on and findPole() and "enter" or nil end
	return saved and not saved.keep and (on and saved.on or pending()) and "leave" or nil
end

local function place()
	box:SetScale(ns.Dp(1))
	box:ClearAllPoints()
	if ns.Fishing() then box:SetPoint("BOTTOM", UIParent, "BOTTOM", 0, BOX.up + ns.UprightExtra()) else box:SetPoint("CENTER", UIParent, "CENTER", 0, 40) end
end

local function refresh()
	if not ns.char or not (ns.Fishing() or ns.char.fishGear or box:IsShown()) then return end

	arm()
	paint()
	if box:IsShown() and question() ~= box:GetAttribute("kind") then box:Hide() end
end

-- Asked once for each change of the screen, and once after a UI load in landscape: the game may have been closed with the pole on.
local due, entered = not ns.Fishing(), false
local function ask()
	refresh()
	if not (due and entered) then return end

	due = false
	local kind = question()
	if not kind then return end

	local enter = kind == "enter"
	box:SetAttribute("kind", kind)
	box.text:SetText(enter and T.equipAsk or isPole(worn(MAIN)) and T.backAsk or T.gearAsk)
	yes:SetText(enter and T.equip or T.back)
	no:SetText(enter and T.later or T.keep)
	place()
	box:Show()
	arm()
	log("asked: " .. kind)
end

local function before(self)
	if not InCombatLockdown() then arm({}) end
	local now = switch:GetAttribute("now")
	if not now then return Row.Refuse(T[why], why) end

	if not self:GetAttribute("type") then return log("refused: armour in a fight") end

	local main, off = worn(MAIN), worn(OFF)
	if now == "pole" and not isPole(main) then
		local list = pieces()
		for slot, entry in pairs(found or {}) do
			log(("slot %d %s on, saved %s"):format(slot, tostring(idOf(entry.piece)), tostring(idOf(entry.old))))
			if entry.old then list[slot] = entry end
		end
		ns.char.fishGear = { main = main, off = off, armor = list }
		prune()
		log(("pole on, saved main %s, off %s"):format(tostring(idOf(main)), tostring(idOf(off))))
	elseif now == "weapons" then
		log("weapons back")
	end
end

-- Back to names: the next tap may come in a fight.
local function after()
	if not InCombatLockdown() then arm() end
	paint()
end

local SWAPPED = [[
	control:GetFrameRef("box"):Hide()
	if not self:GetAttribute("type") then return end
	local switch = control:GetFrameRef("switch")
	local now = switch:GetAttribute("now")
	if not PlayerInCombat() or not now then return end
	now = now == "pole" and "weapons" or "pole"
	local macro = switch:GetAttribute(now)
	if not macro then return end
	switch:SetAttribute("now", now)
	switch:SetAttribute("macrotext", macro)
]]
for _, button in ipairs({ switch, yes }) do
	button:SetScript("PreClick", before)
	button:HookScript("PostClick", after)
	SecureHandlerWrapScript(button, "OnClick", root, "return nil, true", SWAPPED)
end
SecureHandlerWrapScript(no, "OnClick", root, "return nil, true", [[control:GetFrameRef("box"):Hide()]])
no:HookScript("PostClick", function()
	local saved = ns.char.fishGear
	if saved and not ns.Fishing() then saved.keep = true end
end)

local function later() ns.AfterCombat("fishing:gear", refresh) end
ns.Listen("PLAYER_EQUIPMENT_CHANGED", function(slot)
	if slot ~= MAIN and slot ~= OFF and slot ~= 1 and slot ~= 8 and slot ~= 10 then return end

	settle()
	paint()
	later()
end)
ns.Listen("BAG_UPDATE_DELAYED", function()
	ns.AfterCombat("fishing:bags", function()
		dropGone()
		refresh()
	end)
end)

ns.Listen("PLAYER_REGEN_DISABLED", function() paint(true) end)

-- What the game refused leaves something saved that never came on.
local function tidy()
	settle()
	local saved = ns.char and ns.char.fishGear
	if not saved then return end

	if not saved.on and (saved.main or saved.off) then forgetHands("the pole never went on") end
	for _, slot in ipairs(ARMOR) do if pieces()[slot] and not pieces()[slot].on then saved.armor[slot] = nil end end
	prune()
end
ns.Listen("FWT_TURN", function()
	due = true
	tidy()
	if ns.char and ns.char.fishGear then ns.char.fishGear.keep = nil end
end)
ns.Listen("PLAYER_ENTERING_WORLD", function()
	entered = true
	tidy()
	ns.AfterCombat("fishing:ask", ask)
end)
for _, event in ipairs({ "FWT_READY", "FWT_SCREEN", "FWT_ENABLED" }) do ns.Listen(event, function() ns.AfterCombat("fishing:ask", ask) end) end

local ns = ForeverGoUI
if not (ns and ns.app and ns.app.fishing) then return end
-- What was thrown, caught and lost since the fishing screen came up, for the info line and the Fishing page. Only read from the game, kept
-- until the mode is opened again, never saved. Fires FWT_CATCH.
local Row = ns.FishRow
local T = Row.T

-- fish: { link, icon, n } in the order they were first caught, and by item id.
local C
local function reset() C = { casts = 0, caught = 0, away = 0, began = GetTime(), fish = {}, byId = {} } Row.Catches = C end
reset()

function Row.Minutes() return math.floor(((C.ended or GetTime()) - C.began) / 60) end

ns.Listen("FWT_TURN", function() if ns.Fishing() then C.ended = GetTime() else reset() end end)

-- One notice, until there is room again.
local told = false
local function room()
	local free = Row.FreeSlot()
	if not (free or told) then Row.Notice(T.full) end
	told = not free
end

ns.Listen("UNIT_SPELLCAST_CHANNEL_START", function(unit, _, spell)
	if unit ~= "player" or not ns.Fishing() or issecretvalue and issecretvalue(spell) or C_Spell.GetSpellName(spell) ~= Row.Spell() then return end

	C.casts = C.casts + 1
	room()
	ns.Fire("FWT_CATCH")
end)

-- The loot of one catch by slot. A fish counts when its slot is emptied, so what stays behind does not.
local loot, open = {}, false
ns.Listen("LOOT_READY", function()
	if not ns.Fishing() or not IsFishingLoot() then return end

	if not open then loot, open, C.caught = {}, true, C.caught + 1 end
	-- The game may say twice that the same loot is ready.
	for slot = 1, GetNumLootItems() do
		local icon, _, n = GetLootSlotInfo(slot)
		local link = GetLootSlotLink(slot)
		if loot[slot] == nil and link then loot[slot] = { link = link, icon = icon, n = n } end
	end
	ns.Fire("FWT_CATCH")
end)
ns.Listen("LOOT_SLOT_CLEARED", function(slot)
	local got = loot[slot]
	if not (open and got) then return end

	loot[slot] = false
	local id = got.link:match("item:(%d+)") or got.link
	local entry = C.byId[id]
	if not entry then
		entry = { link = got.link, icon = got.icon, n = 0 }
		C.byId[id] = entry
		table.insert(C.fish, entry)
	end
	entry.n = entry.n + (got.n or 1)
	ns.Fire("FWT_CATCH")
end)
ns.Listen("LOOT_CLOSED", function() open = false end)

ns.Listen("UI_ERROR_MESSAGE", function(_, text)
	if text ~= ERR_FISH_ESCAPED or not ns.Fishing() then return end

	C.away = C.away + 1
	ns.Fire("FWT_CATCH")
end)

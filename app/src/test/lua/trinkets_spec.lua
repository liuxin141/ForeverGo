-- Run from the repo root: lua app/src/test/lua/trinkets_spec.lua
-- Worn trinkets on a button, by inventory slot: in the picker beside the items, on the wheel, the grid and custom buttons. The button follows
-- what is worn, an empty slot is an empty button, and in a fight nothing of it is written.
dofile("app/src/test/lua/guard.lua")
local world = dofile("app/src/test/lua/grid_world.lua")
local function eq(a, b, msg) if a ~= b then error((msg or "") .. " expected " .. tostring(b) .. " got " .. tostring(a), 2) end end
local function spell(id) return { kind = "spell", id = id, name = "Spell " .. id } end
local function trinket(id) return ("|cff|Hitem:%d::|h[Trinket %d]|h|r"):format(id, id) end

INVTYPE_TRINKET = "Trinket"
local cooldown = { 0, 0, 1 }
GetInventoryItemCooldown = function(_, slot) if slot == 13 then return unpack(cooldown) end return 0, 0, 1 end
C_Item.GetItemNameByID = function(id) return "Name " .. id end
C_Item.PickupItem = function(id) world.cursor = { "item", id } end
PickupInventoryItem = function() error("the worn trinket must not come off") end

-- 700 and 701 have a use, 1700 has none.
local function boot(mode, saved)
	return world.boot({ char = saved or { mode = mode, quickSeed = 1, quick = { n = 1, v = 3, slotless = 1, list = {} }, wheelSets = { v = 1, migrated = 1, [1] = { spell(101) } },
		grid = mode and { v = 3, pages = 2, sets = { [1] = { spell(101) } } } or nil } })
end
local function wear(slot, id)
	world.worn[slot] = id and trinket(id)
	world.fire("PLAYER_EQUIPMENT_CHANGED", slot, not id)
	world.check()
end

-- The picker: first among the items, only what can be used, one entry a slot, also with the same trinket in the bags.
world.worn, world.bags = { [13] = trinket(700), [14] = trinket(1700) }, { [0] = { trinket(700) } }
local ns = boot()
local items = ns.Actions.Items()
eq(#items, 2) eq(items[1].key, "worn:13") eq(items[1].name, "Name 700") eq(items[1].worn, 13) eq(items[2].key, "item:700") eq(items[2].sub, "x1")
world.worn[14] = trinket(701)
items = ns.Actions.Items()
eq(items[2].key, "worn:14") eq(items[2].name, "Name 701")
world.worn[13], world.worn[14] = nil, nil
eq(#ns.Actions.Items(), 1, "no trinket, no entry")
eq(ns.Actions.Describe({ worn = 13, item = 700 }), nil, "a fixed button holds no items")

for _, mode in ipairs({ "wheel", "grid" }) do
	world.worn = { [13] = trinket(700), [14] = trinket(701) }
	ns = boot(mode == "grid" and "grid" or nil)
	local S, bar = ns.Slotless, ns.SpellBar()
	local button, header = bar.buttons[2], mode == "grid" and ns.Grid.Bar.header or ns.Wheel.header
	local first = ns.Actions.Items()[1]
	local entry = S.FromBook(first)
	eq(entry.kind, "worn") eq(entry.id, 13) eq(entry.name, "Trinket 1") eq(S.Key(entry), ns.Actions.EntryKey(first), "the placed mark")
	bar.SetEntry(1, 2, entry)
	eq(button.attrs.type, "item") eq(button.attrs.item, "13", "the slot, not the item") eq(button.icon.texture, "weapon") assert(not button.fwtSlot.backdrop.shown)

	-- One tap uses it once.
	local used = {}
	world.item = function(item) used[#used + 1] = item end
	world.click(button)
	eq(#used, 1) eq(used[1], "13")
	world.item = nil

	-- The cooldown is the slot's.
	local swipe
	button.fgCooldown.SetCooldown = function(_, start, duration) swipe = { start, duration } end
	button.fgCooldown.Clear = function() swipe = nil end
	cooldown = { 90, 120, 1 }
	S.Update(button)
	eq(swipe and swipe[2], 120, "the slot's cooldown")
	cooldown = { 0, 0, 1 }
	S.Update(button)
	eq(swipe, nil)

	-- Another trinket: the same button. One without a use is grey.
	wear(13, 1700)
	eq(button.attrs.item, "13") eq(button.icon.vertex[1], 0.4, "no use: grey")
	wear(13, 702)
	eq(button.icon.vertex[1], 1)

	-- Off: an empty button that does nothing, on every page too, and its place stays.
	wear(13, nil)
	eq(button.attrs.item, nil) eq(button.icon.texture, nil) assert(button.fwtSlot.backdrop.shown, "shows as empty") eq(bar.Entry(1, 2).id, 13)
	header:SetAttribute("state-page", 2) header:SetAttribute("state-page", 1)
	eq(button.attrs.item, nil, "after a page turn")
	world.click(button)
	wear(13, 700)
	eq(button.attrs.item, "13", "back on") assert(not button.fwtSlot.backdrop.shown)
	header:SetAttribute("state-page", 2) header:SetAttribute("state-page", 1)
	eq(button.attrs.item, "13")

	-- In a fight nothing is written; it follows after it. world.check fails on a blocked write.
	world.fight(true)
	wear(13, nil)
	eq(button.attrs.item, "13")
	world.fight(false)
	eq(button.attrs.item, nil)

	-- After a login it is there again.
	world.worn[13] = trinket(700)
	ns = boot(nil, ns.char)
	eq(ns.SpellBar().buttons[2].attrs.item, "13", mode .. ": after a login") eq(ns.SpellBar().Entry(1, 2).kind, "worn")
end

-- Dragged out of the book onto a custom button: the cursor holds the item by number, the button keeps the slot.
ns = boot()
local quick, book = ns.Buttons.quick[1], ns.Actions.Items()[1]
ns.Book.DragEntry = function() return book end
book.pick()
quick.scripts.OnReceiveDrag(quick)
eq(ns.Buttons.QuickEntry(1).kind, "worn") eq(quick.attrs.item, "13") eq(world.cursor, nil)

io.write("trinkets_spec ok\n")

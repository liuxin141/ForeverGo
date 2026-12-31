-- Run from the repo root: lua app/src/test/lua/totems_spec.lua
-- The shaman's totem bar: only for shamans with a totem, one tap one action, a first place that covers nothing and then stays, the Action bars
-- switch, Edit Mode, choosing a totem out of a fight only, and its row on the fishing mode's screen.
dofile("app/src/test/lua/guard.lua")
local world = dofile("app/src/test/lua/grid_world.lua")
table.insert(world.FILES, "Quests")
table.insert(world.FILES, "Upright")
local function eq(a, b, msg) if a ~= b then error((msg or "") .. " expected " .. tostring(b) .. " got " .. tostring(a), 2) end end
local function spell(id) return { kind = "spell", id = id, name = "Spell " .. id } end

-- Fire 1, earth 2, water 3, air 4: the totems known, what the game's slots hold (133 on), and the two spells that act on all.
local totems, calls, slots
Enum = { SpellBookSpellBank = { Player = 0 } }
C_ActionBar = { GetMultiCastBarIndex = function() return 12 end, GetActionTexture = function(slot) return slots[slot] and "totem" .. slots[slot] or nil end }
C_SpellBook = { IsSpellInSpellBook = function(id) return calls[id] or false end }
GetMultiCastTotemSpells = function(element) return unpack(totems[element] or {}) end
GetProfessions = function() return nil, nil, nil, 4 end
C_CVar = { SetTempCVar = function() end, RemoveTempCVar = function() end }
GetCurrentKeyBoardFocus, UpdateWindow, SetOverrideBinding = function() end, function() end, function() end
C_QuestLog = { GetNumQuestWatches = function() return 0 end, GetQuestIDForQuestWatchIndex = function() end, GetLogIndexForQuestID = function() end, GetInfo = function() end, IsComplete = function() return false end }
local chords

local ALL = { { 3599, 1535, 8190, 8227, 8181 }, { 8071, 8075, 2484, 5730, 8143 }, { 5394, 5675, 8184, 8170, 8166 }, { 8177, 10595, 8512, 8835, 15107, 25908 } }
local function flat() return { w = 2340, h = 1080, density = 2.8125, heightIn = 2.7, cutout = 34, follows = true } end
local function upright() return { w = 1080, h = 2340, density = 2.8125, heightIn = 5.9, cutout = 0, top = 34, middle = true, rects = {} } end
local ns, T
local function boot(spec)
	chords, calls, slots, totems = {}, { [66842] = true, [36936] = true }, { [133] = 3599, [134] = 8071 }, spec.totems or ALL
	SetOverrideBindingClick = function(_, _, key, target, button) chords[key] = { target, button } end
	world.class, world.worn = spec.class or "SHAMAN", {}
	local list = {}
	for i = 1, spec.quick or 0 do list[i] = spell(10 + i) end
	ns = world.boot({ forms = spec.forms or 1, fishing = spec.fishing, core = { "Line", "Control", "Beacon", "Haptics" }, db = spec.db,
		screen = (spec.fishing or spec.small) and flat() or nil, pixels = (spec.fishing or spec.small) and { 1360, 628 } or nil, screens = spec.fishing and { upright() } or nil,
		char = spec.char or { mode = spec.mode, quickSeed = 1, buttonPlaces = 4, layout = spec.layout or {}, quick = { n = #list, v = 3, slotless = 1, list = list }, wheelSets = { v = 1, migrated = 1, [1] = { spell(101) } },
			grid = spec.mode and { v = 3, pages = 2, sets = { [1] = { spell(101) } } } or nil },
		frames = function() for _, name in ipairs({ "MainActionBar", "MultiCastActionBarFrame" }) do world.blizzardBar(name) end
			CreateFrame("Frame", "PlayerCastingBarFrame", UIParent):SetSize(208, 11) end,
		setup = function(n) n.Hub = { AddPage = function() end, Refresh = function() end, Open = function() end, Close = function() end, IsOpen = function() return false end } end })
	T = ns.Totems
	return ns
end
local function shown() local out = {} for _, b in ipairs(T.buttons) do if b:IsVisible() then out[#out + 1] = b end end return out end
local function middle(f) local l, t, r, b = world.rect(f) return (l + r) / 2, (t + b) / 2 end
local function hits(a, b) return a[1] < b[3] - 0.01 and b[1] < a[3] - 0.01 and a[2] < b[4] - 0.01 and b[2] < a[4] - 0.01 end

-- Nobody else has any of it. A shaman without a totem sees none.
boot({ class = "DRUID" })
assert(not T and not world.named.ForeverywhereTouchTotems)
for _, def in ipairs(ns.Elements()) do assert(def.id ~= "totems") end
boot({ totems = {} })
eq(#shown(), 0) eq(ns.char.layout.totems, nil, "no place before there is a bar")

-- What each button does: the game's own slot, or one spell. One tap, one action.
boot({})
local list = shown()
eq(#list, 6) eq(list[1].attrs.type, "spell") eq(list[1].attrs.spell, 66842) eq(list[6].attrs.spell, 36936)
for i, slot in ipairs({ 134, 133, 135, 136 }) do
	local b = list[i + 1]
	eq(b.attrs.type, "action") eq(b.attrs.action, slot, "earth, fire, water, air") eq(b.attrs.macrotext, nil) eq(b.clicks[1], "LeftButtonUp") eq(#b.clicks, 1)
end
eq(list[2].icon.texture, "totem8071") eq(list[4].icon.texture, [[Interface\Buttons\UI-TotemBar]], "empty: the game's picture of it")
eq(MultiCastActionBarFrame:IsVisible(), false, "the game's bar gives way")
-- Learned one by one: only those, right end in place.
boot({ totems = { [2] = { 8071 } } })
calls = {}
ns.Fire("SPELLS_CHANGED")
eq(#shown(), 1)
local _, _, right = world.rect(shown()[1])
totems = ALL
calls = { [66842] = true, [36936] = true }
ns.Fire("SPELLS_CHANGED")
eq(#shown(), 6)
assert(math.abs(select(3, world.rect(shown()[6])) - right) < 0.01, "grows to the left")

-- The first place covers nothing the player has, on both layouts, with many custom buttons, stances and on a smaller phone; a tap reaches it.
local function boxes()
	local out = {}
	local function add(what, l, t, r, b) if l then out[#out + 1] = { l, t, r, b, what } end end
	for _, f in ipairs(world.frames) do
		local mine = false
		local up = f
		while up do mine, up = mine or up == T.root, rawget(up, "parent") end
		if f.mouse and not mine and f:IsVisible() and type(f.name) == "string" and world.rect(f) and world.rect(f) > 0 then add(f.name, world.touch(f)) end
	end
	add("stick", ns.Rect("stick"))
	for _, key in ipairs({ "player", "target", "focus", "party", "tracker", "minimap", "buff", "debuff", "chat", "cast" }) do local r = ns.HudRects()[key] add(key, r.l, r.t, r.r, r.b) end
	return out
end
local function clear(what)
	local bar, W, H = { world.rect(T.root) }, ns.Screen()
	assert(bar[1] >= 0 and bar[2] >= 0 and bar[3] <= W and bar[4] <= H, what .. ": on the screen")
	for _, box in ipairs(boxes()) do assert(not hits(bar, box), what .. ": over " .. box[5]) end
	for _, b in ipairs(shown()) do assert(world.at(middle(b)) == b, what .. ": a tap reaches " .. b.name) end
end
for _, mode in ipairs({ false, "grid" }) do
	for _, quick in ipairs({ 0, 6, 12, 24 }) do
		for _, forms in ipairs({ 1, 3 }) do
			for _, small in ipairs({ false, true }) do
				boot({ mode = mode or nil, quick = quick, forms = forms, small = small })
				local what = ("%s, %d custom, %d forms%s"):format(mode or "wheel", quick, forms, small and ", small" or "")
				eq(#shown(), 6, what)
				clear(what)
				assert(ns.char.layout.totems, what .. ": saved")
			end
		end
	end
end
-- A wheel player with a grid: the same place is clear on both.
boot({ mode = "grid", quick = 12 })
clear("grid")
ns.Grid.SetMode("wheel") world.update()
clear("then the wheel")

-- From then on only the player moves it: a button on it, another login and a new stance leave it where it is, and nothing else moves for it.
boot({ quick = 2 })
local place, other = { world.rect(T.root) }, { world.rect(ns.Buttons.quick[1]) }
local l, t = world.rect(T.root)
ns.EditMode.MoveTo("quick:2", l, t)
world.forms = 4 ns.Fire("UPDATE_SHAPESHIFT_FORMS") ns.Fire("SPELLS_CHANGED")
local saved = ns.char
boot({ char = saved })
for i, v in ipairs({ world.rect(T.root) }) do assert(math.abs(v - place[i]) < 0.01, "the bar stays") end
for i, v in ipairs({ world.rect(ns.Buttons.quick[1]) }) do assert(math.abs(v - other[i]) < 0.01, "the rest stays") end

for _, mode in ipairs({ "wheel", "grid" }) do
	-- The Action bars switch: off with the rest, the game's own is back, and on again as it was.
	boot({ mode = mode == "grid" and "grid" or nil })
	local before = { world.rect(T.root) }
	ns.Set("wheel", false) world.update() world.check()
	eq(#shown(), 0, mode .. ": off") eq(MultiCastActionBarFrame:IsVisible(), true)
	ns.EditMode.Enter()
	eq(#shown(), 0, mode .. ": off in Edit Mode too")
	ns.EditMode.Exit()
	ns.Set("wheel", true) world.update() world.check()
	eq(#shown(), 6) eq(MultiCastActionBarFrame:IsVisible(), false) eq(world.rect(T.root), before[1])

	-- Edit Mode: hide it, bring it back, turn it, size it. While it is open nothing acts.
	ns.EditMode.Enter()
	eq(shown()[2].attrs.type, nil, "no action while editing")
	ns.EditMode.SetVisible("totems", false) eq(#shown(), 0) eq(ns.Grid.Used("totems"), true, "its box stays")
	ns.EditMode.SetVisible("totems", true) eq(#shown(), 6)
	ns.EditMode.SetOption("totems", true)
	local x1, y1, x2, y2 = world.rect(T.root)
	assert(y2 - y1 > x2 - x1, "upright")
	ns.EditMode.Discard()
	ns.EditMode.Exit()
	eq(shown()[2].attrs.type, "action")
end

-- A hold shows an element's totems and does nothing by itself; a tap there is one action of the game's; a tap elsewhere closes it.
boot({})
local water, air = shown()[4], shown()[5]
world.hold(water, middle(water))
assert(T.picker:IsVisible())
eq(T.picks[1].attrs.spell, 0, "first: none")
for i, id in ipairs(ALL[3]) do local p = T.picks[i + 1] eq(p.attrs.type, "multispell") eq(p.attrs.action, 135) eq(p.attrs.spell, id) assert(world.at(middle(p)) == p) end
eq(#T.picks, 6)
local pl, pt, pr, pb = world.rect(T.picker)
local W, H = ns.Screen()
assert(pl >= 0 and pt >= 0 and pr <= W and pb <= H and not hits({ pl, pt, pr, pb }, { world.rect(T.root) }), "on the screen, beside the bar")
slots[135] = 5394
world.click(T.picks[2])
eq(T.picker:IsVisible(), false)
ns.Fire("ACTIONBAR_SLOT_CHANGED", 135)
world.tick(0.02)
eq(water.icon.texture, "totem5394", "the slot shows it")
-- A tap on an empty one asks too; on a filled one it does not.
world.click(air) assert(T.picker:IsVisible())
world.mouse = { 1, 1 } ns.Fire("GLOBAL_MOUSE_DOWN") eq(T.picker:IsVisible(), false)
world.click(water) eq(T.picker:IsVisible(), false)
-- In a fight it is gone at once and does not come; every button still has its action.
world.hold(air, middle(air))
world.fight(true)
eq(T.picker:IsVisible(), false)
world.hold(air, middle(air)) world.click(air) ns.Fire("SPELLS_CHANGED")
eq(T.picker:IsVisible(), false) eq(water.attrs.action, 135) eq(#shown(), 6)
world.fight(false)
eq(T.picker:IsVisible(), false)
-- A drop on it changes nothing.
world.cursor = { "spell", 1, "spell", 5 }
water.scripts.OnReceiveDrag(water)
eq(water.attrs.type, "action") eq(water.fgEntry.id, 135)

-- Upright: at the stances' place, or in a row of its own with stances, clear of the fishing buttons, the custom ones and the info line.
local function turn(on)
	world.resize(on and 628 or 1360, on and 1360 or 628)
	local target = assert(chords[on and "CTRL-SHIFT-F6" or "CTRL-SHIFT-F7"])
	world.click(world.named[target[1]], target[2])
end
-- The mode's own frames are never seen in landscape.
local function skip(name) return name:find("Fishing") or name == "ForeverGoLine" or name:find("Tip") or name:find("Tooltip") or name:find("Picker") or name:find("Chat") end
local function rects()
	local out = {}
	for _, list in ipairs({ T.buttons, ns.Buttons.stance, ns.Buttons.quick }) do for _, f in ipairs(list) do if f:IsVisible() then out[f] = { world.rect(f) } end end end
	return out
end
for _, forms in ipairs({ 0, 1, 3, 7 }) do
	for _, quick in ipairs({ 0, 2, 6, 12 }) do
		local what = ("upright, %d forms, %d custom"):format(forms, quick)
		boot({ forms = forms, quick = quick, fishing = true })
		local before, spots, savedText = world.snapshot(skip), rects(), ns.char.layout.totems.x
		turn(true)
		-- All the fishing buttons are there with the line in.
		world.channeling = "Spell 7620" world.update()
		eq(#shown(), 6, what)
		local all, SW, SH = {}, ns.Screen()
		local function add(f) if f and f:IsVisible() then local a, b, c, d = world.rect(f) all[#all + 1] = { a, b, c, d, f.name } end end
		for _, b in ipairs(T.buttons) do add(b) end
		for _, b in ipairs(ns.FishRow.buttons) do add(b) end
		for i = 1, forms > 1 and forms or 0 do add(ns.Buttons.stance[i]) end
		for i = 1, quick do add(ns.Buttons.quick[i]) end
		assert(world.rect(world.named.ForeverGoFishingInfo), "the info line is there")
		eq(#all, 6 + 4 + (forms > 1 and forms or 0) + quick, what)
		local cast, info = ns.HudRects().cast, { world.rect(world.named.ForeverGoFishingInfo) }
		for i, a in ipairs(all) do
			assert(a[1] >= 0 and a[3] <= SW + 0.01 and a[4] <= SH - ns.Dp(ns.FISHING_DP.wheel) + 0.01 and a[2] >= cast.b - 0.01, what .. ": in the rows: " .. a[5])
			for j = i + 1, #all do assert(not hits(a, all[j]), what .. ": " .. a[5] .. " and " .. all[j][5]) end
			assert(not (info[1] and hits(a, info)), what .. ": the info line")
		end
		eq(ns.char.layout.totems.x, savedText, "nothing saved")
		-- The way back, in a fight on every other one.
		world.channeling = false world.update()
		local fight = quick == 2 or quick == 12
		if fight then world.fight(true) end
		turn(false)
		for f, was in pairs(spots) do
			assert(f:IsVisible(), what .. ", back: " .. f.name)
			for i, v in ipairs({ world.rect(f) }) do assert(math.abs(v - was[i]) < 0.6, ("%s, back%s: %s %s, was %s"):format(what, fight and " in the fight" or "", f.name, v, was[i])) end
		end
		if fight then world.fight(false) end
		for name, line in pairs(world.snapshot(skip)) do eq(line, before[name], what .. ", back: " .. name) end
	end
end

io.write("totems_spec ok\n")

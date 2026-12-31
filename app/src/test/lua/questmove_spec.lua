-- Run from the repo root: lua app/src/test/lua/questmove_spec.lua
-- The quest box in Edit Mode with a finger, on the wheel and on the grid: in the left column until a drag, then its own place through a
-- reload, a group, another UI scale and another screen; Reset, Undo and Cancel; its options; what is saved.
dofile("app/src/test/lua/guard.lua")
local world = dofile("app/src/test/lua/grid_world.lua")
table.insert(world.FILES, "Quests")
local WIDE = { w = 3120, h = 1440, density = 3.75, cutout = 0 }
local SQUARE = { w = 2176, h = 1812, density = 3.75, cutout = 0 }
local MODES = { "wheel", "grid" }

-- More quests than fit, so the list can scroll. Their items' secure buttons make the box protected, as in the game.
C_QuestLog = {
	GetNumQuestWatches = function() return 12 end, GetQuestIDForQuestWatchIndex = function(i) return 10 + i end, GetLogIndexForQuestID = function(id) return id end,
	GetInfo = function(id) return { title = "Boars", level = 5, questID = id } end, GetQuestObjectives = function() return { { text = "3/8 Boar slain" } } end,
	IsComplete = function() return false end,
}
GetQuestLogSpecialItemInfo = function() return "|Hitem:555|h[Rod]|h", 134400, 1, false end
GetQuestLogSpecialItemCooldown = function() return 0, 0, 1 end

local function dump(t)
	if type(t) ~= "table" then return tostring(t) end
	local keys = {}
	for k in pairs(t) do keys[#keys + 1] = k end
	table.sort(keys, function(a, b) return tostring(a) < tostring(b) end)
	for i, k in ipairs(keys) do keys[i] = tostring(k) .. "=" .. dump(t[k]) end
	return "{" .. table.concat(keys, ",") .. "}"
end
local function near(a, b, msg) assert(math.abs(a - b) < 0.2, ("%s: %s / %s"):format(msg, tostring(a), tostring(b))) end

local ns, EM, box, grouped
IsInGroup = function() return grouped end
IsInRaid = function() return false end
local function boot(char, screen, db)
	ns = world.boot({ char = char, db = db, screen = screen })
	EM, box = ns.EditMode, ns.Quests.frame
	ns.Confirm = function(_, yes) yes() end
	ns.Hub = { Open = function() end, Close = function() end, IsOpen = function() return false end }
end
local function newChar() return { quickSeed = 1, quick = { n = 0, slotless = 1 }, wheelSets = { v = 1, migrated = 1 } } end
local function start(mode, screen)
	grouped = false
	boot(newChar(), screen)
	if mode == "grid" then assert(ns.Grid.SetMode("grid")) end
	assert(ns.Grid.On() == (mode == "grid"), mode)
end
local function at(l, t, h, msg)
	local bl, bt, br, bb = world.rect(box)
	near(bl, l, msg .. ", left")
	near(bt, t, msg .. ", top")
	near(bb - bt, h, msg .. ", height")
	near(br - bl, ns.Dp(150), msg .. ", width")
end
local function inColumn(msg)
	local column = ns.HudRects().tracker
	at(column.l, column.t, column.h, msg)
end
local function drag(dx, dy)
	local l, t = world.rect(box)
	-- The empty lower part: no smaller box over it.
	local x, y = l + 40, t + 60
	world.mouse = { x, y }
	local f = assert(world.at(x, y), "nothing there")
	f.scripts.OnMouseDown(f, "LeftButton")
	world.down = true
	for i = 1, 4 do
		world.mouse = { x + dx * i / 4, y + dy * i / 4 }
		world.tick(0.02)
	end
	world.down = false
	f.scripts.OnMouseUp(f, "LeftButton")
	world.check()
end
local function note()
	for _, it in ipairs(ns.EditBar.row.items) do
		local text = type(it) == "table" and it.kind == "FontString" and it:GetText()
		if text and (text:find("^Follows") or text:find("^Stays")) then return text end
	end
end

for _, mode in ipairs(MODES) do
	local function say(what) return mode .. ": " .. what end

	-- Not moved: the column, alone and in a group, and Edit Mode opened, selected and saved leaves the saved data as it was.
	start(mode)
	inColumn(say("alone"))
	local alone = ns.HudRects().tracker
	local before = dump(ns.char)
	grouped, ns.char.hudTab = true, "quests"
	ns.Fire("FWT_SCREEN")
	inColumn(say("in a group"))
	assert(ns.HudRects().tracker.t > alone.t + 10, "the group's tabs push the column down")
	grouped, ns.char.hudTab = false, nil
	ns.Fire("FWT_SCREEN")
	inColumn(say("alone again"))
	EM.Enter()
	EM.Select("quests")
	assert(note() == "Follows the left column until moved.", say("the hint before a move"))
	EM.Deselect()
	assert(not EM.IsDirty(), say("a tap changes nothing"))
	EM.Save()
	EM.Exit()
	assert(dump(ns.char) == before, say("saved data as it was"))

	-- A drag moves it with the finger and leaves everything else.
	local function others()
		return dump(world.snapshot(function(name) return name:find("TouchGrid", 1, true) or name:find("TouchEdit", 1, true) or name:find("TouchQuest", 1, true) or name == "ForeverywhereTouchSecure" end))
	end
	world.tick(1)
	local still = others()
	EM.Enter()
	-- The list hangs on two anchors, which this client does not measure.
	ns.Quests.scroll.IsMouseOver = function() return box:IsMouseOver() end
	ns.Quests.ScrollTo(40)
	drag(520, 130)
	assert(ns.Quests.scroll:GetVerticalScroll() == 40, say("the list does not scroll with the finger"))
	local l, t, h = alone.l + 520, alone.t + 130, alone.h
	at(l, t, h, say("under the finger"))
	assert(EM.IsDirty() and note() == "Stays where you put it.", say("the hint after a move"))
	EM.Undo()
	inColumn(say("Undo"))
	drag(520, 130)
	EM.Cancel()
	inColumn(say("Cancel"))
	assert(dump(ns.char) == before, say("Cancel leaves the saved data"))
	if not EM.IsOpen() then EM.Enter() end
	drag(520, 130)
	EM.Save()
	EM.Exit()
	at(l, t, h, say("saved"))
	assert(others() == still, say("nothing else moved"))
	local quests = ns.char.layout.quests
	ns.char.layout.quests = nil
	assert(dump(ns.char) == before, say("and nothing else is saved"))
	ns.char.layout.quests = quests

	-- It follows nothing: a group, a reload, another UI scale (every UIParent unit is another size), another screen.
	grouped, ns.char.hudTab = true, "quests"
	ns.Fire("FWT_SCREEN")
	at(l, t, h, say("in a group"))
	grouped, ns.char.hudTab = false, nil
	boot(ns.char, nil, ns.db)
	at(l, t, h, say("after a reload"))
	local dp, screen = ns.Dp, ns.Screen
	ns.Dp, ns.Screen = function(v) return dp(v) * 1.25 end, function() local W, H = screen() return W * 1.25, H * 1.25 end
	ns.Fire("UI_SCALE_CHANGED")
	local bl, bt = world.rect(box)
	assert(bl > l + 1 and bt > t + 1, say("placed again in the new units"))
	near(box:GetHeight() * box:GetScale(), h * 1.25, say("the same share of the screen"))
	ns.Dp, ns.Screen = dp, screen
	ns.Fire("UI_SCALE_CHANGED")
	at(l, t, h, say("back at the old scale"))
	boot(ns.char, SQUARE, ns.db)
	local W, H = ns.Screen()
	local sl, st, sr, sb = world.rect(box)
	assert(sl >= 0 and st >= 0 and sr <= W and sb <= H, say("on a nearly square screen"))
	boot(ns.char, WIDE, ns.db)
	at(l, t, h, say("back on the wide screen"))

	-- Its options work where it stands.
	local soft = ns.Get("questBgFade")
	EM.Enter()
	EM.Select("quests")
	EM.SetScale("quests", 60)
	EM.SetOption("quests", not soft)
	assert(ns.Quests.pad:GetAlpha() == 0.6 and ns.Get("questBgFade") == not soft, say("Background and Faded edges"))
	EM.SetVisible("quests", false)
	assert(not box:IsShown(), say("Visible off"))
	grouped = true
	ns.Fire("FWT_SCREEN")
	world.update()
	assert(not box:IsShown(), say("Visible off in a group"))
	grouped = false
	ns.Fire("FWT_SCREEN")
	at(l, t, h, say("hidden, still there"))
	EM.Save()
	EM.Exit()
	boot(ns.char, nil, ns.db)
	assert(not box:IsShown(), say("hidden after a reload"))
	at(l, t, h, say("its mover stays on it after a reload"))
	EM.Enter()
	EM.SetVisible("quests", true)
	assert(box:IsShown(), say("Visible on"))
	at(l, t, h, say("shown in its place"))

	-- A fight ends Edit Mode: the saved place comes back when it is over.
	drag(-200, 40)
	world.fight(true)
	assert(not EM.IsOpen(), say("closed by the fight"))
	world.fight(false)
	at(l, t, h, say("the saved place after the fight"))
	EM.Enter()
	at(l - 200, t + 40, h, say("the draft"))
	EM.Discard()

	-- Reset: the column again, whatever changes there.
	if not EM.IsOpen() then EM.Enter() end
	EM.Select("quests")
	EM.Reset("quests")
	inColumn(say("Reset"))
	assert(note() == "Follows the left column until moved.", say("the hint after Reset"))
	EM.Save()
	EM.Exit()
	assert(ns.char.layout.quests == nil, say("Reset leaves no place"))
	grouped, ns.char.hudTab = true, "quests"
	ns.Fire("FWT_SCREEN")
	inColumn(say("Reset, then a group"))
	grouped = false

	-- It stops at the screen's edges like every other box, and nowhere else.
	EM.Enter()
	drag(-3000, 3000)
	local _, bottom = ns.Screen()
	at(0, bottom - ns.Dp(ns.char.layout.quests.h), ns.Dp(ns.char.layout.quests.h), say("the corner"))
	EM.Cancel()
end

-- The arrow keys saved a place for the fixed box that never counted: it still does not.
grouped = false
local old = newChar()
old.layout = { quests = { point = "CENTER", x = 40, y = 30 } }
boot(old)
inColumn("a leftover place")

-- Visible off from Beta 5.5 (saved as visible = false alone) took the box off the screen from the next login on: an update does not bring it
-- back, on the wheel and the grid, alone and in a group, in one box or on its own. Nor in a draft or in the layouts to copy.
local function hidden() return { quests = { visible = false }, ["blz:chat"] = { visible = false } } end
for _, mode in ipairs(MODES) do
	for _, oneBox in ipairs({ true, false }) do
		local function say(what) return mode .. (oneBox and ", one box: " or ", on its own: ") .. what end
		local id = oneBox and "quests" or "apart:quests"
		start(mode)
		local past, db = ns.char, ns.db
		for place, saved in pairs(hidden()) do past.layout[place] = saved end
		past.draft = { layout = hidden(), base = hidden(), t = 1 }
		db.layouts = { ["Realm-Other"] = { name = "Other", realm = "Realm", layout = hidden() } }
		db.settings.values.hudOneBox = oneBox
		local before = dump(past) .. dump(db.layouts)
		for i = 1, 2 do
			boot(past, nil, db)
			assert(ns.HudApart() == not oneBox, say("the switch"))
			assert(not box:IsShown() and dump(ns.char) .. dump(ns.db.layouts) == before, say("still off, saved data as it was, login " .. i))
			for _, tab in ipairs({ "quests", "group" }) do
				grouped, world.group, ns.char.hudTab = true, true, tab
				ns.Fire("GROUP_ROSTER_UPDATE")
				ns.Fire("QUEST_LOG_UPDATE")
				world.update()
				assert(not box:IsShown(), say("still off in a group, tab " .. tab))
			end
			grouped, world.group, ns.char.hudTab = false, nil, nil
			ns.Fire("GROUP_ROSTER_UPDATE")
			world.update()
			assert(not box:IsShown(), say("and alone again"))
		end

		-- Visible on in Edit Mode brings it back, in the column, for good.
		EM.Enter()
		EM.SetVisible(id, true)
		assert(box:IsShown(), say("Visible on"))
		inColumn(say("Visible on"))
		EM.Save()
		EM.Exit()
		boot(ns.char, nil, ns.db)
		assert(box:IsShown(), say("back after a reload"))
		inColumn(say("back after a reload"))
		assert(ns.db.layouts["Realm-Me"].layout[id].visible == true, say("and in the layout to copy"))
		EM.CopyFrom("Realm-Other")
		assert(not box:IsShown() or not oneBox and ns.char.layout[id] ~= nil, say("a copied Visible off counts"))
	end
end

-- Unfinished work with Visible off is still off when it is resumed after a reload.
boot(newChar())
EM.Enter()
EM.SetVisible("quests", false)
EM.Exit()
assert(box:IsShown(), "not saved: shown")
boot(ns.char, nil, ns.db)
EM.Enter()
assert(not box:IsShown(), "the draft is resumed")
EM.Discard()

-- A login writes exactly what a login without the quest box's code writes.
for name, layout in pairs({ none = {}, visible = { quests = { visible = true } }, off = hidden() }) do
	local function saved(files)
		local char, all = newChar(), world.FILES
		char.layout = {}
		for id, place in pairs(layout) do char.layout[id] = { visible = place.visible } end
		world.FILES = files or all
		ns = world.boot({ char = char, db = { layouts = { ["Realm-Other"] = { layout = { quests = { visible = true } } } } } })
		world.FILES = all
		return dump(ns.char) .. dump(ns.db)
	end
	local without = {}
	for _, file in ipairs(world.FILES) do if file ~= "Quests" then without[#without + 1] = file end end
	assert(saved() == saved(without), name .. ": saved data untouched")
end

print("questmove_spec ok")

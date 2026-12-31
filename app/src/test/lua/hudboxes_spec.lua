-- Run from the repo root: lua app/src/test/lua/hudboxes_spec.lua
-- Party, raid and quests in one box with tabs (the default), or in three boxes without them (hudOneBox off), on the wheel and on the grid:
-- nothing differs until the player switches, each side keeps its own places, and a fight only delays the switch.
dofile("app/src/test/lua/guard.lua")
local world = dofile("app/src/test/lua/grid_world.lua")
table.insert(world.FILES, "Quests")
local SCREENS = {
	{ w = 3120, h = 1440, density = 3.75, cutout = 0 }, { w = 3120, h = 1440, density = 3.75, cutout = 120 }, { w = 2400, h = 1080, density = 2.75, cutout = 0 },
	{ w = 1920, h = 1080, density = 2.625, cutout = 0 }, { w = 2560, h = 1600, density = 2.5, cutout = 0 }, { w = 2176, h = 1812, density = 3.75, cutout = 0 },
}

local tracked, group = 3, nil
IsInGroup = function() return group ~= nil end
IsInRaid = function() return group == "raid" end
C_QuestLog = {
	GetNumQuestWatches = function() return tracked end, GetQuestIDForQuestWatchIndex = function(i) return 10 + i end, GetLogIndexForQuestID = function(id) return id end,
	GetInfo = function(id) return { title = "Boars", level = 5, questID = id } end, GetQuestObjectives = function() return { { text = "3/8 Boar slain" } } end,
	IsComplete = function() return false end, GetNumQuestLogEntries = function() return 5 end,
}
-- Its secure button makes the quest box protected, as in the game.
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

-- The game's own frames: protected, and shown by its own rules.
local function gameFrames()
	for name, size in pairs({ PlayerFrame = { 232, 100 }, TargetFrame = { 232, 100 }, PartyFrame = { 120, 244 }, CompactRaidFrameContainer = { 248, 274 }, ObjectiveTrackerFrame = { 260, 400 } }) do
		local f = CreateFrame("Frame", name, UIParent, "SecureFrameTemplate")
		for _, method in ipairs({ "SetPoint", "ClearAllPoints", "SetScale" }) do f[method .. "Base"] = f[method] end
		f:SetSize(size[1], size[2])
		f:SetPoint("TOPLEFT", UIParent, "TOPLEFT", 5, -5)
	end
end

local ns, EM, box, bar
local function boot(char, db, screen)
	ns = world.boot({ char = char, db = db, screen = screen, frames = gameFrames })
	EM, box, bar = ns.EditMode, ns.Quests.frame, ns.HudTabs.frame()
	ns.Confirm = function(_, yes) yes() end
	ns.Hub = { Open = function() end, Close = function() end, IsOpen = function() return false end }
end
local function newChar() return { quickSeed = 1, quick = { n = 0, slotless = 1 }, wheelSets = { v = 1, migrated = 1 } } end
local function join(kind)
	group, world.group = kind, kind
	ns.Fire("GROUP_ROSTER_UPDATE")
	world.update()
	world.check()
end
local function oneBox(on)
	ns.Set("hudOneBox", on)
	world.update()
	world.check()
end
local function near(a, b, msg) assert(math.abs(a - b) < 0.3, ("%s: %s / %s"):format(msg, tostring(a), tostring(b))) end
local function place(f)
	local l, t = world.rect(f)
	return ("%.1f %.1f"):format(l, t)
end
local function places() return place(box) .. " | " .. place(PartyFrame) .. " | " .. place(CompactRaidFrameContainer) end
local function drag(id, dx, dy)
	local l, t = ns.Rect(id)
	EM.Select(id)
	EM.Nudge({ dx, dy })
	near(ns.Rect(id), l + dx, id .. " moved, x")
	near(select(2, ns.Rect(id)), t + dy, id .. " moved, y")
	world.check()
end
local function edit(work)
	EM.Enter()
	work()
	EM.Save()
	if EM.IsOpen() then EM.Exit() end
	world.check()
end
local function snap() return dump(world.snapshot()) end

for _, mode in ipairs({ "wheel", "grid" }) do
	local function say(what) return mode .. ": " .. what end
	group, world.group, tracked = nil, nil, 3
	boot(newChar())
	if mode == "grid" then assert(ns.Grid.SetMode("grid")) end

	-- The default: one box, tabs in a group, no box of the other kind in Edit Mode.
	assert(ns.Get("hudOneBox") == true and not ns.HudApart(), say("grouped by default"))
	join("party")
	assert(bar:IsShown() and not box:IsShown() and PartyFrame:IsVisible(), say("the Group tab"))
	near(ns.HudRects().party.l, ns.Grid().L, say("the group's place in the column"))
	assert(place(PartyFrame) == place(CompactRaidFrameContainer), say("party and raid share it"))
	for _, id in ipairs({ "party", "raid", "quests" }) do
		local def
		for _, d in ipairs(ns.Elements()) do if d.id == "apart:" .. id then def = d end end
		assert(def and not def.when(), say("no box for " .. id .. " alone"))
	end

	-- The quest box placed by the player, then apart: it starts from that place. No tabs, and nothing takes a tap where they were.
	edit(function() drag("quests", 300, 60) end)
	assert(ns.char.layout["apart:quests"] == nil, say("the one box's place only"))
	local saved, still, where = dump(ns.char.layout), snap(), places()
	local tab, questsAt = { world.rect(bar) }, place(box)
	assert(world.at(tab[1] + 5, tab[2] + 5) ~= nil, say("the tabs take taps"))
	oneBox(false)
	assert(not bar:IsVisible() and world.at(tab[1] + 5, tab[2] + 5) == nil and world.at(tab[3] - 5, tab[4] - 5) == nil, say("no tabs, no taps"))
	assert(box:IsShown() and PartyFrame:IsVisible() and place(box) == questsAt, say("both show, the quests where the player put them"))
	assert(dump(ns.char.layout) == saved, say("the switch saves no place"))
	oneBox(true)
	assert(snap() == still and dump(ns.char.layout) == saved, say("and back: everything as it was"))

	-- Each box moves on its own and keeps its place over a reload; the one box's places stay.
	oneBox(false)
	edit(function()
		drag("apart:quests", -120, 40)
		local quests = place(box)
		drag("apart:party", 60, 30)
		local raid = place(CompactRaidFrameContainer)
		assert(place(box) == quests, say("the party alone moved"))
		drag("apart:raid", 200, 90)
		assert(place(CompactRaidFrameContainer) ~= raid and place(box) == quests, say("the raid alone moved"))
	end)
	local own = places()
	assert(own ~= where and dump(ns.char.layout.quests) == dump(ns.db.layouts["Realm-Me"].layout.quests), say("saved"))
	oneBox(true)
	assert(places() == where, say("grouped again: the grouped places"))
	oneBox(false)
	assert(places() == own, say("ungrouped again: their own places"))
	boot(ns.char, ns.db)
	assert(ns.HudApart() and places() == own and not bar:IsVisible(), say("after a reload"))

	-- Party to raid, also in a fight: the raid's box is already in its place.
	join("raid")
	assert(places() == own and CompactRaidFrameContainer:IsVisible() and box:IsShown(), say("a raid"))
	world.fight(true)
	join("party")
	assert(places() == own, say("in a fight"))
	world.fight(false)
	assert(places() == own, say("after it"))

	-- The switch in a fight waits for its end, tabs and boxes together, both ways.
	for _, on in ipairs({ true, false }) do
		still = snap()
		world.fight(true)
		oneBox(on)
		join("party")
		assert(bar:IsVisible() == not on and ns.HudApart() == on and places() == (on and own or where), say("nothing changes in a fight"))
		world.fight(false)
		assert(bar:IsVisible() == on and ns.HudApart() == not on and places() == (on and where or own), say("after the fight"))
	end

	-- Hidden and sized on their own; Undo takes it back. A hidden party stays hidden when a group is joined in a fight.
	EM.Enter()
	EM.SetVisible("apart:party", false)
	assert(not PartyFrame:IsVisible() and CompactRaidFrameContainer:IsVisible(), say("only the party is hidden"))
	EM.Undo()
	assert(PartyFrame:IsVisible(), say("Undo"))
	EM.SetVisible("apart:party", false)
	EM.SetScale("apart:raid", 50)
	near(CompactRaidFrameContainer:GetScale(), ns.HudRects().raid.scale, say("the raid's own size"))
	assert(CompactRaidFrameContainer:GetScale() < PartyFrame:GetScale() * 0.6, say("half the size"))
	EM.Save()
	if EM.IsOpen() then EM.Exit() end
	join(nil)
	world.fight(true)
	join("party")
	assert(not PartyFrame:IsVisible(), say("joined in a fight, still hidden"))
	world.fight(false)
	oneBox(true)
	assert(PartyFrame:IsVisible() and places() == where, say("one box shows the party"))
	oneBox(false)
	assert(not PartyFrame:IsVisible(), say("hidden again"))

	-- Only tracked quests, and no box without one; it waits for the end of a fight.
	tracked = 0
	ns.Fire("QUEST_WATCH_LIST_CHANGED")
	assert(not box:IsShown(), say("nothing tracked"))
	join("raid")
	assert(not box:IsShown(), say("nothing tracked in a raid"))
	world.fight(true)
	tracked = 1
	ns.Fire("QUEST_WATCH_LIST_CHANGED")
	world.check()
	world.fight(false)
	assert(box:IsShown() and #ns.Quests.List() == 1, say("a tracked quest is back"))
	tracked = 0
	oneBox(true)
	join(nil)
	assert(box:IsShown() and #ns.Quests.List() > 0, say("the one box lists the log then, as before"))
	tracked = 3
	oneBox(false)

	-- Blizzard's tracker in place of ours stands in the same box.
	ns.Set("questBox", false)
	local clip = ForeverywhereTouchTrackerClip
	assert(clip:IsShown() and not box:IsShown() and place(clip) == own:match("^[^|]+%d"), say("Blizzard's tracker in the quests' own place"))
	ns.Set("questBox", true)

	-- Unit frames off: the game places the group frames, and Edit Mode has no box for them.
	ns.Set("hudUnitFrames", false)
	for _, def in ipairs(ns.Elements()) do if def.id == "apart:party" then assert(not def.when() and not def.frame:IsShown(), say("no box")) end end
	ns.Set("hudUnitFrames", true)

	-- Reset: the default, not the one box's place. The whole reset clears both sides.
	EM.Enter()
	EM.Reset("apart:quests")
	local column = ns.HudRects().tracker
	near(world.rect(box), column.l, say("Reset"))
	near(select(2, world.rect(box)), column.t, say("Reset, top"))
	EM.Discard()
	if EM.IsOpen() then EM.Exit() end
	assert(place(box) == own:match("^[^|]+%d"), say("Cancel after Reset"))
	EM.ResetAll()
	for _, id in ipairs({ "quests", "apart:quests", "apart:party", "apart:raid" }) do assert(ns.char.layout[id] == nil, say("whole reset, " .. id)) end
	oneBox(true)
	near(world.rect(box), ns.HudRects().tracker.l, say("whole reset, one box"))
end

-- The first places cover neither each other nor the minimap, chat, player, target, stick or wheel, in a group or alone.
for i, screen in ipairs(SCREENS) do
	group, world.group, tracked = nil, nil, 3
	boot(newChar(), nil, screen)
	local alone = place(box)
	oneBox(false)
	assert(place(box) == alone, i .. ": alone the quests stay where they are")
	for _, kind in ipairs({ "party", "raid" }) do
		join(kind)
		assert(place(box) == alone, i .. ": and in a group")
		local r, W, H = ns.HudRects(), ns.Screen()
		local side = W - ns.WheelLeft()
		local rects = { quests = r.tracker, party = r.party, raid = r.raid, minimap = r.minimap, chat = r.chat, player = r.player, target = r.target,
			stick = { l = 0, t = r.stickTop, r = W * 0.38, b = H }, wheel = { l = W - side, t = H - side, r = W, b = H } }
		for _, a in ipairs({ "quests", "party", "raid" }) do
			for name, b in pairs(rects) do
				local x = rects[a]
				assert(name == a or x.r <= b.l + 0.1 or b.r <= x.l + 0.1 or x.b <= b.t + 0.1 or b.b <= x.t + 0.1, ("screen %d: %s over %s"):format(i, a, name))
			end
			assert(rects[a].l >= 0 and rects[a].t >= 0 and rects[a].r <= W and rects[a].b <= H, a .. " on the screen")
		end
	end
end

-- Upright (the fishing mode) has a column each already: the setting changes nothing there, also with places of their own.
C_CVar = { SetTempCVar = function() end, RemoveTempCVar = function() end }
GetProfessions = function() return nil, nil, nil, 4 end
GetCurrentKeyBoardFocus, UpdateWindow, SetOverrideBinding = function() end, function() end, function() end
table.insert(world.FILES, "Upright")
local upright = {}
for i, on in ipairs({ true, false }) do
	group, world.group = nil, nil
	local char = newChar()
	char.layout = { ["apart:quests"] = { point = "TOPLEFT", x = 5, y = 5, h = 90 }, ["apart:party"] = { point = "CENTER", x = 5, y = 5, visible = false } }
	ns = world.boot({ char = char, db = { settings = { values = { hudOneBox = on }, at = {} } }, fishing = true, screen = { w = 1440, h = 3120, density = 3.75, cutout = 0 }, frames = gameFrames,
		core = { "Line", "Control", "Beacon", "Haptics" }, setup = function(n) n.Hub = { AddPage = function() end, Refresh = function() end, IsOpen = function() return false end } end })
	box, bar = ns.Quests.frame, ns.HudTabs.frame()
	assert(ns.Fishing(), "upright")
	join("party")
	assert(not bar:IsVisible() and box:IsShown() and PartyFrame:IsVisible(), "upright: both show")
	upright[i] = places()
end
assert(upright[1] == upright[2], "upright: the same places")

io.write("hudboxes_spec ok\n")

-- Run from the repo root: lua app/src/test/lua/menuorder_spec.lua
-- The order of the gear's list: hold an entry, then drag it. Saved per character, reset in the settings window, and nothing else changes.
dofile("app/src/test/lua/guard.lua")
local world = dofile("app/src/test/lua/grid_world.lua")
local function eq(a, b, msg) if a ~= b then error((msg or "") .. "\n  expected " .. tostring(b) .. "\n  got      " .. tostring(a), 2) end end
local DEFAULT = "gamemenu forevergo quickoptions character spellbook professions talents map quest achievements social lfg guide collections shop"
local ALWAYS = "gamemenu forevergo quickoptions character spellbook professions talents map quest social lfg"
local EXTRAS = { "AchievementMicroButton", "EJMicroButton", "CollectionsMicroButton", "StoreMicroButton" }

-- Saved data as text, keys sorted: the same text is the same file. It loads again, as the client does at the next login.
local function text(v)
	if type(v) ~= "table" then return type(v) == "string" and ("%q"):format(v) or tostring(v) end
	local keys, out = {}, {}
	for k in pairs(v) do keys[#keys + 1] = k end
	table.sort(keys, function(a, b) return type(a) .. tostring(a) < type(b) .. tostring(b) end)
	for i, k in ipairs(keys) do out[i] = "[" .. text(k) .. "]=" .. text(v[k]) end
	return "{" .. table.concat(out, ",") .. "}"
end
local function reload(v) return assert(load("return " .. text(v)))() end

local ns, api, page
local files = {}
for i, name in ipairs(world.FILES) do files[i] = name end
files[#files + 1] = "HubLayout"
-- extras: the four micro buttons that not every client has.
local function boot(char, extras, screen)
	for _, name in ipairs(EXTRAS) do _G[name] = nil end
	ns = world.boot({ char = char, forms = 3, files = files, screen = screen, setup = function(new)
		if extras then for _, name in ipairs(EXTRAS) do CreateFrame("Button", name, UIParent) end end
		new.Hub = { AddPage = function(_, spec) page = spec end, Open = function() return true end, Close = function() end, IsOpen = function() return false end, Refresh = function() page.refreshed = (page.refreshed or 0) + 1 end }
	end })
	api = ns.Buttons
end
local function gear() world.click(world.named.ForeverywhereTouchMenu) end
local function open() if not api.rail:IsShown() then gear() end assert(ns.railOpen, "the list is open") end
local function close() if api.rail:IsShown() then gear() end end
local function middle(f) local l, t, r, b = world.rect(f) return (l + r) / 2, (t + b) / 2 end
-- What the player sees, top to bottom.
local function list()
	open()
	local rows, ids = {}, {}
	for id, b in pairs(api.railEntries) do if b:IsVisible() then rows[#rows + 1] = { id, select(2, middle(b)) } end end
	table.sort(rows, function(a, b) return a[2] < b[2] end)
	for i, row in ipairs(rows) do ids[i] = row[1] end
	return table.concat(ids, " ")
end
-- Nothing is left of a hold: even places, full strength, every entry takes a tap.
local function atRest(what)
	local last
	for id in list():gmatch("%S+") do
		local b = api.railEntries[id]
		local _, y = middle(b)
		assert(b.alpha == 1 and b:IsEnabled() and not b.fwtSlot.down and b:GetFrameLevel() == api.railEntries.gamemenu:GetFrameLevel(), what .. ": " .. id)
		assert(not last or math.abs(y - last - ns.Dp(46)) < 0.01, what .. ": the place of " .. id)
		last = y
	end
end

-- The finger, as the app passes it on (GestureReducer.kt) ----------------------------------------------------------------------------
local activated, pressed = 0, nil
local function count() for _, b in pairs(api.railEntries) do if not b.counted then b.counted = true b:HookScript("PostClick", function() activated = activated + 1 end) end end end
local function frames(n) for _ = 1, n do world.tick(0.02) end end
local function press()
	pressed, world.down = world.at(world.mouse[1], world.mouse[2]), true
	if pressed and pressed.scripts.OnMouseDown then pressed.scripts.OnMouseDown(pressed, "LeftButton") end
end
-- A click only where the press was, on a button that takes one. held: the app then parks the cursor in the same moment.
local function release(held)
	local at = world.at(world.mouse[1], world.mouse[2])
	world.down = false
	if pressed and pressed.scripts.OnMouseUp then pressed.scripts.OnMouseUp(pressed, "LeftButton") end
	if at and at == pressed and at:IsEnabled() and at.kind == "Button" then world.click(at) end
	if held then world.mouse = { 0, 0 } end
	frames(1)
end
local function moveTo(x, y, steps)
	local fx, fy = world.mouse[1], world.mouse[2]
	for i = 1, steps or 6 do
		world.mouse = { fx + (x - fx) * i / (steps or 6), fy + (y - fy) * i / (steps or 6) }
		frames(1)
	end
end
local function touch(id)
	open() count()
	world.mouse = { middle(api.railEntries[id]) }
	eq(world.at(world.mouse[1], world.mouse[2]), api.railEntries[id], "the finger is on " .. id)
	frames(2)
end
local function hold(id)
	touch(id)
	world.hold(api.railEntries[id], world.mouse[1], world.mouse[2])
	frames(5)
end
local function tap(id) touch(id) press() release() end
-- rows: how many places down (up: negative). The finger follows the place it wants, as a player's does, while the list scrolls.
local function drag(id, rows, stay)
	hold(id)
	local _, start = middle(api.railEntries[id])
	local _, first = world.rect(api.railChild)
	local goal = start - first + rows * ns.Dp(46)
	press()
	local _, top, _, bottom = world.rect(api.railScroll)
	for _ = 1, 400 do
		local _, y = middle(api.railEntries[id])
		_, first = world.rect(api.railChild)
		local way = first + goal - y
		if math.abs(way) < 1 then break end
		world.mouse = { world.mouse[1], math.max(top + 1, math.min(bottom - 1, world.mouse[2] + math.max(-8, math.min(8, way)))) }
		frames(1)
	end
	if not stay then release(true) end
end
local function scrollTo(id)
	open()
	local _, y = middle(api.railEntries[id])
	local _, top, _, bottom = world.rect(api.railScroll)
	api.RailScrollTo(api.railScroll:GetVerticalScroll() + y - (top + bottom) / 2)
end
-- The list's own frames (an entry goes by its label), and the shared tooltip.
local function inList(name)
	for _, b in pairs(api.railEntries) do if b.name == name then return true end end
	return name:find("MenuRail", 1, true) ~= nil or name == "GameTooltip"
end
local function reset()
	local button, opts
	local none = function() end
	page.build({ content = CreateFrame("Frame", nil, CreateFrame("ScrollFrame")) }, { Section = none, Choice = none, Info = none, Stepper = none,
		Button = function(label, fn, o) if label == "Reset menu order" then button, opts = fn, o end return { button = CreateFrame("Button") } end })
	return button, not opts.disabled()
end

for _, mode in ipairs({ "wheel", "grid" }) do
	local fresh = function() return { mode = mode == "grid" and "grid" or nil, quickSeed = 1, quick = { n = 1, slotless = 1, list = { { kind = "spell", id = 9, name = "Nine" } } }, wheelSets = { v = 1, migrated = 1, [1] = { { kind = "spell", id = 7, name = "Seven" }, { kind = "spell", id = 8, name = "Eight" } } }, buttonPlaces = 4,
		layout = { menu = { link = "wheel", x = 40, y = -90, scale = 1.2, visible = true }, bags = { link = "wheel", x = 9, y = -100, scale = 1, visible = true } } } end

	-- 1. Without a change: the default list, nothing saved, nothing to reset.
	boot(fresh(), true)
	eq(list(), DEFAULT, "default")
	boot(fresh())
	eq(list(), ALWAYS, "default, without the entries this client lacks")
	close()
	local before, account, place = text(ns.char), text(ns.db), { world.rect(world.named.ForeverywhereTouchMenu) }
	local screen = world.snapshot(inList)
	assert(ns.char.menuOrder == nil and not select(2, reset()), "Reset is off")
	assert(before:find('"Seven"', 1, true) and before:find('"Nine"', 1, true) and (mode == "wheel" or before:find('["grid"]', 1, true)), "there is data to keep")
	ns.Dirty(false)

	-- 2. A tap acts as ever; short slides, long slides and a hold alone move nothing.
	activated = 0
	tap("map") eq(activated, 1, "a tap") eq(ns.railOpen, false, "closes the list")
	touch("map") press() moveTo(world.mouse[1], world.mouse[2] + ns.Dp(6), 2) release() eq(activated, 2, "a shaky tap is a tap") eq(list(), ALWAYS)
	touch("character") press() moveTo(world.mouse[1], world.mouse[2] - ns.Dp(60)) release()
	eq(activated, 2) eq(list(), ALWAYS, "a swipe moves nothing") assert(api.railScroll:GetVerticalScroll() > ns.Dp(40), "it scrolls") atRest("a swipe")
	close()
	GameTooltip.shown = false
	hold("character")
	assert(api.railEntries.character.alpha == 1 and api.railEntries.map.alpha < 1, "a held entry stands out")
	assert(not GameTooltip.shown, "no tooltip")
	-- The client may send a disabled button no release.
	ns.Slot.Press(api.railEntries.character, true)
	world.mouse = { 0, 0 } frames(1)
	eq(activated, 2, "a hold opens nothing") eq(list(), ALWAYS) atRest("a hold let go")
	hold("character") press() moveTo(world.mouse[1], world.mouse[2] + ns.Dp(12), 2) release(true)
	eq(activated, 2, "nor a hold and a short slide") eq(list(), ALWAYS, "under half a row: back where it was") atRest("a short slide")
	-- A two-finger turn from an entry: the right button stays down and the cursor goes. No pick up is left behind.
	hold("character") moveTo(world.mouse[1] - 40, world.mouse[2]) atRest("a turn")
	eq(text(ns.char), before, "nothing saved") assert(not ns.IsDirty())
	tap("character") eq(activated, 3, "the next tap works")

	-- 3. Hold, then drag: up, down, past both ends.
	page.refreshed = 0
	scrollTo("map") drag("map", -4)
	local moved = "gamemenu forevergo quickoptions map character spellbook professions talents quest social lfg"
	eq(list(), moved, "map up") atRest("a drop") eq(activated, 3, "letting go opens nothing") assert(ns.IsDirty() and page.refreshed == 1)
	eq(ns.railOpen, true, "the list stays open")
	-- The rest of the saved data, the account's, and everything else on the screen: the same.
	close()
	local function others()
		local order = ns.char.menuOrder
		ns.char.menuOrder = nil
		local out = text(ns.char)
		ns.char.menuOrder = order
		return out
	end
	eq(others(), before, "the wheel's and the grid's data")
	eq(text(ns.db), account, "the account's data")
	for i, v in ipairs({ world.rect(world.named.ForeverywhereTouchMenu) }) do eq(v, place[i], "the gear") end
	for name, line in pairs(world.snapshot(inList)) do
		if screen[name] then eq(line, screen[name], name) end
	end

	-- 4. A login, the other layout, and a client with more entries: the saved order holds, the ones that came are at their default neighbours.
	boot(reload(ns.char))
	eq(list(), moved, "after a login")
	close()
	assert(ns.Grid.SetMode(mode == "grid" and "wheel" or "grid")) world.update()
	eq(list(), moved, "in the other layout") close()
	assert(ns.Grid.SetMode(mode)) world.update()
	boot(reload(ns.char), true)
	eq(list(), "gamemenu forevergo quickoptions map character spellbook professions talents quest achievements social lfg guide collections shop", "entries that come")
	-- One of them moved, gone, others moved meanwhile, back.
	scrollTo("shop") drag("shop", -3)
	eq(list(), "gamemenu forevergo quickoptions map character spellbook professions talents quest achievements social shop lfg guide collections")
	boot(reload(ns.char))
	eq(list(), moved, "gone")
	api.RailScrollTo(0) drag("gamemenu", 1)
	eq(list(), "forevergo gamemenu quickoptions map character spellbook professions talents quest social lfg")
	boot(reload(ns.char), true)
	eq(list(), "forevergo gamemenu quickoptions map character spellbook professions talents quest achievements social shop lfg guide collections", "back at its saved place")

	-- 5. Dragged by hand to the default order: the same as never changed. And Reset.
	boot(reload(ns.char))
	api.RailScrollTo(0) drag("gamemenu", -1)
	assert(ns.char.menuOrder, "shop is still moved")
	-- With the grid that the switch in 4 made.
	before = others()
	local run, on = reset()
	assert(on, "Reset is on")
	ns.Dirty(false) run() assert(ns.IsDirty())
	close() eq(list(), ALWAYS, "reset") eq(text(ns.char), before, "nothing left of it") assert(not select(2, reset()), "off again")
	api.RailScrollTo(0) drag("forevergo", 1) assert(ns.char.menuOrder)
	drag("forevergo", -1) eq(list(), ALWAYS) eq(ns.char.menuOrder, nil, "the default order is not saved")

	-- 6. The list scrolls while the finger is near an end, and the entry goes along: first to last and back.
	api.RailScrollTo(0)
	drag("gamemenu", 0, true)
	local _, top, _, bottom = world.rect(api.railScroll)
	frames(20) eq(api.railScroll:GetVerticalScroll(), 0, "a finger that rests at an end does not scroll")
	moveTo(world.mouse[1], bottom - ns.Dp(5)) frames(120)
	assert(math.abs(api.railScroll:GetVerticalScroll() - (api.railChild:GetHeight() - api.railScroll:GetHeight())) < 0.01, "at the bottom")
	release(true)
	eq(list(), "forevergo quickoptions character spellbook professions talents map quest social lfg gamemenu") atRest("at the bottom")
	assert(api.railScroll:GetVerticalScroll() > 0, "a drop does not scroll")
	drag("gamemenu", 0, true) moveTo(world.mouse[1], top - ns.Dp(4)) frames(120) release(true)
	eq(list(), ALWAYS, "and back to the top") eq(api.railScroll:GetVerticalScroll(), 0) atRest("at the top")
	-- Picked up at the bottom end and dragged away from it: the list does not run the other way.
	open() api.RailScrollTo(0)
	local low
	for id in ALWAYS:gmatch("%S+") do if select(2, middle(api.railEntries[id])) < bottom - ns.Dp(2) then low = id end end
	hold(low) press() moveTo(world.mouse[1], world.mouse[2] - ns.Dp(12), 8) eq(api.railScroll:GetVerticalScroll(), 0) release(true)
	api.RailScrollTo(ns.Dp(46)) hold("forevergo") press() moveTo(world.mouse[1], world.mouse[2] + ns.Dp(6), 8) eq(api.railScroll:GetVerticalScroll(), ns.Dp(46), "nor at the top") release(true)
	eq(list(), ALWAYS)
	close()

	-- 7. Combat: no pick up in it, and one under way ends without a change. Nothing blocked (world.check).
	local calm = list()
	local saved = text(ns.char)
	drag("map", -2, true)
	world.fight(true)
	frames(3)
	local entry = api.railEntries.map
	world.hold(entry, middle(entry))
	moveTo(world.mouse[1], world.mouse[2] - 80) release(true)
	for id, b in pairs(api.railEntries) do assert(b.alpha == 1 and b:IsEnabled(), "a hold in combat does nothing: " .. id) end
	world.fight(false)
	frames(2)
	eq(text(ns.char), saved, "a drag cut off by combat") eq(list(), calm) atRest("after combat")
	scrollTo("map") drag("map", -1) assert(list() ~= calm, "works at once after combat")
	-- The list closed or laid out again under the finger: no change either.
	reset()()
	close() open() scrollTo("map") drag("map", -2, true) close() release(true) eq(list(), ALWAYS, "closed under the finger") atRest("closed")
	scrollTo("map") drag("map", -2, true) ns.Fire("FWT_SCREEN") release(true) eq(list(), ALWAYS, "a new screen size") atRest("laid out again")
	eq(text(ns.char), before)
end

-- 8. A saved order from another version ----------------------------------------------------------------------------------------------
local function saved(order) return { quickSeed = 1, quick = { n = 0, slotless = 1 }, layout = {}, menuOrder = order } end
local function ids(s) local out = {} for id in s:gmatch("%S+") do out[#out + 1] = id end return out end
-- One it does not know (quest, and the first, gamemenu) stands after the entry it follows by default; the player's keep their order.
boot(saved(ids("map lfg social character spellbook professions talents forevergo quickoptions")))
eq(list(), "gamemenu map quest lfg social character spellbook professions talents forevergo quickoptions", "new entries")
-- One that is gone is skipped, and no longer saved after the next move. A damaged list is no error.
boot(saved(ids("map oldthing map " .. ALWAYS)))
eq(list(), "map gamemenu forevergo quickoptions character spellbook professions talents quest social lfg", "an entry that is gone, one twice")
drag("map", 1)
eq(list(), "gamemenu map forevergo quickoptions character spellbook professions talents quest social lfg")
assert(not text(ns.char.menuOrder):find("oldthing", 1, true), "dropped")
boot(saved(ids("oldthing " .. ALWAYS)))
eq(list(), ALWAYS) assert(not select(2, reset()), "only a gone entry: nothing to reset")
for _, bad in ipairs({ "text", 5, true, {}, { 1, {}, "map" } }) do
	boot(saved(bad))
	assert(#ids(list()) == #ids(ALWAYS), "damaged")
end

-- 9. Every entry to every place, on a phone and on a fold.
for _, screen in ipairs({ { w = 3120, h = 1440, density = 3.75, cutout = 100 }, { w = 2184, h = 1968, density = 2.6, cutout = 0 } }) do
	boot(saved(nil), false, screen)
	for from = 1, 11 do
		for to = 1, 11 do
			api.ResetMenuOrder()
			close()
			local want = ids(ALWAYS)
			local id = table.remove(want, from)
			table.insert(want, to, id)
			scrollTo(id)
			drag(id, to - from)
			eq(list(), table.concat(want, " "), ("%s from %d to %d"):format(id, from, to))
		end
	end
end

io.write("menuorder_spec ok\n")

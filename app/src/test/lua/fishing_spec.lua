-- Run from the repo root: lua app/src/test/lua/fishing_spec.lua
-- The fishing mode: the whole wheel on an upright screen, Fishing on its main button while no target is picked, one action a tap and nothing
-- by itself, and every saved place and every button as it was afterwards, in a fight and with a size that comes in two steps too.
dofile("app/src/test/lua/guard.lua")
local world = dofile("app/src/test/lua/grid_world.lua")
table.insert(world.FILES, "Quests")
table.insert(world.FILES, "Chat")
table.insert(world.FILES, "Upright")

-- The game's chat: a docked window with its tab and typing line, and one the player pulled out.
local function chatWorld()
	CHAT_FRAMES, ACTIVE_CHAT_EDIT_BOX = { "ChatFrame1", "ChatFrame3" }, nil
	local dock = CreateFrame("Frame", "GeneralDockManager", UIParent)
	for i, name in ipairs(CHAT_FRAMES) do
		local frame, box, tab = CreateFrame("Frame", name, UIParent), CreateFrame("Frame", name .. "EditBox", UIParent), CreateFrame("Frame", name .. "Tab", i == 1 and dock or UIParent)
		frame.isDocked = i == 1 or nil
		frame:SetPoint("BOTTOMLEFT", UIParent, "BOTTOMLEFT", 100 * i, 20)
		frame:SetSize(300, 60)
		box:SetPoint("TOPLEFT", frame, "BOTTOMLEFT", -5, -2)
		box:SetSize(300, 32)
		function box:GetNumPoints() return self:GetPoint(1) and 1 or 0 end
		tab:SetPoint("BOTTOMLEFT", frame, "TOPLEFT", 0, 0)
		tab:SetSize(60, 26)
		_G[name], _G[name .. "EditBox"], _G[name .. "Tab"] = frame, box, tab
	end
	GeneralDockManager = dock
end

-- A quest with an item: its secure button locks the box in a fight, as in the game.
C_QuestLog = {
	GetNumQuestWatches = function() return 1 end, GetQuestIDForQuestWatchIndex = function() return 11 end, GetLogIndexForQuestID = function(id) return id end,
	GetInfo = function(id) return { title = "Boars", level = 5, questID = id } end, GetQuestObjectives = function() return { { text = "3/8 Boar slain" } } end,
	IsComplete = function() return false end,
}
GetQuestLogSpecialItemInfo = function() return "|Hitem:555|h[Rod]|h", 134400, 1, false end
GetQuestLogSpecialItemCooldown = function() return 0, 0, 1 end

-- Galaxy S26: 2340x1080, the game 1360x628 of it, and the same phone upright.
local function flat() return { w = 2340, h = 1080, density = 2.8125, heightIn = 2.7, cutout = 34, follows = true } end
local function upright() return { w = 1080, h = 2340, density = 2.8125, heightIn = 5.9, cutout = 0, top = 34, middle = true, rects = {} } end
local KEY, FISHING = "CTRL-SHIFT-F8", "Spell 7620"
local cvars, profession, chords, ns
-- The client's own: no icon. What is there already is not set again.
GetCVar = function(name) return cvars[name] or name:find("^SoftTargetIcon") and "0" or "1" end

local function text(v, depth)
	if type(v) ~= "table" then return tostring(v) end
	local keys, out = {}, {}
	for k in pairs(v) do keys[#keys + 1] = tostring(k) end
	table.sort(keys)
	for _, k in ipairs(keys) do out[#out + 1] = k .. "=" .. text(v[k] == nil and v[tonumber(k)] or v[k]) end
	return "{" .. table.concat(out, ",") .. "}"
end
local function saved() return text(ForeverGoCharDB) .. text(ForeverGoDB) end

local function copy(v)
	if type(v) ~= "table" then return v end
	local out = {}
	for k, x in pairs(v) do out[k] = copy(x) end
	return out
end
local function boot(char, fishing, screen, db, frames)
	cvars, chords, profession = {}, {}, 4
	C_CVar = { SetTempCVar = function(name, v) cvars[name] = v end, RemoveTempCVar = function(name) cvars[name] = nil end }
	GetProfessions = function() return nil, nil, nil, profession end
	GetCurrentKeyBoardFocus, UpdateWindow = function() end, function() end
	SetOverrideBindingClick = function(_, _, key, target, button) chords[key] = { target, button } end
	SetOverrideBinding = function() end
	RegisterAttributeDriver = nil
	ns = world.boot({
		char = char, db = db, forms = 3, fishing = fishing, screen = screen or flat(), pixels = screen and { screen.w, screen.h } or { 1360, 628 },
		screens = fishing and { screen and flat() or upright() } or nil, core = { "Line", "Control", "Beacon", "Haptics" }, frames = frames,
		setup = function(n) n.Hub = { AddPage = function(id, page) world.page = page end, Refresh = function() end, Open = function(id) world.opened = id end, Close = function() end, IsOpen = function() return false end } end,
	})
	return ns
end
-- The app's key: what is bound to it runs, a click binding on its frame.
local function chord(key)
	local target = assert(chords[key], key)
	world.click(world.named[target[1]], target[2])
end
local function turn(on)
	world.resize(on and 628 or 1360, on and 1360 or 628)
	chord(on and "CTRL-SHIFT-F6" or "CTRL-SHIFT-F7")
end
local function channel(what) world.channeling = what world.update() world.check() end

-- The game's end of KEY: what a press and its release do, by the binding of that moment. did: every action, in order.
local CAST, REEL = "CLICK ForeverGoFishingKey:LeftButton", "INTERACTTARGET"
local did, tooFar = {}, false
local MACRO = {
	["/cast"] = function(spell) did[#did + 1] = "cast " .. spell channel(spell) end,
}
local function phase(down)
	local bound = world.bindings[KEY]
	local name, mouse = (bound or ""):match("^CLICK (.+):(.+)$")
	if name then
		local f, wanted = world.named[name], false
		for _, click in ipairs(f.clicks) do wanted = wanted or click == (down and "AnyDown" or "AnyUp") or click == mouse .. (down and "Down" or "Up") end
		if not wanted or f.attrs.useOnKeyDown ~= down then return end

		assert(f.attrs.type == "macro")
		for line in f.attrs.macrotext:gmatch("[^\n]+") do
			local command, rest = line:match("^(%S+)%s*(.*)$")
			MACRO[command](rest)
		end
	elseif bound == REEL and down then
		-- A selected target comes before the bobber.
		did[#did + 1] = world.target and "talk" or tooFar and "too far" or "reel in"
		if did[#did] == "reel in" then channel(false) end
	end
end
-- One tap: what it did. held: seconds between the press and the release.
local function tap(held)
	did = {}
	phase(true)
	for _ = 1, held or 0 do world.tick(1) end
	phase(false)
	return table.concat(did, ", ")
end
local function icon() return tostring(cvars.SoftTargetIconInteract) .. " " .. tostring(cvars.SoftTargetIconGameObject) .. " " .. tostring(cvars.SoftTargetNameplateSize) end
local function shown(name) return world.named[name]:IsVisible() end
local function feel() return tostring(cvars.SoftTargetInteract) .. " " .. tostring(cvars.SoftTargetInteractArc) .. " " .. tostring(cvars.SoftTargetInteractRange) end
-- The signal line is laid out for each screen, and the mode's own frames are never seen. A tooltip goes where it is shown. A grid never lays out
-- the wheel's header and rows, so there only what shows counts.
local function snapshot()
	return world.snapshot(function(name)
		return name:find("Fishing") or name == "ForeverGoChatPanel" or name == "ForeverGoLine" or name:find("Tip") or name:find("Tooltip") or ns.char.mode == "grid" and not (name ~= "ForeverywhereTouchWheel" and world.named[name] and world.named[name]:IsVisible())
	end)
end
local function same(a, b, what)
	for name in pairs(b) do assert(a[name], what .. ": " .. name .. " is new") end
	for name, line in pairs(a) do
		local old, new = {}, {}
		if b[name] ~= line then
			for one in line:gmatch("[^\n]+") do old[#old + 1] = one end
			for one in (b[name] or ""):gmatch("[^\n]+") do new[#new + 1] = one end
			for i = 1, math.max(#old, #new) do assert(old[i] == new[i], ("%s: %s: %s, was %s"):format(what, name, tostring(new[i]), tostring(old[i]))) end
		end
	end
end

local function gridChar()
	return { mode = "grid", buttonPlaces = 4, quickSeed = 1, quick = { n = 0, slotless = 1 }, wheelSets = { v = 1, migrated = 1 },
		grid = { v = 3, pages = 2, sets = { [1] = { { kind = "spell", id = 101, name = "Spell 101" } } } } }
end
local function wheelChar() return { layout = { ["key:STICK"] = nil, wheel = { point = "BOTTOMRIGHT", x = 100, y = 130, scale = 1.1, visible = true } } } end

-- The setting off: none of it is there.
boot(wheelChar(), nil)
assert(not world.named.ForeverGoFishing and not chords["CTRL-SHIFT-F6"] and not ns.Fishing() and not ns.UprightPlace, "nothing without the setting")
assert(not world.named.ForeverywhereTouchRailFishing)

local MAIN = "ForeverywhereTouchWheelMain"
local function wheelButtons()
	local list = { MAIN, "ForeverywhereTouchBags", "ForeverywhereTouchMenu", "ForeverywhereTouchWheelTargetenemy", "ForeverywhereTouchWheelTargetfriend", "ForeverywhereTouchWheelTargetclear" }
	for i = 1, 12 do list[#list + 1] = "ForeverywhereTouchWheel" .. i end
	for i = 1, 4 do list[#list + 1] = "ForeverywhereTouchWheelDot" .. i end
	return list
end
local function caption() return (ns.FishingLine() or {}).caption end

for what, char in pairs({ wheel = wheelChar, grid = gridChar }) do
	boot(char(), true)
	assert(not ns.Fishing() and ns.Secure:IsVisible() and feel() == "nil nil nil", what .. ": a game starts without it")
	-- The game's picture is a rounded share of the phone's.
	world.resize(1360, 628)
	local before, places = saved(), snapshot()

	turn(true)
	assert(ns.Fishing() and ns.Secure:IsVisible() and ns.Wheel.Shown() and saved() == before, what .. ": the wheel is up, nothing saved going in")
	assert(feel() == "3 2 40")
	assert(icon() == "1 1 40", what .. ": the game's own icon over the bobber, larger")

	-- Every button of the wheel in the lower right, over the edge of nothing, and each takes its tap.
	local W, H = ns.Screen()
	local corner = { l = W - ns.Dp(ns.FISHING_DP.wheel), t = H - ns.Dp(ns.FISHING_DP.wheel) }
	local seen = 0
	for _, name in ipairs(wheelButtons()) do
		local f = world.named[name]
		if f and f:IsVisible() then
			seen = seen + 1
			local l, t, r, b = world.rect(f)
			assert(l >= corner.l and t >= corner.t and r <= W and b <= H, what .. ": " .. name .. " in the wheel's corner")
			assert(world.at((l + r) / 2, (t + b) / 2) == f, what .. ": " .. name .. " takes taps")
		end
	end
	assert(seen >= 15, what .. ": the whole wheel, " .. seen)
	for i = 1, 3 do
		local l, t, r, b = world.rect(world.named["ForeverywhereTouchStance" .. i])
		assert(l > ns.Dp(80) and r <= W and b <= corner.t and t > H - ns.Dp(ns.FISHING_DP.controls), "the stances over it")
	end

	-- The game's frames stay on the screen, clear of each other and of the buttons.
	local rects = ns.HudRects()
	local function apart(a, b)
		local p, q = rects[a].art or rects[a], rects[b].art or rects[b]
		assert(p.r <= q.l + 0.01 or q.r <= p.l + 0.01 or p.b <= q.t + 0.01 or q.b <= p.t + 0.01, ("%s: %s and %s"):format(what, a, b))
	end
	for _, key in ipairs({ "player", "target", "focus", "minimap", "buff", "debuff", "tracker", "party", "cast", "loot", "chat" }) do
		local box = rects[key].art or rects[key]
		assert(box.l >= 0 and box.r <= W + 0.01 and box.t >= 0 and box.b <= H - ns.Dp(ns.FISHING_DP.cast) + 0.01, what .. ": " .. key .. " on the screen, over the buttons")
	end
	for _, pair in ipairs({ { "player", "target" }, { "player", "minimap" }, { "target", "minimap" }, { "target", "buff" }, { "buff", "debuff" }, { "minimap", "buff" }, { "tracker", "target" }, { "tracker", "buff" }, { "party", "debuff" }, { "chat", "cast" } }) do apart(pair[1], pair[2]) end
	local eight, player, target = ns.Dp(8), rects.player.art, rects.target.art
	assert(player.l == eight and player.t == eight and rects.minimap.t == eight and math.abs(rects.minimap.r - (W - eight)) < 0.01, "from the top edge, in the corners")
	assert(player.r < W * 0.46 and rects.minimap.l > W * 0.54, "clear of the camera between them")
	assert(target.t >= player.b and target.l == player.l and target.r == player.r, "the target right under the player, as large")
	assert(rects.chat.r - rects.chat.l > W * 0.88)

	-- The beacon gives the app the main button's place, and says the same whatever happens to the line.
	local function beacon() return ns.BeaconBits() .. " " .. table.concat(ns.BeaconPayload(), ",") end
	local payload, l, _, r = ns.BeaconPayload(), world.touch(world.named[MAIN])
	assert(payload[1] == 12 and ns.BeaconBits():sub(20, 20) == "1")
	assert(math.abs((payload[2] * 256 + payload[3]) / 65535 - l / W) < 0.002 and math.abs((payload[6] * 256 + payload[7]) / 65535 - r / W) < 0.002)

	-- Without a target the main button is Fishing. While the player channels that, it is the game's own Interact with Target.
	assert(world.bindings[KEY] == CAST and caption() == "Fish" and ns.Context.Kind() == "fishing")
	local cast, quiet = world.named.ForeverGoFishingKey, beacon()
	assert(cast.attrs.type == "macro" and cast.attrs.macrotext == "/cast " .. FISHING and cast.attrs.useOnKeyDown == true and #cast.clicks == 1)
	channel(FISHING)
	assert(world.bindings[KEY] == REEL and caption() == "Reel in")
	assert(beacon() == quiet, "the app does not learn about the line")
	-- Another channelled spell is no line.
	channel("Hearthstone")
	assert(world.bindings[KEY] == CAST and caption() == "Fish")
	channel(FISHING)
	-- Time alone does nothing, with the finger down or not.
	local bound = text(world.bindings)
	world.down = true
	for _ = 1, 40 do world.tick(1) end
	world.down = false
	assert(text(world.bindings) == bound and beacon() == quiet)
	channel(false)
	assert(world.bindings[KEY] == CAST)

	-- A tap is one action. The release after a reel-in comes with KEY back on the cast, and a finger that stays down adds nothing.
	for _, held in ipairs({ 0, 10 }) do
		assert(tap(held) == "cast " .. FISHING and world.bindings[KEY] == REEL, what)
		assert(tap(held) == "reel in" and world.bindings[KEY] == CAST, what .. ": the release does not cast")
	end
	phase(false)
	assert(#did == 1 and world.bindings[KEY] == CAST, "a release alone does nothing")

	-- With a target, and in a fight, the main button is the wheel's own, on both screens.
	world.setTarget(true)
	assert(world.bindings[KEY] == REEL and not caption() and ns.Context.Kind() ~= "fishing" and feel() == "nil nil nil", what .. ": a target")
	world.setTarget(false)
	assert(world.bindings[KEY] == CAST and caption() == "Fish" and feel() == "3 2 40", what .. ": and without it again")
	world.fight(true)
	assert(world.bindings[KEY] == REEL and not caption(), what .. ": a fight")
	world.fight(false)
	assert(caption() == "Fish" and feel() == "3 2 40")

	-- The bobber is too far: the next tap tries again, and casts once the line is in.
	tooFar = true
	assert(tap() == "cast " .. FISHING and tap() == "too far" and world.bindings[KEY] == REEL)
	channel(false)
	tooFar = false
	assert(tap() == "cast " .. FISHING and tap() == "reel in", what .. ": never dead")

	-- Two minutes without a tap, with the line in and out.
	for _, line in ipairs({ false, FISHING }) do
		channel(line)
		did = {}
		local was = text(world.bindings)
		for _ = 1, 120 do world.tick(1) end
		assert(#did == 0 and text(world.bindings) == was and world.channeling == line, "nothing by itself")
	end
	channel(false)

	-- Nothing can be moved or hidden here: that would be saved for the other screen.
	ns.SetPlace("wheel", { point = "CENTER", x = 1, y = 2 })
	ns.EditMode.Enter()
	assert(not ns.EditMode.IsOpen() and saved() == before, "no moves")

	turn(false)
	assert(not ns.Fishing() and feel() == "nil nil nil" and icon() == "nil nil nil" and not caption(), what .. ": all back")
	assert(saved() == before, what .. ": saved data unchanged, byte for byte")
	same(places, snapshot(), what .. " afterwards")

	-- A fight locks the buttons. Back from the mode they still are where they were, at once, and nothing is blocked. The Quest box follows after it.
	turn(true)
	world.fight(true)
	turn(false)
	assert(not ns.Fishing() and saved() == before)
	for name in pairs(places) do
		local f = world.named[name]
		local ours = f and name:find("^ForeverywhereTouch[WBSQKP]") and f.protected and f:IsVisible()
		if ours and world.rect(f) and not name:find("Rail") and not name:find("Quests") then
			local l, t, r, b = world.rect(f)
			world.rects = world.rects or {}
			world.rects[name] = { l, t, r, b }
		end
	end
	world.fight(false)
	same(places, snapshot(), what .. " after the fight")
	local count = 0
	for name, was in pairs(world.rects) do
		count = count + 1
		local now = { world.rect(world.named[name]) }
		for i = 1, 4 do assert(now[i] and math.abs(now[i] - was[i]) < 0.6, ("%s: %s was elsewhere in the fight (%s, %s)"):format(what, name, was[i], tostring(now[i]))) end
	end
	assert(count > 5, "checked " .. count)
	world.rects = nil

	-- Into it in a fight: the buttons only keep their size, and take their places after it.
	world.fight(true)
	turn(true)
	assert(ns.Fishing() and ns.Secure:IsVisible())
	world.fight(false)
	assert(ns.Secure:GetScale() == 1 and world.rect(world.named[MAIN]) > ns.Screen() - ns.Dp(ns.FISHING_DP.wheel))
	turn(false)
	same(places, snapshot(), what .. " after a fight that began it")
	assert(saved() == before)
	-- In and out in one fight.
	world.fight(true)
	turn(true)
	turn(false)
	world.fight(false)
	same(places, snapshot(), what .. " in and out in a fight")

	-- The app cannot read the signal line and sends its key again, in a fight by now: nothing changes, on both screens.
	local function again(on, scale, when)
		assert(math.abs(ns.Secure:GetScale() - scale) < 1e-6, ("%s: %s: scale %s"):format(what, when, ns.Secure:GetScale()))
		local was = snapshot()
		for _ = 1, 2 do
			chord(on and "CTRL-SHIFT-F6" or "CTRL-SHIFT-F7")
			same(was, snapshot(), what .. ": " .. when .. ", the key again")
		end
	end
	turn(true)
	world.fight(true)
	again(true, 1, "upright before the fight")
	turn(false)
	again(false, 1, "back in the fight")
	turn(true)
	again(true, 628 / 1360, "a first press in the fight")
	turn(false)
	again(false, 1, "and back from that")
	world.fight(false)
	same(places, snapshot(), what .. " after keys sent again")
	world.fight(true)
	again(false, 1, "back before the fight")
	world.fight(false)
	same(places, snapshot(), what .. " after FISH_OFF sent again")

	-- A UI load in the mode, then out of it: that asks for another one, and then all is as after a load without the mode.
	local mine, account = copy(ForeverGoCharDB), copy(ForeverGoDB)
	local grid = text(mine.grid)
	boot(copy(mine), true, nil, copy(account))
	local plain = saved()
	boot(copy(mine), true, upright(), copy(account))
	assert(ns.Fishing() and ns.Wheel.Shown() and caption() == "Fish" and not ns.reloadWanted, "still there after a UI load")
	-- These buttons were made upright, so a fight finds them right there and too small on the other screen.
	world.fight(true)
	again(true, 1, "upright since the UI load")
	turn(false)
	again(false, 2340 / 1080, "out of it in the fight")
	turn(true)
	again(true, 1, "and upright again")
	world.fight(false)
	turn(false)
	assert(not ns.Fishing() and ns.reloadWanted, "out of it, with a UI load to come")
	assert(text(ForeverGoCharDB.grid) == grid, "the grid is never touched")
	mine, account = copy(ForeverGoCharDB), copy(ForeverGoDB)
	account.layoutDiag = { account.layoutDiag[1] }
	boot(mine, true, nil, account)
	-- The wheel makes itself an empty list of custom buttons; there is nothing in it.
	assert((saved():gsub("list={},?", "")) == (plain:gsub("list={},?", "")), what .. ": a UI load in the mode leaves nothing of it")
end

-- The size in two steps ---------------------------------------------------------------------------------------------------------
-- The client tells the picture's new size first and has the UI's width later. The Jump button was worked out in between, off the screen,
-- and saved as if the player had moved it there. The same on a folding phone, without the mode.
local function ultra() return { w = 3120, h = 1440, density = 3.75, heightIn = 2.8, cutout = 34, follows = true } end
local function ultraUp() return { w = 1440, h = 3120, density = 3.75, heightIn = 6, cutout = 0, top = 34, rects = {}, stick = { size = 146, height = 349 } } end
local function closed() return { w = 2520, h = 1080, density = 2.625, heightIn = 2.562, cutout = 38.857, follows = true } end
local function open()
	return { w = 2184, h = 1968, density = 2.625, heightIn = 5.356, cutout = 0, rects = { stick = { 0.006, 0.58, 0.386, 1 } }, stick = { size = 316.16, height = 314.88 } }
end
for name, case in pairs({ turn = { ultra, ultraUp, { 1414, 652 }, { 652, 1414 }, true }, fold = { closed, open, { 1466, 628 }, { 1010, 910 } } }) do
	for what, char in pairs({ wheel = wheelChar, grid = gridChar }) do
		local first, second = case[3], case[4]
		cvars, chords, profession = {}, {}, 4
		ns = world.boot({ char = char(), forms = 3, fishing = case[5], screen = case[1](), pixels = first, screens = { case[2]() }, core = { "Line", "Control", "Beacon", "Haptics" },
			setup = function(n) n.Hub = { AddPage = function(id, page) world.page = page end, Refresh = function() end, Open = function(id) world.opened = id end, Close = function() end, IsOpen = function() return false end } end })
		world.resize(first[1], first[2])
		local JUMP = "ForeverywhereTouchKeyJUMP"
		local function spot() return text({ world.rect(world.named[JUMP]) }) .. tostring(world.named[JUMP]:IsVisible()) end
		local before, account, places, jump = saved(), text(ForeverGoDB), snapshot(), spot()
		assert(jump:find("true$"), name .. ": the Jump button is there")
		for _ = 1, 2 do
			for _, size in ipairs({ second, first }) do
				world.timers = {}
				world.halfway(size[1], size[2])
				world.later(3)
				assert(text(ForeverGoDB) == account, ("%s, %s: saved in the middle of a new size\n%s\n%s"):format(name, what, account, text(ForeverGoDB)))
				world.resize(size[1], size[2])
				world.later(3)
				world.timers = nil
				world.fire("DISPLAY_SIZE_CHANGED")
				-- What the account has, and the app reads. An open phone's own offsets from the wheel are worked out anew each time.
				assert(text(ForeverGoDB) == account, name .. ", " .. what .. ": saved after a new size")
			end
			assert(saved() == before, name .. ", " .. what .. ": saved after the way back")
			assert(spot() == jump, name .. ": the Jump button is where it was, " .. jump .. " " .. spot())
			same(places, snapshot(), name .. ", " .. what)
		end
	end
end

-- The Quest box, in the left column, moved by the player and hidden in Edit Mode: usable in the mode, and as it was after it.
local QUESTS = "ForeverywhereTouchQuests"
for what, place in pairs({ column = false, moved = { point = "TOPLEFT", x = 300, y = -120, h = 90 }, hidden = { visible = false, v = 2 } }) do
	local char = wheelChar()
	char.layout.quests = place or nil
	boot(char, true)
	world.resize(1360, 628)
	local before = saved()
	local function spot() return text({ world.rect(world.named[QUESTS]) }) end
	local at, visible = spot(), what ~= "hidden"
	local function back(msg) assert(shown(QUESTS) == visible and spot() == at and saved() == before, what .. ": the quests are back " .. msg) end
	back("at the start")
	for _, fight in ipairs({ false, true }) do
		turn(true)
		assert(shown(QUESTS) == visible, what .. ": in the mode as without it")
		if visible then
			local l, t, r, b = world.rect(world.named[QUESTS])
			local rects, W, H = ns.HudRects(), ns.Screen()
			assert(l >= 0 and r <= W and t >= rects.buff.b and l >= W / 2 and b <= H - ns.Dp(ns.FISHING_DP.cast), what .. ": on the right, under the auras")
		end
		world.fire("QUEST_LOG_UPDATE")
		if fight then world.fight(true) end
		turn(false)
		if fight then world.fight(false) end
		back("afterwards")
	end
end

-- The chat: away until its button is tapped, in a fight too, and in landscape as it was.
for _, fight in ipairs({ false, true }) do
	boot(wheelChar(), true, nil, nil, chatWorld)
	world.resize(1360, 628)
	local before, panel = saved(), world.named.ForeverGoChatPanel
	local function visible(name) return _G[name]:IsVisible() end
	local function spots()
		local out = {}
		for _, name in ipairs({ "ChatFrame1", "ChatFrame3", "ChatFrame3Tab", "ChatFrame1EditBox", "GeneralDockManager" }) do
			local f = _G[name]
			assert(f:IsVisible() and f:GetParent() == UIParent, name .. " in landscape")
			out[#out + 1] = name .. text({ world.rect(f) })
		end
		return table.concat(out)
	end
	local function chat() return ns.BeaconPayload()[1] >= 16 end
	local home = spots()
	chord("CTRL-SHIFT-F9")
	assert(spots() == home and not panel:IsShown(), "the key does nothing in landscape")
	for _ = 1, 2 do
		turn(true)
		if fight then world.fight(true) end
		assert(not visible("ChatFrame1") and not visible("ChatFrame1Tab") and not visible("ChatFrame1EditBox") and not visible("ChatFrame3") and not chat(), "closed at first")
		chord("CTRL-SHIFT-F9")
		local quests = ns.HudRects()
		if not fight then assert(quests.tracker.b < select(2, world.rect(panel)), "the Quest box ends above it") end
		assert(visible("ChatFrame1") and visible("ChatFrame1Tab") and visible("ChatFrame1EditBox") and not visible("ChatFrame3") and chat(), "open")
		chord("CTRL-SHIFT-F9")
		assert(not visible("ChatFrame1") and not chat(), "closed again")
		chord("CTRL-SHIFT-F9")
		turn(false)
		if fight then world.fight(false) end
		assert(spots() == home and saved() == before and not chat(), "the chat is back")
	end
end
CHAT_FRAMES, ChatFrame1, ChatFrame3, GeneralDockManager = nil, nil, nil, nil

-- A bite: one strong haptic, once a line and only on the player's own line, upright, with the switch on. It is the one sound about as
-- loud as a splash; a throw is louder, the lake quieter.
local SPLASH, THROW, LAKE = 0.78, 1, 0.33
for _, on in ipairs({ true, false }) do
	local newest, loud, volume, sound = 100, {}, 1, true
	GetCVar = function(name) return name == "Sound_SFXVolume" and tostring(volume) or "1" end
	PlaySound = function(_, _, _, _, _, level)
		assert(level == 0, "heard by nobody")
		if not sound then return end

		newest = newest + 1
		return true, newest
	end
	StopSound = function(handle) assert(handle == newest) end
	C_Sound = { GetSoundScaledVolume = function(handle) return loud[handle] or 0 end }
	local function play(level)
		newest = newest + 1
		loud[newest] = level * volume
	end
	local function flip() return math.floor(ns.BeaconPayload()[1] / 32) % 2 end
	-- The haptics after a sound this loud, half a second long.
	local function felt(level)
		local count, last, press = 0, flip(), ns.BeaconBits()
		if level then play(level) end
		for _ = 1, 5 do
			world.tick(0.1)
			if flip() ~= last then count, last = count + 1, flip() end
		end
		assert(ns.BeaconBits() == press, "no tap")
		return count
	end
	local function wait() for _ = 1, 31 do world.tick(0.1) end end
	local bites = on and 1 or 0
	boot(wheelChar(), true)
	world.resize(1360, 628)
	ns.app.fishingBite = on or nil
	assert(felt(SPLASH) == 0, "landscape")
	turn(true)
	wait()
	assert(felt(SPLASH) == 0 and newest == 102, "no line out: nothing runs")
	channel("Hearthstone")
	wait()
	assert(felt(SPLASH) == 0, "another channel")
	channel(FISHING)
	assert(felt() == 0 and felt(SPLASH) == 0, "a splash in the first seconds of the throw")
	wait()
	assert(felt() == 0 and felt(THROW) == 0 and felt(LAKE) == 0, "other sounds")
	local bound, before = text(world.bindings), saved()
	did = {}
	assert(felt(SPLASH) == bites, "the bite")
	assert(felt(SPLASH) == 0 and #did == 0 and text(world.bindings) == bound and saved() == before, "once, and nothing but the haptic")
	-- Throw again: the state of the button stays, the line is new.
	world.fire("UNIT_SPELLCAST_CHANNEL_START", "party1")
	wait()
	assert(felt(SPLASH) == 0, "another player's channel")
	world.fire("UNIT_SPELLCAST_CHANNEL_START", "player")
	assert(felt(SPLASH) == 0, "its first seconds")
	wait()
	assert(felt(SPLASH) == bites, "a new throw")
	channel(false)
	wait()
	assert(felt(SPLASH) == 0, "the line is in")
	volume = 0.2
	channel(FISHING)
	wait()
	assert(felt(LAKE) == 0 and felt(SPLASH) == bites, "the game turned down")
	channel(false)
	sound = false
	channel(FISHING)
	wait()
	assert(felt() == 0, "the game muted")
	sound, volume = true, 1
	channel(false)
	channel(FISHING)
	wait()
	turn(false)
	assert(felt(SPLASH) == 0, "back in landscape")
	channel(false)
end
PlaySound, StopSound, C_Sound = nil, nil, nil

-- A character that can't fish: the main button is always the wheel's own.
boot(wheelChar(), true)
profession = nil
world.fire("SKILL_LINES_CHANGED")
turn(true)
assert(not caption() and world.bindings[KEY] ~= CAST and ns.Context.Kind() ~= "fishing" and tap() ~= "cast " .. FISHING)
profession = 4
world.fire("SKILL_LINES_CHANGED")
assert(caption() == "Fish" and tap() == "cast " .. FISHING)

-- The gear's entry: there with the setting only, one tap asks the app, on both screens, and it shows whether the mode is on.
local function rail() return world.named.ForeverywhereTouchRailFishing end
local order = { "bags", "quests", "fg" }
local char = wheelChar()
char.menuOrder = copy(order)
boot(char, true)
for _, on in ipairs({ false, true }) do
	if on then turn(true) end
	world.click(world.named.ForeverywhereTouchMenu)
	assert(ns.railOpen and rail():IsVisible(), "in the gear's list, upright " .. tostring(on))
	local taps = ns.BeaconPayload()[11]
	world.click(rail())
	assert(ns.BeaconPayload()[11] == taps + 1 and ns.Fishing() == on, "the app turns the phone, not the addon")
	if ns.railOpen then world.click(world.named.ForeverywhereTouchMenu) end
end
assert(text(ns.char.menuOrder) == text(order), "a saved order stays")
turn(false)
boot(wheelChar(), nil)
world.click(world.named.ForeverywhereTouchMenu)
assert(ns.railOpen and not rail(), "no entry without the setting")

-- With the Virtual pad's setting the app presses once more when the picture lacks rows (TouchScreenKeyTest: its SCREEN key, not FISH_ON). A fight
-- may have begun by then: the size comes back, and no button changes its size or place.
local ROWS = "CTRL-SHIFT-F5"
for what, char in pairs({ wheel = wheelChar, grid = gridChar }) do
	boot(char(), true, nil, nil, function() ForeverGoAppSettings.pad = {} end)
	local want
	UpdateWindow = function() world.resize(want[1], want[2]) end
	local function size() return table.concat({ GetPhysicalScreenSize() }, "x") end
	local function settle() world.now = world.now + 2 world.later(3) world.update() end
	-- The game stays at the smaller of both sizes until a key comes.
	local function turned(on)
		want = on and { 628, 1360 } or { 1360, 628 }
		world.halfway(628, 628)
	end
	local function press(on) chord(on and "CTRL-SHIFT-F6" or "CTRL-SHIFT-F7") settle() end
	local function lost(on, key)
		world.resize(want[1], want[2] - 22)
		chord(key or ROWS)
		settle()
		assert(size() == want[1] .. "x" .. want[2] and ns.Fishing() == on, what .. ": the rows are back")
	end
	-- Where our visible buttons are, to a rounding.
	local function rects()
		local out = {}
		for name, f in pairs(world.named) do
			if name:find("^ForeverywhereTouch[WBSQKP]") and f.protected and f:IsVisible() and not name:find("Rail") and not name:find("Quests") then out[name] = { world.rect(f) } end
		end
		return out
	end
	local function close(was, when)
		local count = 0
		for name, r in pairs(was) do
			local now = { world.rect(world.named[name]) }
			for i = 1, 4 do assert(not r[i] or now[i] and math.abs(now[i] - r[i]) < 0.6, ("%s: %s: %s was elsewhere (%s, %s)"):format(what, when, name, tostring(r[i]), tostring(now[i]))) end
			if r[1] then count = count + 1 end
		end
		assert(count > 5, "checked " .. count)
	end

	world.timers = {}
	settle()
	local landscape, flatRects = snapshot(), rects()
	turned(true)
	press(true)
	local places, uprightRects = snapshot(), rects()
	lost(true)
	same(places, snapshot(), what .. ": out of a fight")
	world.fight(true)
	for _ = 1, 3 do
		lost(true)
		assert(ns.Secure:GetScale() == 1, what .. ": the buttons shrank")
	end
	close(uprightRects, "in the fight")

	-- Back in the same fight, with rows missing there too.
	turned(false)
	press(false)
	assert(not ns.Fishing() and size() == "1360x628")
	close(flatRects, "back in the fight")
	lost(false)
	close(flatRects, "back in the fight, rows missing")
	world.fight(false)
	settle()
	same(landscape, snapshot(), what .. ": back, after the fight")

	-- Into it in a fight, and the first key is lost: the next one still makes the buttons fit, and a press for the rows leaves that.
	world.fight(true)
	turned(true)
	settle()
	assert(ns.Secure:GetScale() == 1 and size() == "628x628", "no key, no change")
	press(true)
	local small = ns.Secure:GetScale()
	assert(ns.Fishing() and size() == "628x1360" and math.abs(small - 628 / 1360) < 1e-6, what .. ": the buttons fit the upright screen")
	lost(true)
	assert(ns.Secure:GetScale() == small)
	world.fight(false)
	settle()
	same(places, snapshot(), what .. ": laid out after the fight")
	assert(ns.Secure:GetScale() == 1 and #world.blocked == 0)
	world.timers = nil
end

-- The buttons run on no timer and don't look at the bobber, the sound or the loot. What notices a bite can press nothing.
local function forbid(file, words)
	local source = assert(io.open("app/src/main/assets/wow/addons/" .. file)):read("a"):gsub("%-%-[^\n]*", "")
	for _, word in ipairs(words) do assert(not source:find(word), file .. ": " .. word) end
end
for _, file in ipairs({ "ForeverGo_Touch/Fishing.lua", "ForeverGo_Fishing/Button.lua" }) do forbid(file, { "OnUpdate", "C_Timer", "NewTicker", "softinteract", "SOUND", "UNIT_SPELLCAST", "LOOT", "Click%(" }) end
forbid("ForeverGo_Fishing/Bite.lua", { "softinteract", "Click", "Binding", "macro", "Secure", "SetAttribute", "InteractUnit", "C_Timer" })

io.write("fishing_spec ok\n")

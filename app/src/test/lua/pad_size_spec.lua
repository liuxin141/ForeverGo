-- Run from the repo root: /opt/homebrew/bin/lua app/src/test/lua/pad_size_spec.lua
-- The size changes of the phone logs of Dev 259 and 260, with a client that does what they show: a resize leaves it at the smaller of
-- both sizes, UpdateWindow gives it the window's, and a call from a timer then loses the 22 rows of a title bar where a call from a key
-- does not.
dofile("app/src/test/lua/guard.lua")
local CORE = "app/src/main/assets/wow/addons/ForeverGo/Core.lua"

-- asked: the pad in Settings.lua. window and size: { w, h } the window has and the client thinks it has.
-- When the app presses is in TouchScreenKeyTest.
local function load(asked, window, size)
	local game = { calls = 0, lines = {} }
	local later, clock, inKey, ns = {}, 100, false, {}
	SlashCmdList = {}
	UIParent = { GetHeight = function() return 768 end, GetWidth = function() return 768 * size[1] / size[2] end }
	function CreateFrame() return { SetScript = function() end, RegisterEvent = function() end } end
	function InCombatLockdown() return false end
	function GetTime() return clock end
	function GetCVar() end
	function GetPhysicalScreenSize() return size[1], size[2] end
	C_Timer = { After = function(wait, fn) later[#later + 1] = { at = clock + wait, fn = fn } end }
	local function set(w, h)
		size = { w, h }
		ns.Fire("DISPLAY_SIZE_CHANGED")
	end
	function UpdateWindow()
		game.calls = game.calls + 1
		set(window[1], window[2])
		if not inKey then C_Timer.After(0.1, function() set(window[1], window[2] - 22) end) end
	end

	ForeverGoAppSettings = nil
	assert(loadfile("app/src/test/lua/Settings.lua"))("ForeverGo", ns)
	ForeverGoAppSettings.screen.follows = true
	ForeverGoAppSettings.pad = asked
	assert(loadfile(CORE))("ForeverGo", ns)
	ns.debugOn, ns.Debug, ns.UpdateReload = true, function(_, text) game.lines[#game.lines + 1] = text end, function() end

	function game.size() return size[1] .. "x" .. size[2] end
	function game.resize(w, h)
		window = { w, h }
		set(math.min(size[1], w), math.min(size[2], h))
	end
	function game.key()
		inKey = true
		ns.ScreenChanged()
		inKey = false
	end
	function game.pass(seconds)
		local till = clock + seconds
		while true do
			table.sort(later, function(a, b) return a.at < b.at end)
			if not later[1] or later[1].at > till then break end
			local job = table.remove(later, 1)
			clock = math.max(clock, job.at)
			job.fn()
		end
		clock = till
	end
	game.ns = ns
	ns.Fire("PLAYER_LOGIN")
	return game
end

local PAD = { w = 1342, h = 1074 }

-- The four that ended short: the app's last key was lost in the loading screen, and the next one comes seconds after the load.
for _, case in ipairs({
	{ "20:28:50 pad", PAD, { 1342, 1074 }, 2.1 },
	{ "20:30:33 pad", PAD, { 1342, 1074 }, 2 },
	{ "21:06:15 pad", PAD, { 1342, 1074 }, 1.8 },
	{ "21:06:46 Touch", {}, { 1766, 816 }, 1.7 },
}) do
	local name, asked, window, wait = table.unpack(case)
	local game = load(asked, window, { 1342, 816 })
	game.pass(wait)
	-- After any call the line was back, and the app of Dev 260 pressed no more.
	if game.calls == 0 then game.key() end
	game.pass(10)
	assert(game.size() == window[1] .. "x" .. window[2], name .. " ends at " .. game.size())
	assert(game.calls == 1, name .. ": one call")
	assert(game.lines[1] == "window looked at, the app asked, size before 1342x816", game.lines[1])
	assert(not game.ns.screenWanted, name .. ": no reload")
end

-- The two that were right, 20:30:03 and 20:31:08: the key was the first thing after the load.
for _ = 1, 2 do
	local game = load({}, { 1766, 816 }, { 1342, 816 })
	game.key()
	game.pass(10)
	assert(game.size() == "1766x816" and game.calls == 1, "right as before")
end

-- Over the pad the app's one more key finds the size right and does nothing.
local game = load(PAD, { 1342, 1074 }, { 1342, 1074 })
game.pass(3)
game.key()
game.pass(10)
assert(game.calls == 0 and game.size() == "1342x1074", "a right size is left alone")

-- No key at all: the timer does it, 22 rows short, and the key for the missing rows brings them back.
game = load(PAD, { 1342, 1074 }, { 1342, 816 })
game.pass(4.9)
assert(game.calls == 0, "the key goes first")
game.pass(2)
assert(game.size() == "1342x1052", "what the timer leaves")
game.key()
game.pass(10)
assert(game.size() == "1342x1074" and game.calls == 2, "the key repairs it")

-- A pad of another height, later in the same load: what the file says is old by then.
game = load(PAD, { 1342, 1074 }, { 1342, 1074 })
game.pass(60)
game.resize(1400, 1100)
game.key()
game.pass(5)
assert(game.size() == "1400x1100", "a late key always asks")

-- The fishing mode and back, in a game with the pad and in one without: one call each time.
for _, asked in ipairs({ {}, false }) do
	game = load(asked or nil, { 1766, 816 }, { 1766, 816 })
	game.pass(30)
	assert(game.calls == 0, "nothing after a load on Touch")
	for turn, to in ipairs({ { 816, 1766 }, { 1766, 816 }, { 816, 1766 }, { 1766, 816 } }) do
		game.resize(to[1], to[2])
		assert(game.size() == "816x816", "the smaller of both")
		game.key()
		game.pass(5)
		assert(game.calls == turn and game.size() == to[1] .. "x" .. to[2], "one call for each turn")
	end
end

-- A game without the pad, folded in a loading screen: asked after a second, as before.
game = load(nil, { 1766, 816 }, { 1010, 816 })
game.pass(0.9)
assert(game.calls == 0)
game.pass(0.2)
assert(game.calls == 1, "the timer as before")

print("pad_size_spec ok")

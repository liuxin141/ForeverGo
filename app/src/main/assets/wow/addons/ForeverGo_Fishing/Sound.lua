local ns = ForeverGoUI
if not (ns and ns.app and ns.app.fishing) then return end
-- Quieter music and a clearer splash while the fishing screen is up: the player's switch on the Fishing page, off at first (ns.db.fishQuiet).
-- Temp values only, which the client never saves: without them the player's own volumes are back, after a crash too. The master volume and
-- what the player turned off are left alone, and with the switch off nothing here is read or set. Schmendrick Fishing Forever sets the
-- volumes itself and writes back what it found, so beside it this does nothing.
local DOWN = 0.25
local QUIET, SPLASH = { "Sound_MusicVolume", "Sound_AmbienceVolume", "Sound_DialogVolume" }, "Sound_SFXVolume"
local Row = ns.FishRow

-- name = { own = the player's, set = ours }, while ours is in use.
local held, on = {}, false

local function volume(name) return tonumber(GetCVar(name)) end
local function release(name)
	-- First: the game may tell of the change at once.
	held[name] = nil
	ns.FishingVolume(name)
end
local function hold(name, make)
	local own = volume(name)
	if not own or own <= 0 then return end

	held[name] = { own = own, set = make(own) }
	ns.FishingVolume(name, ("%.3f"):format(held[name].set))
end

local function set(want)
	if want == on then return end

	on = want
	if on then
		for _, name in ipairs(QUIET) do hold(name, function(own) return own * DOWN end) end
		hold(SPLASH, function() return 1 end)
	else
		for _, name in ipairs({ SPLASH, unpack(QUIET) }) do if held[name] then release(name) end end
	end
	Row.Log("volumes " .. (on and "for fishing" or "back"))
end

local function sync() set(ns.db ~= nil and ns.db.fishQuiet == true and ns.Fishing() and ns.Session() and not ns.FishingOther()) end

-- The splash's volume in use, for what listens to it (Bite.lua); nil when it is the player's own.
function ns.FishingLoud() return held[SPLASH] and held[SPLASH].set or nil end

function ns.FishingQuiet(want)
	if want == nil then return ns.db.fishQuiet == true end

	ns.db.fishQuiet = want or nil
	sync()
end

-- The player moves a volume in the game's options: theirs from now on, until the mode is opened again.
ns.Listen("CVAR_UPDATE", function(name, value)
	local mine, now = held[name], tonumber(value)
	if not (mine and now) or math.abs(now - mine.set) < 0.002 or math.abs(now - mine.own) < 0.002 then return end

	release(name)
	Row.Log(name .. " changed by the player")
end)

-- After a UI load ours can still be there with nobody holding them.
ns.Listen("FWT_READY", function()
	if not ns.db.fishQuiet then return end

	for _, name in ipairs({ SPLASH, unpack(QUIET) }) do if not held[name] then release(name) end end
end)
for _, event in ipairs({ "FWT_READY", "FWT_SCREEN", "FWT_ENABLED", "PLAYER_ENTERING_WORLD" }) do ns.Listen(event, sync) end

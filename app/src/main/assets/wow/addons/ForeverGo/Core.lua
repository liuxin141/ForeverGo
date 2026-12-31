-- ForeverGo core: namespace, settings, events and messages, the after-combat queue, screen geometry.
-- Loaded after Settings.lua (written by the Android app) and before every module. Modules never touch
-- ForeverGoAppSettings or ForeverGoDB themselves.
--
--   ns.OWNER[key]               "app", "shared" or nil (the addon's). App keys come only from Settings.lua appValues; addon
--                               keys from ForeverGoDB.settings > app defaults > DEFAULTS; shared keys from whichever side
--                               changed last (per-key epoch `at`, a tie goes to the app).
--   ns.Get(key)                 effective value. A v3 Settings.lua (older app): in-game override while its stamp matches the
--                               app's > app values > default.
--   ns.Set(key, value)          stores an in-game value (nil clears it), marks the settings dirty, fires FWT_SETTING(key).
--                               Refused (false) for app keys. With a v3 Settings.lua it is the old stamp-bound override.
--   ns.Dirty(on) / ns.IsDirty() saved data changed since load (settings, places, quick buttons, keys, drafts): it reaches disk
--                               only on a reload, logout or normal quit. The hub shows it as "Not saved yet".
--   ns.On(key)                  true when the feature key and both masters (touch, addonUi) are on and /ftui off was
--                               not typed this session.
--   ns.Listen(event, fn)        fn(...) on a WoW event, or on a message (a name starting FWT_).
--   ns.Fire(msg, ...)           sends a message. One listener's error does not stop the others.
--   ns.AfterCombat(key, fn)     runs fn now when out of combat, else once at PLAYER_REGEN_ENABLED. A later job with
--                               the same key replaces the waiting one.
--   ns.CanTouch(frame)          false while the frame is protected and combat lockdown is on.
--   ns.Screen()                 UIParent width, height in UIParent units.
--   ns.SetPanelRight(x)/ns.PanelRight()  the docked window's right edge in UIParent units, or nil (Windows sets it,
--                               Bags reads it). A change fires FWT_DOCK_CHANGED.
--   ns.BagsShown()              list of the open bag frames, the combined bag first.
--   ns.Print(msg)               one chat line.
--   ns.Dp(v) / ns.Unit(v)       dp -> UIParent units (1 dp = UIParent height / (screen height / density)), and back.
--   ns.Session()                touch session live (touch and not sessionOff). ns.SetSession(on, mode) stores mode
--                               ("touch", "pad" or "desktop") and when on the character. ns.SessionKind() reads it.
--   ns.reloadWanted             beacon bit 24 asks the app for a reload: the mode's addon (ForeverGo_Touch or
--                               ForeverGo_Controller) is not the loaded one, ns.saveWanted (a save only a reload applies)
--                               or ns.screenWanted (the phone was folded), or
--                               ns.styleWritten (InputDeviceInterfaceStyle changed live). ns.UpdateReload() recomputes it.
-- Messages: FWT_READY (saved variables loaded), FWT_SETTING(key), FWT_ENABLED(on) (a master changed or /ftui on|off),
-- FWT_SCREEN (UI scale or display size changed, and settled), FWT_TURN (just before ns.Fishing() changes), FWT_DOCK_CHANGED, FWT_LAYOUT(id), FWT_EDIT(on), FWT_ALERT(kind), FWT_PAGE(n).
local addonName, ns = ...
-- The app renders Settings.lua at launch and rewrites its heartbeat every 8 min while the game runs (TouchHeartbeat). The
-- client re-reads it at every UI load (login, character switch, /reload). A heartbeat older than this, or none, means the app
-- did not start this game or was killed: ForeverGo loads inert (no frame, event, hook, binding, CVar or Edit Mode layout),
-- and every other file returns at its top when ns.app is missing. GetServerTime is realm time and the phone clock is
-- network-synced; the 2 min over the refresh interval covers skew and a late write.
local HEARTBEAT_MAX_AGE = 600
local settings = type(ForeverGoAppSettings) == "table" and ForeverGoAppSettings
local beat = settings and tonumber(settings.heartbeat)
local now = GetServerTime and GetServerTime()
if not now or now <= 0 then now = time and time() end
if not (beat and now and now - beat <= HEARTBEAT_MAX_AGE) then return print("|cffe0b040ForeverGo|r: off, the ForeverGo app did not start this game.") end

ForeverGoUI = ns

local PREFIX = "|cffe0b040ForeverGo|r: "

-- windowScale is a share of the largest size that fits the screen: this to 1.
ns.WINDOW_SCALE_MIN = 0.7
ns.DEFAULTS = {
	touch = true, addonUi = true,
	dockLeft = true, oneWindow = true, windowScale = 1, dim = true, dimAlpha = 0.35, bigClose = true,
	winCharacter = true, winSpells = true, winMap = true, winSocial = true, winGroup = true, winCollections = true,
	winNpc = true, winBank = true, winMenus = true, winOther = true,
	bags = true, combinedBags = true, bagScale = 1.5,
	hud = true, hudTracker = true, questBox = true, hudMinimap = true, hudBuffs = true, hudChat = true, hudMicroMenu = true,
	chatPreview = true, chatPreviewLines = 3,
	beacon = true,
	wheel = true, wheelFold = false, wheelRow3Hide = true, wheelEmptyFade = true, wheelShadow = true, wheelHoldMove = true,
	quickButtons = true, lockButtons = false, petCluster = true,
	hudHideBars = true, hudUnitFrames = true, hudOneBox = true, winSideFit = true, itemMenu = true, touchStyle = true, padStyle = true,
	feelTargeting = true, feelCamera = true, autoLoot = true, bigNameplates = false, hideTutorials = true, castOnDown = false,
	questSteps = true, blizzInteract = false, stickLock = false, questBg = 0.35, questBgFade = true,
}

local app = settings
-- v3 is the pre-hub app: it sends every addon key in `values` and its stamp drops in-game overrides.
local legacy = (tonumber(app.v) or 3) < 4
local appValues = legacy and app.values or app.appValues
if type(appValues) ~= "table" then appValues = {} end
local appShared = type(app.shared) == "table" and app.shared or {}
local appDefaults = type(app.defaults) == "table" and app.defaults or {}
local stamp = tonumber(app.stamp) or 0

-- Same rule as a shared key: the newer `at` wins, and a tie goes to the app. Settings.lua `session` is this launch
-- (its epoch is the launch heartbeat, not the one refreshed while the game runs), so a fresh launch beats a mode
-- remembered from the previous run. A /reload keeps the character's mode when that one is newer.
local function known(mode)
	if mode == "touch" or mode == "pad" or mode == "desktop" then return mode end
end

local function savedSession()
	local char = type(ForeverGoCharDB) == "table" and next(ForeverGoCharDB) and ForeverGoCharDB or ForeverywhereTouchCharDB
	local saved = type(char) == "table" and char.session
	if type(saved) ~= "table" then return nil, 0 end

	return known(saved.v), tonumber(saved.at) or 0
end

local function bootKind()
	local mine, mineAt = savedSession()
	local launch = type(app.session) == "table" and app.session or {}
	local launchV, launchAt = known(launch.v), tonumber(launch.at) or 0
	local newer = mine ~= nil and (launchV == nil or mineAt > launchAt)
	local mode = newer and mine or launchV or "touch"
	if mode == "pad" or mode == "desktop" then return mode end

	return "touch"
end

local kind = bootKind()
local sessionOff = kind ~= "touch"

ns.app = app

ns.OWNER = {
	touch = "app", addonUi = "app", uiMode = "app", stick = "app", stickAutoRun = "app", mic = "app", kbSwipe = "app",
	keyButtons = "app", modLatch = "app", twoFingerTurn = "app", padHandoff = "app", haptics = "app", padKeyboard = "app",
	padVoice = "app",
	wheel = "shared", stickLock = "shared", feelTargeting = "shared", feelCamera = "shared", autoLoot = "shared", castOnDown = "shared",
	bigNameplates = "shared", hideTutorials = "shared", combinedBags = "shared",
}

function ns.Print(msg) print(PREFIX .. tostring(msg)) end

local handlers, eventFrame = {}, CreateFrame("Frame")

-- Each error goes to the chat once per login; the debug log has all of them.
local told = {}

local function run(fn, ...)
	local ok, err = pcall(fn, ...)
	if ok then return end

	local text = tostring(err)
	if not told[text] then
		told[text] = true
		ns.Print("error skipped: " .. text)
	end
	if ns.debugOn then ns.DebugError(err) end
end

function ns.Fire(msg, ...)
	local list = handlers[msg]
	if not list then return end

	for i = 1, #list do run(list[i], ...) end
end

function ns.Listen(event, fn)
	if not handlers[event] then
		handlers[event] = {}
		local valid = not (C_EventUtils and C_EventUtils.IsEventValid) or C_EventUtils.IsEventValid(event)
		if not event:find("^FWT_") and valid then eventFrame:RegisterEvent(event) end
	end
	local list = handlers[event]
	list[#list + 1] = fn
	if event == "FWT_READY" and ns.db then run(fn) end
end

eventFrame:SetScript("OnEvent", function(_, event, ...) ns.Fire(event, ...) end)

local function overrides()
	local saved = ns.db and ns.db.overrides
	if not saved or saved.stamp ~= stamp then return nil end

	return saved.values
end

local dirty = false

function ns.Dirty(on) dirty = not not on end

function ns.IsDirty() return dirty end

local function legacyGet(key)
	local values = overrides()
	if values and values[key] ~= nil then return values[key] end
	if key == "touch" and app.touch ~= nil then return app.touch end
	if appValues[key] ~= nil then return appValues[key] end

	return ns.DEFAULTS[key]
end

local function appGet(key)
	if appValues[key] ~= nil then return appValues[key] end
	if key == "touch" and app.touch ~= nil then return app.touch end

	return ns.DEFAULTS[key]
end

function ns.Get(key)
	if legacy then return legacyGet(key) end

	local owner = ns.OWNER[key]
	if owner == "app" then return appGet(key) end

	local saved = ns.db and ns.db.settings
	local mine = saved and saved.values[key]
	if owner == "shared" then
		local theirs = type(appShared[key]) == "table" and appShared[key] or {}
		local newer = mine ~= nil and (theirs.v == nil or (tonumber(saved.at[key]) or 0) > (tonumber(theirs.at) or 0))
		if newer then return mine end
		if theirs.v ~= nil then return theirs.v end
	end
	if mine ~= nil then return mine end
	if appDefaults[key] ~= nil then return appDefaults[key] end

	return ns.DEFAULTS[key]
end

function ns.Set(key, value)
	if not ns.db then return false end

	if legacy then
		local saved = ns.db.overrides
		if saved.stamp ~= stamp then saved = { stamp = stamp, values = {} } end
		saved.values[key] = value
		ns.db.overrides = saved
	else
		if ns.OWNER[key] == "app" then return false end

		local saved = ns.db.settings
		saved.values[key] = value
		saved.at[key] = value ~= nil and time() or nil
	end
	ns.Dirty(true)
	ns.Fire("FWT_SETTING", key)
	return true
end

function ns.On(key)
	if sessionOff or not ns.Get("touch") or not ns.Get("addonUi") then return false end

	return not not ns.Get(key)
end

function ns.Session() return not sessionOff and not not ns.Get("touch") end

function ns.SetSessionOff(off)
	sessionOff = not not off
	ns.Fire("FWT_ENABLED", not sessionOff)
end

-- Not ns.Dirty: a hand-off must not force a reload when the app stops the game. The client still writes this on /reload.
local function remember(mode)
	local char = ns.char
	if not char then return end

	-- Always a fresh `at`, also for the mode already saved: an older pad@T1 loses to a touch launch at T2, so the reload after
	-- SESSION_PAD would boot touch again and ask for another reload, every few seconds.
	char.session = { v = mode, at = time() }
end

function ns.SessionKind() return kind end

-- Touch hooks and moves Blizzard frames, which taints Edit Mode and the gamepad UI, so each mode has its own addon and only that
-- one loads, once per UI load. Another mode needs a reload: ns.reloadWanted, which the beacon hands to the app.
local function modeAddon(mode) return mode == "touch" and "ForeverGo_Touch" or "ForeverGo_Controller" end
local loadedAddon

function ns.UpdateReload()
	ns.reloadWanted = not not (ns.saveWanted or ns.styleWritten or ns.screenWanted or (loadedAddon ~= nil and modeAddon(kind) ~= loadedAddon))
end

function ns.SetSession(on, mode)
	if mode ~= "touch" and mode ~= "pad" and mode ~= "desktop" then mode = on and "touch" or "pad" end
	kind = mode
	remember(kind)
	ns.UpdateReload()
	ns.SetSessionOff(mode ~= "touch")
end

-- A failed load still counts as this mode's: otherwise the app would reload every few seconds for an addon that never loads.
local function loadMode(mode)
	loadedAddon = modeAddon(mode)
	local load = C_AddOns and C_AddOns.LoadAddOn or LoadAddOn
	local ok, loaded, reason = pcall(load, loadedAddon)
	if not (ok and loaded) then return ns.Print(("%s did not load: %s"):format(loadedAddon, tostring(ok and reason or loaded))) end
	if mode ~= "touch" or not app.fishing then return end

	ok, loaded, reason = pcall(load, "ForeverGo_Fishing")
	if not (ok and loaded) then ns.Print(("ForeverGo_Fishing did not load: %s"):format(tostring(ok and reason or loaded))) end
end

local waiting, order = {}, {}

function ns.AfterCombat(key, fn)
	if not InCombatLockdown() then return run(fn) end
	if ns.debugOn and not waiting[key] then ns.Debug("state", "waits for the end of combat: " .. key, "I", true) end
	if not waiting[key] then order[#order + 1] = key end
	waiting[key] = fn
end

ns.Listen("PLAYER_REGEN_ENABLED", function()
	local keys, jobs = order, waiting
	order, waiting = {}, {}
	for i = 1, #keys do run(jobs[keys[i]]) end
end)

function ns.CanTouch(frame) return not (InCombatLockdown() and frame:IsProtected()) end

function ns.Screen() return UIParent:GetWidth(), UIParent:GetHeight() end

-- The frames themselves, never ContainerFrameSettingsManager:GetBagsShown(): that one stores its list (and the list of bag frames
-- behind it) for Blizzard's own code, so a call from here taints the next bank visit. The free first bank slot is then refused
-- ("blocked from an action") and BankPanel.bankType stays tainted, which blocks every item used from the bags after it.
function ns.AnyBagShown()
	local combined, container = ContainerFrameCombinedBags, ContainerFrameContainer
	if combined and combined:IsShown() then return true end
	for _, frame in ipairs(container and container.ContainerFrames or {}) do
		if frame:IsShown() then return true end
	end
	return false
end

function ns.BagsShown()
	local shown = {}
	local combined, container = ContainerFrameCombinedBags, ContainerFrameContainer
	if combined and combined:IsShown() then shown[1] = combined end
	for _, frame in ipairs(container and container.ContainerFrames or {}) do
		if frame:IsShown() then shown[#shown + 1] = frame end
	end

	return shown
end

app.rects = type(app.rects) == "table" and app.rects or {}
local screenInfo = type(app.screen) == "table" and app.screen or {}

function ns.Dp(v)
	local h = tonumber(screenInfo.h) or 0
	local density = tonumber(screenInfo.density) or 0
	if h <= 0 or density <= 0 then return v end

	return v * UIParent:GetHeight() / (h / density)
end

function ns.Unit(v) return v / ns.Dp(1) end

-- Camera cutout depth in UIParent units (0 when the app reports none). It can be on either side edge.
function ns.Cutout() return ns.Dp(tonumber(screenInfo.cutout) or 0) end

-- The same for an upright screen's top edge.
function ns.CutoutTop() return ns.Dp(tonumber(screenInfo.top) or 0) end

-- Where what lies left and right of its middle can start: beside a camera hole there, else under the cutout.
function ns.TopEdge() return screenInfo.middle and 0 or ns.CutoutTop() end

-- The fishing mode's upright screen, up now. The app makes room for it at the game's start (Settings.lua `fishing`) and turns the phone.
-- It changes only with a settled size (settle below), right after FWT_TURN.
local function isUpright()
	if not app.fishing then return false end

	local w, h = GetPhysicalScreenSize()
	return h > w
end
local upright = isUpright()

function ns.Fishing() return upright end

local panelRight

function ns.PanelRight() return panelRight end

function ns.SetPanelRight(x)
	if x == panelRight then return end

	panelRight = x
	ns.Fire("FWT_DOCK_CHANGED")
end

ns.Listen("ADDON_LOADED", function(name)
	if name ~= addonName then return end

	-- First, from the saved mode (saved variables are in by now): the mode addon's files run as they did inside ForeverGo, before
	-- ns.db, and its FWT_READY listeners wait for the one below instead of running as each file registers them.
	loadMode(bootKind())

	-- The addon was ForeverGoTouch: adopt its saved tables once (the app renamed the files), then drop the old names.
	if type(ForeverGoDB) ~= "table" or not next(ForeverGoDB) then ForeverGoDB = ForeverywhereTouchDB end
	if type(ForeverGoCharDB) ~= "table" or not next(ForeverGoCharDB) then ForeverGoCharDB = ForeverywhereTouchCharDB end
	ForeverywhereTouchDB, ForeverywhereTouchCharDB = nil, nil

	local db = type(ForeverGoDB) == "table" and ForeverGoDB or {}
	db.v = 1
	local old = type(db.overrides) == "table" and type(db.overrides.values) == "table" and db.overrides
	if legacy and not old then db.overrides = { stamp = stamp, values = {} } end
	if type(db.settings) ~= "table" then db.settings = {} end
	local settings = db.settings
	if type(settings.values) ~= "table" then settings.values = {} end
	if type(settings.at) ~= "table" then settings.at = {} end
	-- One time, on the first v4 Settings.lua: the app's old non-default prefs, then still-valid in-game overrides on top.
	if not legacy and type(app.import) == "table" and not settings.imported then
		for key, value in pairs(app.import) do settings.values[key] = value end
		for key, value in pairs(old and old.stamp == stamp and old.values or {}) do
			if ns.OWNER[key] ~= "app" then settings.values[key], settings.at[key] = value, time() end
		end
		settings.imported = true
		db.overrides = nil
	end
	-- Up to Beta 4.2 this ran from 1 to 2.4 and did nothing. It is a share of the size that fits now, so an old value means 100%.
	if (tonumber(settings.values.windowScale) or 0) > 1 then settings.values.windowScale = 1 end
	if type(db.hud) ~= "table" then db.hud = {} end
	ForeverGoDB = db
	ns.db = db

	local char = type(ForeverGoCharDB) == "table" and ForeverGoCharDB or {}
	char.v = 1
	if type(char.layout) ~= "table" then char.layout = {} end
	if type(char.quick) ~= "table" then char.quick = { n = 0 } end
	-- Lasthavens shows no quick buttons until the player adds them; reset the earlier default of 2 once.
	if char.quickSeed ~= 1 then char.quick.n = 0; char.quickSeed = 1 end
	ForeverGoCharDB = char
	ns.char = char

	-- Saved variables load after the files run, so the file-scope bootKind never saw the saved mode: a reload in pad came back
	-- as touch, the app sent pad again, and the style switch reloaded again (a loop with a controller).
	local boot = bootKind()
	if boot ~= kind then kind = boot; ns.SetSessionOff(kind ~= "touch") end

	-- Whatever was set before this load is on disk now.
	ns.Dirty(false)
	ns.Fire("FWT_READY")
	-- ForeverGo_Touch's movable elements, after every FWT_READY listener (as before the split).
	for _, def in ipairs(ns.Elements and ns.Elements() or {}) do ns.Fire("FWT_LAYOUT", def.id) end
end)

-- A phone that folds. After its window got another size the game keeps drawing at the smaller of both, stretched, until it is asked to
-- look at the window again. No event tells that, so the app does (Control.lua SCREEN); a UI load looks too, as the phone may have been
-- folded on a loading screen. Settings.lua carries the measures of the phone's other screens (app.screens) once the app has seen them.
local SHAPE_SLACK = 0.08
local MEASURES = { "w", "h", "density", "heightIn", "cutout", "top", "middle" }
local otherScreens = type(app.screens) == "table" and app.screens or {}

local function rightShape(screen)
	local w, h = GetPhysicalScreenSize()
	local sw, sh = tonumber(screen.w) or 0, tonumber(screen.h) or 0
	if w <= 0 or h <= 0 or sw <= 0 or sh <= 0 then return false end

	return math.abs(w / h / (sw / sh) - 1) < SHAPE_SLACK
end

local function stickEntry()
	for _, entry in ipairs(type(app.keys) == "table" and app.keys or {}) do if entry.key == "STICK" then return entry end end
end

-- Puts another screen's measures in place of the current ones, which take its place in the list. The tables stay the same ones: the
-- modules hold them.
local function change(i)
	local other, was, stick = otherScreens[i], { rects = {} }, stickEntry()
	for _, key in ipairs(MEASURES) do was[key], screenInfo[key] = screenInfo[key], other[key] end
	for name, rect in pairs(app.rects) do was.rects[name] = rect end
	for name in pairs(was.rects) do app.rects[name] = nil end
	for name, rect in pairs(type(other.rects) == "table" and other.rects or {}) do app.rects[name] = rect end
	if stick then
		was.stick = { size = stick.size, height = stick.height }
		if type(other.stick) == "table" then stick.size, stick.height = other.stick.size, other.stick.height end
	end
	otherScreens[i] = was
end

-- Whether the measures are those of the screen the game draws on now, taking the ones that are when it has them.
local function fitScreen()
	if not screenInfo.follows or rightShape(screenInfo) then return true end
	for i, other in ipairs(otherScreens) do
		if type(other) == "table" and rightShape(other) then change(i) return true end
	end

	return false
end

-- A UI load in the fishing mode: every module starts with the upright screen's measures.
if ns.Fishing() then fitScreen() end

-- The client can report a new size in two steps: the picture's first, the UI's width later. A place worked out in between is off the
-- screen, and one that was saved then took the Jump button away. So a new size counts once both have the same shape.
local SETTLE_TICK, SETTLE_TRIES = 0.1, 20

local function sizesAgree()
	local w, h = GetPhysicalScreenSize()
	local uw, uh = ns.Screen()

	return w > 0 and h > 0 and uw > 0 and uh > 0 and math.abs(w / h / (uw / uh) - 1) < SHAPE_SLACK
end

-- For everything that saves a place it worked out from the screen.
function ns.ScreenSettled() return sizesAgree() and (not screenInfo.follows or rightShape(screenInfo)) end

local function adopt()
	if sizesAgree() and isUpright() ~= upright then
		ns.Fire("FWT_TURN")
		upright = not upright
	end

	return fitScreen()
end

local tries, pending = 0, false
local function settle()
	if not sizesAgree() and tries < SETTLE_TRIES and C_Timer then
		if pending then return end

		tries, pending = tries + 1, true
		return C_Timer.After(SETTLE_TICK, function() pending = false settle() end)
	end

	tries = 0
	adopt()
	ns.Fire("FWT_SCREEN")
end

for _, event in ipairs({ "UI_SCALE_CHANGED", "DISPLAY_SIZE_CHANGED" }) do ns.Listen(event, settle) end

-- The game's size over the app's Virtual pad ({} while that is off, nil in a game without it). It is no screen of the phone: the
-- measures stay, but the size is right.
local padScreen = type(app.pad) == "table" and app.pad or nil
local function overPad() return padScreen ~= nil and rightShape(padScreen) end

-- UpdateWindow gives the game the size of its window. Called from a timer it then takes a title bar's 22 rows off the height, though the
-- window has none; called while a key is handled it does not (all calls in the logs of Dev 259 and 260). So over the pad and back the
-- app's SCREEN key does it, and presses again when the signal line shows rows missing; the timer is only for a key that never comes.
local KEY_WAIT, FRESH = 5, 10
local loadedAt

local function lookAtWindow(why)
	if ns.debugOn then ns.Debug("screen", ("window looked at, %s, size before %dx%d"):format(why, GetPhysicalScreenSize())) end
	UpdateWindow()
end

-- The app presses SCREEN once more over the pad, as it can't see whether the size was right. The size in the file is the one asked for
-- only shortly after a load.
local function hasPadSize()
	local w, h = GetPhysicalScreenSize()
	return padScreen ~= nil and w == padScreen.w and h == padScreen.h and loadedAt ~= nil and GetTime() - loadedAt < FRESH
end

function ns.ScreenChanged()
	if not (UpdateWindow and C_Timer) or hasPadSize() then return end

	lookAtWindow("the app asked")
	C_Timer.After(1.5, function()
		if not sizesAgree() then return settle() end
		if adopt() or overPad() then return ns.Fire("FWT_SCREEN") end

		-- The first fold ever: only the file has this screen, and only a reload reads it.
		ns.AfterCombat("screen", function()
			ns.screenWanted = true
			ns.UpdateReload()
			ns.Fire("FWT_SCREEN")
		end)
	end)
end

ns.Listen("PLAYER_LOGIN", function()
	if not (screenInfo.follows and UpdateWindow and C_Timer) then return end

	loadedAt = padScreen and GetTime()
	C_Timer.After(padScreen and KEY_WAIT or 1, function() if not (rightShape(screenInfo) or overPad()) then lookAtWindow("after the load") end end)
end)

local function yes(fn, unit)
	local ok, v = pcall(fn, unit)
	if not ok or (issecretvalue and issecretvalue(v)) then return "?" end

	return v and "yes" or "no"
end

-- Last 20 samples for /fgo status. A combat payload can be secret: store "secret", never test it.
local DIAG_CAP = 20

local function diagText(v)
	if issecretvalue and issecretvalue(v) then return "secret" end

	return tostring(v)
end

local function diagPush(key, row)
	if not ns.db then return end

	local list = ns.db[key]
	if type(list) ~= "table" then list = {}; ns.db[key] = list end
	list[#list + 1] = row
	while #list > DIAG_CAP do table.remove(list, 1) end
end

local function recordBlocked(addon, func)
	diagPush("blocked", {
		addon = diagText(addon), func = diagText(func), t = time(), combat = not not InCombatLockdown(),
	})
end

ns.DiagText, ns.DiagPush = diagText, diagPush

ns.Listen("ADDON_ACTION_BLOCKED", function(addon, func) recordBlocked(addon, func) end)
ns.Listen("ADDON_ACTION_FORBIDDEN", function(addon, func) recordBlocked(addon, func) end)

-- /forevergo status: one compact read-only block.
function ns.Status()
	local types = Enum and Enum.InputDeviceInterfaceType
	local style = tostring(GetCVar("InputDeviceInterfaceStyle")) == tostring(types and types.Gamepad or 1) and "controller" or "touch"
	local age = beat and (GetServerTime() - beat) .. " s" or "none"
	local version = C_AddOns and C_AddOns.GetAddOnMetadata and C_AddOns.GetAddOnMetadata(addonName, "Version") or "?"
	local soft = function(unit) return yes(UnitExists, unit) end
	local interact = yes(UnitExists, "softinteract") == "yes" and "yes" or yes(UnitIsGameObject, "softinteract")

	return {
		("ForeverGo %s · %s · heartbeat %s · style %s"):format(version, ns.Session() and "active" or "off", age, style),
		("soft enemy %s · interact %s · friend %s · kind %s"):format(soft("softenemy"), interact, soft("softfriend"), ns.Context and ns.Context.Kind() or "-"),
		("Edit Mode layout: %s"):format(ns.LayoutName and ns.LayoutName() or "n/a"),
	}
end

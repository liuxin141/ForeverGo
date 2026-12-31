-- Run: /opt/homebrew/bin/lua app/src/test/lua/beacon_spec.lua (from the repo root). Stubs only the WoW API Beacon.lua touches.
-- Checks the line at the bottom of the picture: its one pixel, its place, and its message, decoded the way the app's BeaconLine does.
dofile("app/src/test/lua/guard.lua")

local settings = { touch = true, beacon = true }
local live = {}
local handlers, frames = {}, {}
local lineFrame

local function newTexture()
	local t = {}
	function t:SetTexture(path) self.path = path end
	function t:SetSnapToPixelGrid(on) self.snap = on end
	function t:SetTexelSnappingBias(bias) self.bias = bias end
	function t:SetAllPoints(to) self.all = to end
	function t:SetVertexColor(r, g, b) self.r, self.g, self.b, self.colours = r, g, b, (self.colours or 0) + 1 end
	function t:SetSize(w, h) self.w, self.h = w, h end
	function t:SetPoint(point, to, relPoint, x, y)
		assert(point == "BOTTOMLEFT" and to == lineFrame and relPoint == point and y == 0, "a pixel sits on the line")
		self.x, self.points = x, (self.points or 0) + 1
	end

	return t
end

-- No SetScale, no SetFrameLevel: the line is sized in the screen's own units.
local function newFrame(name, parent)
	local f = { name = name, parent = parent, shown = true, textures = {}, scripts = {}, anchors = {} }
	function f:CreateTexture()
		local t = newTexture()
		table.insert(self.textures, t)

		return t
	end
	function f:SetFrameStrata(strata) self.strata = strata end
	function f:EnableMouse(on) self.mouse = on end
	function f:SetPoint(point, to, relPoint, x, y) self.anchors[point] = { to = to, relPoint = relPoint, x = x, y = y } end
	function f:SetHeight(h) self.h = h end
	function f:IsShown() return self.shown end
	function f:IsVisible() return self.shown and (not self.parent or self.parent:IsVisible()) end
	function f:Hide() self.shown = false end
	function f:SetShown(on) self.shown = on end
	function f:SetScript(event, fn) self.scripts[event] = fn end
	function f:HookScript() end
	function f:GetEffectiveScale() return 1 end

	return f
end

_G.UIParent = newFrame("UIParent")
function UIParent:GetWidth() return 1920 end
function UIParent:GetHeight() return 1080 end
_G.WorldFrame = {}
function _G.CreateFrame(_, name, parent)
	local f = newFrame(name, parent)
	table.insert(frames, f)
	if name == "ForeverGoLine" then lineFrame = f end

	return f
end
local screenWidth, screenHeight = 1920, 1080
function _G.GetPhysicalScreenSize() return screenWidth, screenHeight end
function _G.InCombatLockdown() return live.combat or false end
function _G.UnitHealth() return live.hp or 100 end
function _G.UnitHealthMax() return 100 end
function _G.UnitIsDeadOrGhost() return false end
function _G.SpellIsTargeting() return live.targeting or false end
function _G.GetCursorInfo() return live.cursor end
function _G.GetMouseFoci() return live.foci or {} end
function _G.GetCurrentKeyBoardFocus() return live.keyFocus end
_G.InputUtil = { IsGamepadUIEnabled = function() return live.gamepad or false end }
-- A post-hook on a table, as the client does it. Beacon hooks no Blizzard frame or hub itself; ForeverGo_Touch hooks ns.Hub with
-- ns.BeaconRefresh (TouchCore.lua), done here the same way.
function _G.hooksecurefunc(t, name, fn)
	local orig = t[name]
	t[name] = function(...)
		orig(...)
		fn(...)
	end
end
_G.NUM_CONTAINER_FRAMES = 0

local hubOpen = false
_G.ForeverGoHub = {
	GetEffectiveScale = function() return 1 end,
	GetLeft = function() return live.hubLeft or 0 end,
	GetRight = function() return (live.hubLeft or 0) + 416 end,
}

local ns = {
	app = {}, Fishing = function() return live.fishing or false end,
	Hub = { IsOpen = function() return hubOpen end, Open = function() hubOpen = true end, Close = function() hubOpen = false end },
	Book = { Right = function() return live.bookRight or 0 end },
	IsDirty = function() return live.dirty or false end,
	Get = function(k) return settings[k] end,
	Session = function() return live.session ~= false end,
	PanelRight = function() return live.panelRight end,
	BagsShown = function() return live.bags or {} end,
	Screen = function() return 1664, 768 end,
	Listen = function(event, fn)
		handlers[event] = handlers[event] or {}
		table.insert(handlers[event], fn)
	end,
}
local function fire(event, ...) for _, fn in ipairs(handlers[event] or {}) do fn(...) end end

for _, file in ipairs({ "Line", "Beacon" }) do assert(loadfile("app/src/main/assets/wow/addons/ForeverGo/" .. file .. ".lua"))("ForeverGo", ns) end
assert(not lineFrame.shown, "nothing on the screen before the login")
fire("PLAYER_LOGIN")
hooksecurefunc(ns.Hub, "Open", ns.BeaconRefresh)
hooksecurefunc(ns.Hub, "Close", ns.BeaconRefresh)
assert(lineFrame == frames[1], "the line is the first frame created")
local function framesWith(script)
	local out = {}
	for _, f in ipairs(frames) do if f.scripts[script] then out[#out + 1] = f end end

	return out
end
-- Beacon.lua's own frames, in the order it makes them: the movie's watcher, the interface, the sampler, the poller.
local watcher, interface, sampler = frames[2], frames[3], frames[4]
assert(#frames == 5 and interface.parent == UIParent and sampler.parent == UIParent and not watcher.parent and framesWith("OnUpdate")[1] == sampler)

-- Expected payload string for the bit positions that are on (payload bit n = character n + 1).
local function expect(on)
	local s = {}
	for n = 1, 25 do s[n] = "0" end
	for _, bit in ipairs(on) do s[bit + 1] = "1" end

	return table.concat(s)
end

-- Pixel number to texture, from where it sits.
local function pixels()
	local out = {}
	for _, t in ipairs(lineFrame.textures) do
		if t.x then
			local at = t.x * screenHeight / 768
			local whole = math.floor(at + 0.5)
			assert(math.abs(at - whole) < 1e-6 and not out[whole], "a pixel on a whole pixel of its own: " .. at)
			out[whole] = t
		end
	end

	return out
end

-- The 56 pixels of the message, 0 to 7 each.
local function digits()
	local out, all = {}, pixels()
	for i = 1, 56 do
		local t = all[i + 1]
		out[i] = math.floor((t.r * 4 + t.g * 2 + t.b) * 255 / 16 + 0.5)
	end

	return out
end

-- Mirrors BeaconLine.decode: 56 digits -> 21 bytes; magic, version and both sums must hold, else nil.
local unpack = unpack or table.unpack
local function message(values)
	local bits, bytes = {}, {}
	for _, v in ipairs(values or digits()) do bits[#bits + 1], bits[#bits + 2], bits[#bits + 3] = math.floor(v / 4), math.floor(v / 2) % 2, v % 2 end
	for n = 0, 20 do
		local x = 0
		for k = 1, 8 do x = x * 2 + bits[n * 8 + k] end
		bytes[n + 1] = x
	end
	local a, b = 0, 0
	for n = 1, 17 do a = a + bytes[n]; b = b + a end
	if bytes[1] ~= 0x47 or bytes[2] ~= 3 or bytes[18] * 256 + bytes[19] ~= b or bytes[20] * 256 + bytes[21] ~= a then return nil end

	local state = {}
	for n = 0, 25 do state[n + 1] = math.floor(bytes[3 + math.floor(n / 8)] / 2 ^ (n % 8)) % 2 end
	return { state = table.concat(state, "", 1, 25):gsub("%.0", ""), up = state[26] == 1, payload = { unpack(bytes, 7, 17) } }
end
local function decode() return message().state end

local function check(name, on)
	fire("FWT_SETTING", name)
	local want = expect(on)
	assert(decode() == want, name .. ": cells " .. decode() .. " want " .. want)
	assert(ns.BeaconBits() == want, name .. ": BeaconBits")
end

local function reset(state)
	live = state
	settings.touch, settings.beacon = true, true
end

-- Session on, idle: only the session bit.
reset({})
check("session idle", { 0 })
assert(lineFrame.shown and sampler.shown, "shown in session")

-- The game lists no gamepad (the AFK pad drop): bit 8 in session, so the app re-plugs the stick's pad.
C_GamePad = { GetAllDeviceIDs = function() return {} end }
check("no pad listed", { 0, 8 })
C_GamePad.GetAllDeviceIDs = function() return { 1 } end
check("pad listed", { 0 })
C_GamePad = nil

-- Pad session: session bit off, pad UI on, beacon still shown, hover sampling off.
reset({ session = false, gamepad = true })
check("pad session", { 5 })
assert(lineFrame.shown, "shown in pad session")
assert(not sampler.shown, "no hover sampling in pad session")

-- Window docked at half the screen width: DOCKR 32 (high bit only) at cell 14.
reset({ panelRight = 832 })
check("window docked", { 0, 1, 10 })

-- Chat box focused and mouse over UI: TYPING and UIHOVER.
reset({ keyFocus = { HasFocus = function() return true end }, foci = { {} } })
check("typing and UI hover", { 0, 2, 3 })

-- A leftover chat box or an unfocused edit box is not typing.
local unfocused = { HasFocus = function() return false end }
_G.ACTIVE_CHAT_EDIT_BOX = unfocused
reset({ keyFocus = unfocused })
check("stale chat box and unfocused box", { 0 })
_G.ACTIVE_CHAT_EDIT_BOX = { HasFocus = function() return true end }
reset({})
check("focused chat box", { 0, 3 })
_G.ACTIVE_CHAT_EDIT_BOX = nil

-- Combat, low HP, targeting, cursor item, addon Edit Mode.
reset({ combat = true, hp = 30, targeting = true, cursor = "item" })
fire("FWT_EDIT", true)
check("combat, low HP and targeting never exported; cursor item, edit", { 0, 4, 9 })
fire("FWT_EDIT", false)

-- Beacon hidden when its setting or the touch master is off.
reset({})
settings.beacon = false
fire("FWT_SETTING", "beacon")
assert(not lineFrame.shown, "hidden when beacon off")
settings.beacon = true
settings.touch = false
fire("FWT_SETTING", "touch")
assert(not lineFrame.shown, "hidden when touch off")
settings.touch = true
fire("FWT_SETTING", "touch")
assert(lineFrame.shown, "shown again")

-- UIHOVER is picked up by the 0.03 s sampler without any event.
reset({})
check("idle before hover", { 0 })
live.foci = { {} }
sampler.scripts.OnUpdate(nil, 0.03)
assert(decode() == expect({ 0, 2 }), "UIHOVER on the sampler tick")

-- Session off stops the sampler and clears UIHOVER.
reset({ session = false })
fire("FWT_ENABLED", false)
assert(not sampler.shown, "sampler hidden when session off")
assert(decode() == expect({}), "no UIHOVER in pad session")

-- Alert events: ALERT flips each time, KIND is the two-bit kind (high bit at cell 21).
reset({})
fire("FWT_EDIT", false)
local alerts = {
	{ "CHAT_MSG_WHISPER", 0 }, { "CHAT_MSG_BN_WHISPER", 0 },
	{ "PARTY_INVITE_REQUEST", 1 }, { "TRADE_SHOW", 1 },
	{ "READY_CHECK", 2 }, { "LFG_PROPOSAL_SHOW", 2 },
	{ "RESURRECT_REQUEST", 3 }, { "CONFIRM_SUMMON", 3 },
}
for n, alert in ipairs(alerts) do
	local event, kind = alert[1], alert[2]
	fire(event)
	local on = { 0 }
	if n % 2 == 1 then table.insert(on, 16) end
	if kind >= 2 then table.insert(on, 17) end
	if kind % 2 == 1 then table.insert(on, 18) end
	check(event, on)
end

-- Health, combat and spell-cast events carry nothing the beacon encodes, so they no longer repaint it.
for _, event in ipairs({ "UNIT_HEALTH", "PLAYER_REGEN_DISABLED", "PLAYER_REGEN_ENABLED", "CURRENT_SPELL_CAST_CHANGED" }) do
	assert(handlers[event] == nil, event .. " is not listened to")
end

-- The last alert (CONFIRM_SUMMON, kind 3) stays in bits 17-18. A refresh never re-anchors, and recolours only the cells whose value changed.
local function counts(field)
	local total = 0
	for _, t in ipairs(lineFrame.textures) do total = total + (t[field] or 0) end

	return total
end
reset({})
check("steady before counting", { 0, 17, 18 })
local points, colours = counts("points"), counts("colours")
check("same state again", { 0, 17, 18 })
assert(counts("points") == points and counts("colours") == colours, "an unchanged refresh touches no cell")
live.cursor = "item"
check("cursor item", { 0, 9, 17, 18 })
assert(counts("points") == points, "a state change does not re-anchor")
assert(counts("colours") - colours <= 7, "only the cursor's pixel and the checksum's are recoloured")
reset({})
check("cursor gone", { 0, 17, 18 })

-- ---- one pixel ----
-- What the line looks like now: exactly one pixel of the picture high, on the bottom edge, from the left to the right one.
local function onePixel(what)
	local px = 768 / screenHeight
	assert(math.abs(lineFrame.h / px - 1) < 1e-9, what .. ": one pixel high")
	assert(not lineFrame.parent and lineFrame.strata == "TOOLTIP" and lineFrame.mouse == false, what .. ": above the windows, off the mouse")
	local corners = 0
	for point, a in pairs(lineFrame.anchors) do
		assert((point == "BOTTOMLEFT" or point == "BOTTOMRIGHT") and a.to == nil and a.relPoint == point and a.x == 0 and a.y == 0, what .. ": on the bottom edge")
		corners = corners + 1
	end
	assert(corners == 2, what .. ": full width")

	local grounds = 0
	for _, t in ipairs(lineFrame.textures) do
		assert(t.snap == false and t.bias == 0, what .. ": no snapping of the game's own")
		for _, c in ipairs({ t.r, t.g, t.b }) do assert(c == 0 or math.abs(c * 255 - 16) < 1e-9, what .. ": dark") end
		if t.all then
			assert(t.all == lineFrame and t.r + t.g + t.b == 0, what .. ": black ground, no larger than the line")
			grounds = grounds + 1
		else
			assert(math.abs(t.w / px - 1) < 1e-9 and math.abs(t.h / px - 1) < 1e-9 and t.x / px < screenWidth, what .. ": a pixel is one pixel, inside the picture")
		end
	end
	assert(grounds == 1, what .. ": one ground")
	for _, f in ipairs(frames) do assert(f == lineFrame or not f.name and #f.textures == 0, what .. ": no other signal frame and no cover") end
end

-- The pictures ForeverGo makes, lying and upright, from the smallest to a tablet's native one.
local SIZES = { { 960, 540 }, { 1280, 720 }, { 1414, 652 }, { 1766, 816 }, { 1920, 1080 }, { 2354, 1088 }, { 2400, 1080 }, { 3120, 1440 }, { 3840, 2160 } }
local function everySize(what)
	for _, size in ipairs(SIZES) do
		for _, upright in ipairs({ false, true }) do
			screenWidth, screenHeight = size[upright and 2 or 1], size[upright and 1 or 2]
			for _, scale in ipairs({ 0.4, 0.64, 0.9, 1, 1.5 }) do
				function UIParent:GetEffectiveScale() return scale end
				fire("FWT_SCREEN")
				onePixel(("%s, %d x %d at UI scale %s"):format(what, screenWidth, screenHeight, scale))
			end
			assert(decode() == expect({ 0, 17, 18 }), "the same bits in every size")
		end
	end
end
everySize("log off")
local before = #frames
local log = ns.LineCells(58, 320)
log({ 7, 1, 2 })
assert(#frames == before, "the log has no frame of its own")
everySize("log on")
local all = pixels()
for at = 0, 377 do assert(all[at], "pixel " .. at) end
assert(all[378] == nil and all[0].r + all[0].g + all[0].b == 0 and all[1].r == all[58].r and all[1].g == all[58].g and all[1].b == all[58].b and all[1].r > 0)

-- The line stays for whoever still uses it.
settings.beacon = false
fire("FWT_SETTING", "beacon")
assert(lineFrame.shown and message() == nil, "beacon off, log on: the line is there without a message")
log(nil)
assert(not lineFrame.shown, "nobody left")
settings.beacon = true
fire("FWT_SETTING", "beacon")
assert(lineFrame.shown and decode() == expect({ 0, 17, 18 }))
screenWidth, screenHeight = 1920, 1080
function UIParent:GetEffectiveScale() return 1 end
fire("FWT_SCREEN")

-- Hub open (bit 20): Open and Close repaint on their own. On the left its right edge (416 of 1664 -> DOCKR 16, bit 11)
-- joins the dock value; on the right it doesn't.
reset({})
ns.Hub.Open()
assert(decode() == expect({ 0, 11, 17, 18, 20 }), "hub open on the left: " .. decode())
ns.Hub.Close()
assert(decode() == expect({ 0, 17, 18 }), "hub closed: " .. decode())
reset({ hubLeft = 1248 })
ns.Hub.Open()
assert(decode() == expect({ 0, 17, 18, 20 }), "hub open on the right: " .. decode())
ns.Hub.Close()

-- Our spellbook docks like a window: its right edge with the side tabs (416 of 1664 -> DOCKR 16, bit 11) and the window bit 1
-- while it shows; the sampler drops both when it closes or hides for a wheel drag.
reset({ bookRight = 416 })
sampler.scripts.OnUpdate(nil, 0.03)
assert(decode() == expect({ 0, 1, 11, 17, 18 }), "book open: docked " .. decode())
live.bookRight = 0
sampler.scripts.OnUpdate(nil, 0.03)
assert(decode() == expect({ 0, 17, 18 }), "book hidden for a wheel drag or closed: no dock " .. decode())

-- Unsaved hub edits (bit 21) follow ns.IsDirty on the FWT_SETTING the edit fires.
reset({ dirty = true })
check("dirty", { 0, 17, 18, 21 })
reset({})
check("clean", { 0, 17, 18 })

-- Bit 19 (show the Use key) is Context.lua's resolved kind; without Context, a soft interact that exists.
reset({})
local kind = "interact"
ns.Context = { Kind = function() return kind end }
fire("FWT_CONTEXT", kind)
assert(decode() == expect({ 0, 17, 18, 19 }), "interact: bit 19")
for _, other in ipairs({ "attack", "petmove" }) do
	kind = other
	fire("FWT_CONTEXT", kind)
	assert(decode() == expect({ 0, 17, 18 }), other .. ": no bit 19")
end
UnitExists = function(unit) return unit == "softinteract" end
fire("FWT_CONTEXT", kind)
assert(decode() == expect({ 0, 17, 18 }), "Context present: UnitExists is not read")
ns.Context = nil
check("no Context, soft interact", { 0, 17, 18, 19 })
UnitExists = function() return false end
check("no Context, nothing", { 0, 17, 18 })
UnitExists = nil

-- The encoder matches the shared fixture an independent Python encoder wrote (BeaconLineTest reads the same file).
local fixtures = 0
for row in io.lines("app/src/test/lua/beacon_line_fixture.txt") do
	local state, up, ui, want = row:match("^(%x+) ([01]) (%S+) (%d+)$")
	if state then
		local bits, bytes = {}, {}
		for n = 0, 24 do bits[n] = math.floor(tonumber(state, 16) / 2 ^ n) % 2 end
		for byte in ui:gmatch("%x%x") do bytes[#bytes + 1] = tonumber(byte, 16) end
		local got = table.concat(ns.BeaconCells(bits, up == "1", bytes)):gsub("%.0", "")
		assert(got == want, "fixture " .. state .. ": " .. got)
		fixtures = fixtures + 1
	end
end
assert(fixtures == 6, "all fixture rows read")

local function u16(p, at) return (p[at] * 256 + p[at + 1]) / 65535 end

-- A wrong pixel is rejected by the checksum, for every pixel of the message.
reset({})
fire("FWT_SETTING", "line")
local good = digits()
for i = 1, 56 do
	local bad = { unpack(good) }
	bad[i] = (bad[i] + 1) % 8
	assert(message(bad) == nil, "a wrong pixel " .. i .. " is rejected")
end

-- Idle: the interface is up, no flags. A press repaints at once, in the same call.
local idle = message()
assert(idle.up and idle.payload[1] == 0, "idle payload")
ns.BeaconPress()
assert(decode():sub(23, 23) == "1", "a press is on the line when the call returns")
ns.BeaconPress()
ns.BeaconError()
assert(decode():sub(24, 24) == "1", "so is an error")
ns.BeaconError()
ns.BeaconStrong()
assert(message().payload[1] == 32, "and the strong one")
ns.BeaconStrong()
assert(message().payload[1] == 0)

-- Focused edit box: flag 2 plus its rect as screen fractions, y from the top.
local box = {
	HasFocus = function() return true end,
	GetRect = function() return 96, 108, 480, 32.4 end,
	GetEffectiveScale = function() return 1 end,
}
reset({ keyFocus = box })
fire("FWT_SETTING", "line")
local typed = message()
local p = typed.payload
assert(p[1] == 2, "rect flag")
local close = function(got, want) return math.abs(got - want) < 1 / 65535 end
assert(close(u16(p, 2), 0.05) and close(u16(p, 4), 0.87) and close(u16(p, 6), 0.3) and close(u16(p, 8), 0.9), "rect fractions")
assert(decode():sub(4, 4) == "1", "TYPING bit still set")
reset({})
fire("FWT_SETTING", "line")
assert(message().payload[1] == 0, "rect gone when focus goes")

-- Quick Options: 0 until the first tap, one more per tap whatever else the line says, 255 goes round to 1 and never to "none".
-- An app that doesn't know byte 10 reads the same flags and rect.
assert(idle.payload[10] == 0, "a UI load starts at no taps")
ns.BeaconMenu()
assert(message().payload[10] == 1 and message().payload[1] == 0, "one tap, no other flag")
live.combat = true
fire("FWT_SETTING", "line")
assert(message().payload[10] == 1, "a repaint counts nothing")
reset({ keyFocus = box })
ns.BeaconMenu()
local tapped = message()
assert(tapped.payload[10] == 2 and tapped.payload[1] == 2, "counted beside a focused field")
for _ = 3, 255 do ns.BeaconMenu() end
assert(message().payload[10] == 255)
ns.BeaconMenu()
assert(message().payload[10] == 1, "round to 1")
reset({})

-- One live hit rectangle, including trimmed corners, regardless of the old saved Android position.
ns.Wheel = { Shown = function() return true end, main = box, mainInsets = { left = 10, right = 12, top = 3, bottom = 4 } }
fire("FWT_SETTING", "wheel")
local use = message()
assert(use.payload[1] == 4)
assert(close(u16(use.payload, 2), 106 / 1920) and close(u16(use.payload, 6), 564 / 1920))
assert(close(u16(use.payload, 4), 1 - 137.4 / 1080) and close(u16(use.payload, 8), 1 - 112 / 1080))
reset({ keyFocus = box })
fire("FWT_SETTING", "wheel")
assert(message().payload[1] == 2, "typing has priority")
reset({})
ns.Wheel.Shown = function() return false end
fire("FWT_SETTING", "wheel")
assert(message().payload[1] == 0, "hidden wheel has no Use area")
ns.Wheel = nil

-- Movie: UIParent hides, the line and its watcher have no parent and go on. Escape's "skip?" dialog clears the flag so the next tap
-- reaches its buttons; the OnUpdate stops once the movie frame is gone.
_G.MovieFrame = newFrame("MovieFrame")
MovieFrame.CloseDialog = newFrame()
MovieFrame.CloseDialog.shown = false
fire("PLAY_MOVIE")
assert(watcher.scripts.OnUpdate, "watching while a movie is up")
watcher.scripts.OnUpdate(watcher, 0.03)
assert(message().payload[1] == 1, "movie flag")
MovieFrame.CloseDialog.shown = true
watcher.scripts.OnUpdate(watcher, 0.03)
assert(message().payload[1] == 0, "skip dialog up: no movie flag")
MovieFrame.shown = false
fire("STOP_MOVIE")
watcher.scripts.OnUpdate(watcher, 0.03)
assert(message().payload[1] == 0 and watcher.scripts.OnUpdate == nil, "movie gone, OnUpdate off")

_G.CinematicFrame = newFrame("CinematicFrame")
CinematicFrame.closeDialog = newFrame()
CinematicFrame.closeDialog.shown = false
fire("CINEMATIC_START")
watcher.scripts.OnUpdate(watcher, 0.03)
assert(message().payload[1] == 1, "cinematic flag")
CinematicFrame.shown = false
fire("CINEMATIC_STOP")
watcher.scripts.OnUpdate(watcher, 0.03)
assert(message().payload[1] == 0 and watcher.scripts.OnUpdate == nil, "cinematic over")

-- The interface off the screen (a movie, Alt-Z): the line stays and says so, and the app reads no state from it.
interface.scripts.OnHide()
assert(lineFrame.shown and not message().up, "interface hidden")
interface.scripts.OnShow()
assert(message().up, "interface back")

-- Bit 24: the core wants a reload (another mode's addon, or the voice button's Edit Mode saved).
ns.reloadWanted = true
fire("FWT_ENABLED")
assert(decode():sub(25, 25) == "1", "reload wanted sets bit 24")
ns.reloadWanted = nil
fire("FWT_ENABLED")
assert(decode():sub(25, 25) == "0", "no reload wanted clears bit 24")

print("beacon_spec: ok")

local ns = ForeverGoUI
if not (ns and ns.app and ns.app.fishing) then return end
-- The fishing mode: the game on an upright screen (Core ns.Fishing), with the move stick at the bottom left, the whole spellwheel at the
-- bottom right and Fishing on its main button while no target is picked. The app has the switch: it turns the phone and sends FISH_ON or
-- FISH_OFF (Control.lua) once the game's window has its new shape.
--
-- What the main button does there is ForeverGo_Fishing's.
--
-- The places. Upright every button has a place of its own (ns.UprightPlace), and nothing about them is saved: TouchCore and Buttons refuse
-- it. The way back is the normal one, a new layout from the saved places. A fight locks the buttons, so for that the places of the other
-- screen are written down when it is left, and a restricted snippet puts them back at once. Going upright in a fight, the buttons only
-- keep their size and take their upright places after it. The game's own frames and the Quest box (Hud.lua) follow after the fight too.
ns.FISHING_FIRST = "Leave the fishing mode first."

local function log(text) if ns.debugOn then ns.Debug("fishing", text) end end
-- For what is not possible upright: says so, and returns it as a refusal.
function ns.FishingRefuses(what)
	log("refused: " .. what)
	return ns.FISHING_FIRST
end

-- dp from the bottom edge. The stick (TouchLayoutStore.upright) and the wheel reach up to 246, the stances and custom buttons lie over
-- the wheel in rows, then the cast bar, then the chat's panel (Upright.lua). controls: where windows end. width: the screen the sizes at
-- the top are for; a narrower one has them smaller.
local L = { controls = 288, row = 250, cast = 292, chat = 312, chatH = 220, line = 30, side = 8, wheel = 246, latch = 48, gap = 4, width = 384 }
ns.FISHING_DP = L

-- The app's own controls are at these places too: TouchLayoutStore.upright.
local KEYS = {
	STICK = { "BOTTOMLEFT", 0, 0 }, CHAT = { "BOTTOMLEFT", 11, 11 }, MIC = { "BOTTOMRIGHT", 12, L.chat }, LATCH = { "BOTTOMLEFT", L.side, 162 },
	JUMP = { "BOTTOMRIGHT", 168.5, 22 },
}

local function at(point, x, y, scale) return { point = point, x = x, y = y, scale = scale or 1 } end

-- The stances' width in dp, a button's pitch, how many custom buttons a row takes, and the row they start in: the stances' one when all fit.
local function rows()
	local forms, pitch = #ns.Buttons.stanceForms(), ns.Buttons.QuickGrid().slot + L.gap
	local stance = forms > 0 and forms * (30 + L.gap) or 0
	-- The totems have the stances' place, and the row over it when there are stances too (a single form shows none).
	local totems = ns.Totems and ns.Totems.Count() * (30 + L.gap) or 0
	local own = totems > 0 and forms > 1 and 1 or 0
	local lead = totems > 0 and own == 0 and totems or stance
	local n = ns.char and ns.char.mode ~= "grid" and ns.On("quickButtons") and ns.char.quick.n or 0
	local room = ns.Unit((ns.Screen())) - L.side - L.latch
	local columns = math.max(1, math.floor(room / pitch))
	-- The fishing buttons stand at the left of the first row (ForeverGo_Fishing/Row.lua).
	local beside = room - (ns.FishingRowWidth and ns.FishingRowWidth() or 0)
	local first = n > 0 and n * pitch + lead > beside and 1 + own or 0

	return { stance = stance, totems = totems, own = own, beside = beside, pitch = pitch, columns = columns, first = first, n = n, room = room, count = math.max(1 + own, first + math.ceil(n / columns)) }
end

-- What the rows after the first one add to the control zone's height, dp.
function ns.UprightExtra()
	local r = rows()
	return (r.count - 1) * r.pitch
end

local UPRIGHT = {
	-- The player's own wheel, smaller when it is larger than its corner.
	wheel = function(saved)
		local size = ns.Wheel.Layout(ns.Wheel.GEO, function(v) return v end).box
		return at("BOTTOMRIGHT", 0, 0, math.min(saved.scale or 1, L.wheel / size))
	end,
	stance = function()
		local r = rows()
		return at("BOTTOMRIGHT", L.side + (r.first == 0 and r.n * r.pitch or 0), L.row + 1, math.min(1, r.beside / math.max(1, r.stance)))
	end,
	totems = function()
		local r = rows()
		local x, wide = L.side + (r.own == 0 and r.first == 0 and r.n * r.pitch or 0), r.own == 1 and r.room or r.beside
		return at("BOTTOMRIGHT", x, L.row + r.own * r.pitch + 1, math.min(1, wide / math.max(1, r.totems), r.pitch / (30 + L.gap)))
	end,
	pet = function()
		local r = rows()
		return at("BOTTOMRIGHT", L.side, L.row + r.count * r.pitch, 0.85)
	end,
}

-- def's place upright. saved: its place on the other screen, of which only whether it shows and its shape count.
function ns.UprightPlace(def, saved)
	local quick, key = def.id:match("^quick:(%d+)$"), def.id:match("^key:(.+)$")
	local place
	if quick then
		local r, i = rows(), tonumber(quick) - 1
		place = at("BOTTOMRIGHT", L.side + i % r.columns * r.pitch, L.row + (r.first + math.floor(i / r.columns)) * r.pitch)
	elseif KEYS[key] then
		place = at(KEYS[key][1], KEYS[key][2], KEYS[key][3], key == "STICK" and math.min(saved.scale or 1, 1) or saved.scale)
	elseif UPRIGHT[def.id] then
		place = UPRIGHT[def.id](saved)
	else
		-- Linked to the wheel: where they are without a move. The Quest box has no place of its own then either (Quests.lua).
		place = {}
		for k, v in pairs(def.default or {}) do place[k] = v end
	end
	place.visible, place.square = saved.visible, saved.square

	return place
end

-- The way back in a fight ------------------------------------------------------------------------------------------------------
local screen = CreateFrame("Frame", "ForeverGoFishingScreen", UIParent, "SecureFrameTemplate")
screen:SetAllPoints(UIParent)

local swap = CreateFrame("Button", "ForeverGoFishingSwap", UIParent, "SecureHandlerClickTemplate")
swap:RegisterForClicks("AnyDown")
swap:SetFrameRef("buttons", ns.Secure)
swap:SetFrameRef("screen", screen)
-- laid: the buttons are on their upright places. Then each frame's old one is in f<i>...: a size to have (w in UIParent units for a frame
-- the grid sized, else what one of its units was) or its plain scale, a point, and the rule that shows it. "in": a point on its parent in dp. Else they only got smaller.
swap:SetAttribute("_onclick", [[
	if not PlayerInCombat() then return end
	local buttons, screen = self:GetFrameRef("buttons"), self:GetFrameRef("screen")
	if button == "FISH_ON" then
		-- They may lie upright already: the app sends the key again when it cannot read the line.
		buttons:SetScale(not (self:GetAttribute("laid") or self:GetAttribute("back")) and self:GetAttribute("ratio") or 1)
		return
	end
	buttons:SetScale(self:GetAttribute("laid") and 1 or self:GetAttribute("back") or 1)
	if not self:GetAttribute("laid") then return end
	self:SetAttribute("laid", nil)
	for i = 1, self:GetAttribute("n") do
		local frame, key = self:GetFrameRef("f" .. i), "f" .. i
		local scale, wide, point = self:GetAttribute(key .. "scale"), self:GetAttribute(key .. "w"), self:GetAttribute(key .. "point")
		local width = self:GetAttribute(key .. "width")
		if width then
			frame:SetWidth(width * self:GetAttribute("unit"))
			frame:SetHeight(self:GetAttribute(key .. "height") * self:GetAttribute("unit"))
		end
		if wide then scale = wide / frame:GetWidth() elseif self:GetAttribute(key .. "dp") then scale = scale / self:GetAttribute("unit") end
		if scale then frame:SetScale(scale) end
		if point and self:GetAttribute(key .. "in") then
			frame:ClearAllPoints()
			frame:SetPoint(point, frame:GetParent(), self:GetAttribute(key .. "to"), self:GetAttribute(key .. "x") * self:GetAttribute("unit"), self:GetAttribute(key .. "y") * self:GetAttribute("unit"))
		elseif point then
			frame:ClearAllPoints()
			frame:SetPoint(point, screen, self:GetAttribute(key .. "to"), self:GetAttribute(key .. "x") / scale, self:GetAttribute(key .. "y") / scale)
		end
		local rule = self:GetAttribute(key .. "rule")
		if rule then RegisterStateDriver(frame, "visibility", rule) end
	end
]])
swap:HookScript("PostClick", function() ns.ScreenChanged() end)

-- One dp of the screen the places are for, as of its last layout.
local unit

local function record()
	if not unit or ns.Fishing() or InCombatLockdown() then return end

	local Wheel, grid, n = ns.Wheel, ns.Grid.On(), 0
	local function keep(frame, rule, inside)
		n = n + 1
		local key = "f" .. n
		local function put(name, v) swap:SetAttribute(key .. name, v) end
		local point, to, relPoint, x, y = frame:GetPoint(1)
		local s = frame:GetScale()
		-- Its own place on the screen: the rest hangs on another of these, and the grid only uses the header's scale.
		local placed = to == UIParent and not (grid and frame == Wheel.header)
		local sized = placed and grid and frame.fgOnGrid
		swap:SetFrameRef(key, frame)
		put("scale", not sized and (placed and s * unit or s) or nil)
		put("dp", placed and not sized or nil)
		put("w", sized and frame:GetWidth() * s or nil)
		put("in", inside)
		local row = frame == _G.ForeverywhereTouchStance or frame == _G.ForeverywhereTouchTotems
		put("width", row and frame:GetWidth() / unit or nil)
		put("height", row and frame:GetHeight() / unit or nil)
		put("point", (placed or inside) and point or nil)
		put("to", (placed or inside) and relPoint or nil)
		put("x", placed and x * s or inside and x / unit or nil)
		put("y", placed and y * s or inside and y / unit or nil)
		put("rule", rule)
	end
	local off = not ns.On("wheel") and "hide" or nil
	if grid then
		keep(Wheel.header)
		keep(Wheel.main, Wheel.main.fgRule)
		keep(ns.Grid.Bar.header, ns.Grid.Bars() and "show" or "hide")
		for _, row in ipairs({ Wheel.inner, Wheel.outer, unpack(Wheel.dots) }) do keep(row, "hide") end
	end
	for _, def in ipairs(ns.Elements()) do
		local frame = def.frame
		local held = not def.blizz and def.id ~= "quests" and not (grid and frame == Wheel.header)
		if held then keep(frame, grid and frame.fgOnGrid and frame.fgRule or (frame == Wheel.header or def.id:find("^target:")) and off or nil) end
	end
	-- Closer together upright.
	for i = 1, #ns.Buttons.stanceForms() do keep(_G["ForeverywhereTouchStance" .. i], nil, true) end
	for _, button in ipairs(ns.Totems and ns.Totems.buttons or {}) do if button:IsShown() then keep(button, nil, true) end end
	swap:SetAttribute("n", n)
end

-- The UI was loaded in the mode, so the buttons were made with an upright screen's measures. Back from it they get a UI load of their own.
local loadedUpright = ns.Fishing()

local function sync()
	local w, h = GetPhysicalScreenSize()
	ns.Secure:SetScale(1)
	swap:SetAttribute("ratio", math.min(w, h) / math.max(w, h))
	swap:SetAttribute("laid", ns.Fishing() and unit ~= nil or nil)
	-- Laid out here only, by a UI load in the mode: they keep their size on the way out.
	swap:SetAttribute("back", ns.Fishing() and not unit and math.max(w, h) / math.min(w, h) or nil)
	if ns.Fishing() then swap:SetAttribute("unit", ns.Dp(1)) else unit = ns.Dp(1) end
	if loadedUpright and not ns.Fishing() then
		ns.screenWanted = true
		ns.UpdateReload()
	end
end

ns.Listen("FWT_TURN", function()
	log((ns.Fishing() and "leaving" or "entering") .. (InCombatLockdown() and ", in combat: the buttons follow after it" or ""))
	record()
end)
for _, event in ipairs({ "FWT_READY", "FWT_SCREEN", "FWT_ENABLED", "PLAYER_ENTERING_WORLD", "PLAYER_REGEN_ENABLED" }) do
	ns.Listen(event, function() ns.AfterCombat("fishing", sync) end)
end
-- The buttons can only be written down now, and may have to come back before the fight ends.
ns.Listen("PLAYER_REGEN_DISABLED", record)

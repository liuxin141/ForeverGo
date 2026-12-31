local ns = ForeverGoUI
if not (ns and ns.app and ns.app.fishing) then return end
-- Two things of the game's own that are different on the fishing mode's upright screen (Fishing.lua): the chat is a panel the chat button
-- opens and closes, and the target frame has its portrait on the left, like the player's. Back in landscape both are as they were.
local U = ns.FISHING_DP

-- The chat ---------------------------------------------------------------------------------------------------------------------
-- The game's docked chat windows, their tabs and typing lines hang on this frame, so showing it is all that opens the chat. None of them
-- is protected: it works in a fight too. Chat windows the player pulled out of the dock are away until the screen is wide again.
local TABS_ALPHA, LINE_END = 0.7, 44
local panel = CreateFrame("Frame", "ForeverGoChatPanel", UIParent)
panel:Hide()
panel:SetFrameStrata("LOW")
panel:SetFrameLevel(200)
panel:EnableMouse(true)
local back = panel:CreateTexture(nil, "BACKGROUND")
back:SetAllPoints()
back:SetColorTexture(0.03, 0.03, 0.04, 0.8)
local line = CreateFrame("Frame", nil, panel)
local lineBack = line:CreateTexture(nil, "BACKGROUND")
lineBack:SetAllPoints()
lineBack:SetColorTexture(1, 1, 1, 0.08)
local hint = line:CreateFontString(nil, "OVERLAY", "GameFontDisable")
hint:SetPoint("LEFT", 10, 0)
hint:SetText("Tap to type")
local away = CreateFrame("Frame", nil, UIParent)
away:Hide()

local homes, taken = {}, false

local function move(frame, to)
	if not frame or not ns.CanTouch(frame) then return end

	homes[frame] = homes[frame] or { parent = frame:GetParent(), strata = frame:GetFrameStrata(), level = frame:GetFrameLevel() }
	if frame:GetParent() ~= to then frame:SetParent(to) end
end

local function points(region)
	local out = {}
	for i = 1, region:GetNumPoints() do out[i] = { region:GetPoint(i) } end
	return out
end

local function setPoints(region, list)
	region:ClearAllPoints()
	for _, p in ipairs(list) do region:SetPoint(unpack(p)) end
end

-- Also for chat windows made since the last time.
local function take()
	taken = true
	move(_G.GeneralDockManager, panel)
	for _, name in pairs(CHAT_FRAMES or {}) do
		local frame, tab, box = _G[name], _G[name .. "Tab"], _G[name .. "EditBox"]
		local fresh = frame and not homes[frame]
		move(frame, frame and frame.isDocked and panel or away)
		if tab and frame and not frame.isDocked then move(tab, away) end
		move(box, frame and frame.isDocked and panel or away)
		if fresh and homes[frame] and frame.SetFading then
			homes[frame].fading = frame:GetFading()
			frame:SetFading(false)
		end
		-- The typing line ends before the microphone.
		if box and homes[box] and not homes[box].points then
			homes[box].points = points(box)
			setPoints(box, { { "TOPLEFT", frame, "BOTTOMLEFT", -5, -2 }, { "TOPRIGHT", frame, "BOTTOMRIGHT", -ns.Dp(LINE_END - 20), -2 } })
		end
	end
	panel:ClearAllPoints()
	panel:SetPoint("BOTTOMLEFT", UIParent, "BOTTOMLEFT", ns.Dp(U.side), ns.Dp(U.chat))
	panel:SetSize(ns.Screen() - 2 * ns.Dp(U.side), ns.Dp(U.chatH))
	line:ClearAllPoints()
	-- The game's typing line has its border in the upper half of its height.
	line:SetPoint("BOTTOMLEFT", ns.Dp(4), ns.Dp(U.line - 21))
	line:SetPoint("TOPRIGHT", panel, "BOTTOMRIGHT", -ns.Dp(LINE_END), ns.Dp(U.line - 5))
end

local function give()
	if not taken then return end

	taken = false
	for frame, home in pairs(homes) do
		if frame:GetParent() == panel or frame:GetParent() == away then
			frame:SetParent(home.parent)
			frame:SetFrameStrata(home.strata)
			frame:SetFrameLevel(home.level)
		end
		if home.fading ~= nil then frame:SetFading(home.fading) end
		if home.points then setPoints(frame, home.points) end
	end
	homes = {}
	panel:Hide()
end

-- Red on the chat button: a whisper came while the chat was closed.
local dot
local function mark(on)
	local button = _G.ForeverywhereTouchKeyCHAT
	if not dot and not (on and button) then return end

	if not dot then
		local holder = CreateFrame("Frame", nil, button)
		holder:SetFrameLevel(button:GetFrameLevel() + 20)
		holder:SetPoint("CENTER", button, "TOPRIGHT", -ns.Dp(5), -ns.Dp(5))
		dot = holder:CreateTexture(nil, "OVERLAY")
		dot:SetAllPoints()
		dot:SetTexture([[Interface\COMMON\Indicator-Red]])
		dot.holder = holder
	end
	dot.holder:SetSize(ns.Dp(16), ns.Dp(16))
	dot.holder:SetShown(on)
end

function ns.ChatOpen() return ns.Fishing() and panel:IsShown() end

function ns.ToggleChat()
	if not ns.Fishing() then return end

	if panel:IsShown() then return panel:Hide() end
	take()
	panel:Show()
end

local function paintTabs()
	hint:SetShown(ACTIVE_CHAT_EDIT_BOX == nil)
	for _, name in pairs(CHAT_FRAMES or {}) do
		local tab, frame = _G[name .. "Tab"], _G[name]
		-- The game fades them to a fifth without a mouse over them.
		if tab and frame.isDocked and tab:GetAlpha() < TABS_ALPHA then tab:SetAlpha(frame:IsShown() and 1 or TABS_ALPHA) end
	end
end
panel:SetScript("OnUpdate", paintTabs)
panel:SetScript("OnShow", function()
	mark(false)
	if ns.BeaconRefresh then ns.BeaconRefresh() end
	ns.Fire("FWT_CHAT")
end)
panel:SetScript("OnHide", function()
	if ACTIVE_CHAT_EDIT_BOX then ACTIVE_CHAT_EDIT_BOX:ClearFocus() end
	if ns.BeaconRefresh then ns.BeaconRefresh() end
	ns.Fire("FWT_CHAT")
end)

local function sync()
	if ns.Fishing() and ns.Session() and ns.On("hud") and ns.On("hudChat") then return take() end

	give()
	mark(false)
end
for _, event in ipairs({ "FWT_READY", "FWT_SCREEN", "FWT_ENABLED", "PLAYER_ENTERING_WORLD", "UPDATE_CHAT_WINDOWS" }) do ns.Listen(event, sync) end
for _, event in ipairs({ "CHAT_MSG_WHISPER", "CHAT_MSG_BN_WHISPER" }) do
	ns.Listen(event, function()
		if not taken then return end

		-- It can open a window of its own.
		C_Timer.After(0, function() if taken then take() end end)
		if not panel:IsShown() then mark(true) end
	end)
end

-- Opened another way, with a keyboard's Enter or a link: a hidden typing line can't take the focus.
local util = ChatFrameUtil or _G
local activate = ChatFrameUtil and "ActivateChat" or "ChatEdit_ActivateChat"
if type(util[activate]) == "function" then
	hooksecurefunc(util, activate, function(box)
		if not taken or panel:IsShown() then return end

		panel:Show()
		box:SetFocus()
	end)
end

-- The target and focus frames, portrait on the left ------------------------------------------------------------------------------
-- Every part is mirrored in the frame, and the art itself too. The health bar is protected and the game places it again for each target,
-- also in a fight, by the container's left edge: so the container moves instead, once. The rest are textures and texts, which a hook
-- may place again at any time.
local BAR_SHIFT = 64    -- the bar's right end is 147 from the container's left edge, and mirrored 211 from the frame's
local AURAS_X, AURAS_Y, AURAS_MAX = 64, 9, 5    -- beside the portrait; five a row, so buffs and debuffs are two rows at most
local OTHER = { LEFT = "RIGHT", RIGHT = "LEFT", TOPLEFT = "TOPRIGHT", TOPRIGHT = "TOPLEFT", BOTTOMLEFT = "BOTTOMRIGHT", BOTTOMRIGHT = "BOTTOMLEFT" }
local mirrored, hooked = {}, {}

-- Within its atlas piece.
local function flip(region, on) region:SetTexCoord(on and 1 or 0, on and 0 or 1, 0, 1) end

-- Its parts, and whether the art is flipped too.
local function parts(frame)
	local container, content = frame.TargetFrameContainer, frame.TargetFrameContent
	local main, icons = content.TargetFrameContentMain, content.TargetFrameContentContextual
	return {
		{ container.Portrait }, { container.FrameTexture, true }, { container.Flash, true }, { container.BossPortraitFrameTexture, true },
		{ main.ReputationColor, true }, { main.Name }, { main.LevelBackgroundCircle }, { main.HealthBarsContainer.HealthBarMask, true },
		{ main.ManaBar }, { main.ManaBar.ManaBarMask, true },
		{ icons.PvpBackgroundIcon }, { icons.PvpIcon }, { icons.LeaderIcon }, { icons.GuideIcon },
	}
end

local function reflect(frame)
	local saved = mirrored[frame]
	for _, part in ipairs(parts(frame)) do
		local region, art = part[1], part[2]
		if region and ns.CanTouch(region) then
			local now, was = points(region), saved[region]
			-- The game placed it again: that point is there next to the mirrored one.
			for _, p in ipairs(was and now or {}) do if p[1] == was[1][1] and p[1] ~= (OTHER[p[1]] or p[1]) then was = { p } end end
			saved[region] = was or now
			local list = {}
			for i, p in ipairs(saved[region]) do
				local rel = p[2]
				if rel == frame.TargetFrameContainer or rel == nil then rel = frame end
				list[i] = { OTHER[p[1]] or p[1], rel, OTHER[p[3]] or p[3], -(p[4] or 0), p[5] or 0 }
			end
			setPoints(region, list)
			if art then flip(region, true) end
		end
	end
end

local function auras(frame)
	local container = mirrored[frame] and frame.GetAuraContainer and frame:GetAuraContainer()
	if not container or not ns.CanTouch(container) then return end

	container:ClearAllPoints()
	container:SetPoint("TOPLEFT", frame.TargetFrameContainer.FrameTexture, "BOTTOMLEFT", AURAS_X, AURAS_Y)
end

local function auraCount(frame, buffs, debuffs)
	local container = frame.GetAuraContainer and frame:GetAuraContainer()
	if not (container and container.SetMaxBuffs) then return end

	container:SetMaxBuffs(buffs)
	container:SetMaxDebuffs(debuffs)
end

local function hook(frame)
	if hooked[frame] then return end

	hooked[frame] = true
	local function after(method, run) if type(frame[method]) == "function" then hooksecurefunc(frame, method, function() if mirrored[frame] then run(frame) end end) end end
	after("CheckClassification", reflect)
	after("AnchorAuraContainer", auras)
	after("ConfigureAuraContainer", function() auraCount(frame, AURAS_MAX, AURAS_MAX) end)
end

-- Out of combat (Hud.lua applyChrome).
function ns.MirrorUnits(on)
	for _, frame in ipairs({ _G.TargetFrame, _G.FocusFrame }) do
		local container = frame.TargetFrameContainer
		if container and frame.TargetFrameContent and on ~= (mirrored[frame] ~= nil) then
			container:ClearAllPoints()
			container:SetPoint("TOPLEFT", frame, "TOPLEFT", on and BAR_SHIFT or 0, 0)
			container:SetPoint("BOTTOMRIGHT", frame, "BOTTOMRIGHT", on and BAR_SHIFT or 0, 0)
			if on then
				hook(frame)
				mirrored[frame] = {}
				reflect(frame)
				auras(frame)
				auraCount(frame, AURAS_MAX, AURAS_MAX)
			else
				local saved = mirrored[frame]
				mirrored[frame] = nil
				for region, list in pairs(saved) do setPoints(region, list) end
				for _, part in ipairs(parts(frame)) do if part[1] and part[2] then flip(part[1], false) end end
				local limits = TargetFrameAuraContainerDefaults or {}
				auraCount(frame, limits.MaxBuffs or 32, limits.MaxDebuffs or 16)
				if frame.AnchorAuraContainer then pcall(frame.AnchorAuraContainer, frame) end
			end
		end
	end
end

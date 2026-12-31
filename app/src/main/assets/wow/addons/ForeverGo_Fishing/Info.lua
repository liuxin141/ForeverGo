local ns = ForeverGoUI
if not (ns and ns.app and ns.app.fishing) then return end
-- One line over the cast bar: the skill the game reports, and what was caught and got away since the screen was turned (Catches.lua).
-- A tap on it opens the Fishing page (Page.lua). Not drawn while the chat covers its place, or beside Schmendrick Fishing Forever, whose own display says the same.
local Row = ns.FishRow
local U = ns.FISHING_DP
-- REACH: how far over the line a tap still counts, dp.
local HEIGHT, OVER, REACH = 14, 14, 14

local frame = CreateFrame("Button", "ForeverGoFishingInfo", UIParent)
frame:SetFrameStrata("LOW")
frame:Hide()
Row.Info = frame
frame.text = frame:CreateFontString(nil, "OVERLAY", "GameFontHighlightSmall")
frame.text:SetPoint("CENTER")

local function wanted() return ns.Fishing() and ns.Session() and Row.Spell() and not ns.FishingOther() end
-- dp it takes from what lies over the cast bar (Hud.lua).
function ns.FishingInfoHeight() return wanted() and HEIGHT or 0 end

local function paint()
	if not frame:IsShown() then return end

	local name, _, rank, most = GetProfessionInfo((select(4, GetProfessions())))
	frame.text:SetText(("%s %d/%d · %s"):format(name, rank, most, Row.T.counts:format(Row.Catches.caught, Row.Catches.away)))
	frame:SetWidth(frame.text:GetStringWidth() + REACH)
end

local function sync()
	frame:SetScale(ns.Dp(1))
	frame:SetHeight(HEIGHT)
	frame:SetHitRectInsets(0, 0, -REACH, 0)
	frame:ClearAllPoints()
	frame:SetPoint("BOTTOM", UIParent, "BOTTOM", 0, U.cast + ns.UprightExtra() + OVER)
	frame:SetShown(wanted() and not ns.ChatOpen())
	paint()
end
for _, event in ipairs({ "FWT_READY", "FWT_SCREEN", "FWT_ENABLED", "FWT_QUICK", "FWT_CHAT", "PLAYER_ENTERING_WORLD", "SKILL_LINES_CHANGED" }) do ns.Listen(event, sync) end
ns.Listen("FWT_CATCH", paint)
frame:SetScript("OnClick", function() ns.Hub.Open("fishing") end)

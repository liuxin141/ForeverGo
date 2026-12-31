local ns = ForeverGoUI
if not (ns and ns.app and ns.app.fishing) then return end
-- Throw again: there only while the player's line is out, for a bobber that landed badly. One tap takes the line in and casts once.
local Row = ns.FishRow

local button = Row.Button("ForeverGoFishingAgain", 4)
button:SetAttribute("type", "macro")
button:Hide()
local icon = button.icon
icon:SetTexture([[Interface\Icons\Trade_Fishing]])
button:SetScript("PreClick", function() Row.Log("throw again") end)
-- What tells it from the main button's Fish: the game's own refresh arrow in its corner.
local arrow = button:CreateTexture(nil, "OVERLAY", nil, 2)
arrow:SetTexture([[Interface\Buttons\UI-RefreshButton]])
arrow:SetPoint("BOTTOMRIGHT", icon, "BOTTOMRIGHT", 0, 0)

local learned = false
local function learn()
	local d = button:GetWidth() * 0.5
	arrow:SetSize(d, d)
	local spell = Row.Spell()
	if spell == learned then return end

	learned = spell
	button:SetAttribute("macrotext", spell and "/stopcasting\n/cast " .. spell or nil)
	RegisterStateDriver(button, "visibility", spell and ("[channeling:%s] show; hide"):format(spell) or "hide")
end
for _, event in ipairs({ "FWT_READY", "FWT_SCREEN", "PLAYER_ENTERING_WORLD", "SKILL_LINES_CHANGED", "SPELLS_CHANGED" }) do
	ns.Listen(event, function() ns.AfterCombat("fishing:again", learn) end)
end

local ns = ForeverGoUI
if not (ns and ns.app and ns.app.fishing) then return end
-- The Fishing page of ForeverGo's own window: the sound switch, and what this time brought. It only reads, and holds no secure button: a
-- window with one can't be closed in a fight.
local Row = ns.FishRow
local T = Row.T
local LINE, ICON = 30, 24

local function text(line, point, x)
	local fs = line:CreateFontString(nil, "ARTWORK", "GameFontHighlight")
	fs:SetPoint(point, x, 0)
	return fs
end

local function build(page, ui)
	ui.Toggle("fishQuiet", T.quiet, {
		desc = T.quietNote, get = function() return ns.FishingQuiet() end, set = ns.FishingQuiet,
		disabled = function() return ns.FishingOther() and "Schmendrick Fishing Forever" or nil end,
	})
	ui.Section(T.thisTime)
	ui.Info(T.time, function() return T.minutes:format(Row.Minutes()) end)
	ui.Info(T.casts, function() return Row.Catches.casts end)
	ui.Info(T.away, function() return Row.Catches.away end)
	ui.Info(T.caught, function() return Row.Catches.caught end)

	local content, top, lines = page.content, page.y, {}
	local none = content:CreateFontString(nil, "ARTWORK", "GameFontDisable")
	none:SetPoint("TOPLEFT", 8, -top - 8)
	none:SetText(T.nothing)
	local function line(i)
		if lines[i] then return lines[i] end

		local one = CreateFrame("Frame", nil, content)
		one:SetPoint("TOPLEFT", 0, -top - (i - 1) * LINE)
		one:SetSize(content:GetWidth(), LINE)
		one.icon = one:CreateTexture(nil, "ARTWORK")
		one.icon:SetSize(ICON, ICON)
		one.icon:SetPoint("LEFT", 8, 0)
		one.name, one.count = text(one, "LEFT", 16 + ICON), text(one, "RIGHT", -8)
		lines[i] = one
		return one
	end
	local list = {}
	function list.refresh()
		local fish = Row.Catches.fish
		for i, entry in ipairs(fish) do
			local one = line(i)
			one.icon:SetTexture(entry.icon)
			one.name:SetText(entry.link)
			one.count:SetText(entry.n)
			one:Show()
		end
		for i = #fish + 1, #lines do lines[i]:Hide() end
		none:SetShown(#fish == 0)
		content:SetHeight(top + math.max(1, #fish) * LINE)
	end
	page.rows[#page.rows + 1] = list
end

ns.Hub.AddPage("fishing", { title = T.title, icon = [[Interface\Icons\Trade_Fishing]], order = 65, build = build })
ns.Listen("FWT_CATCH", function() ns.Hub.Refresh() end)

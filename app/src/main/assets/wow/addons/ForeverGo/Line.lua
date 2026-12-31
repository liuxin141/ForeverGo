local _, ns = ...
if not ns.app then return end
-- The addon's only way out to the app while the game runs: the bottom row of the picture, one pixel high, over the full width. The app reads
-- it from the game's own frame, before anything scales or changes it (layout: the app's LineRow.kt). Every pixel is black or has some of its
-- channels at LEVEL, which the eye sees as black too, so the row needs no cover. Pixel 0 shows the dark level and pixel 1 the lit one: colour
-- settings can move both, and the app measures against them. Beacon.lua has pixels 2 to 57, Debug.lua 58 to 377, the rest stays black.
-- No parent: a movie hides UIParent, and the line has to stay. Above every window: covered, it would tell the app the player left the world.
local LEVEL = 16 / 255
local WHITE = "Interface\\Buttons\\WHITE8X8"

local line = CreateFrame("Frame", "ForeverGoLine")
line:SetFrameStrata("TOOLTIP")
line:EnableMouse(false)

-- Snapping moves an edge to a pixel of its own choice. Ours are on whole pixels already.
local function texture(layer)
	local t = line:CreateTexture(nil, layer)
	t:SetTexture(WHITE)
	t:SetSnapToPixelGrid(false)
	t:SetTexelSnappingBias(0)
	t:SetVertexColor(0, 0, 0)

	return t
end

local cells, users = {}, {}
texture("BACKGROUND"):SetAllPoints(line)

-- Without a parent the screen is 768 units high whatever the interface scale is, so this is one pixel of the game's picture.
local function pixel()
	local _, height = GetPhysicalScreenSize()
	return 768 / (height > 0 and height or 768)
end

local function placeCell(at, size)
	cells[at]:SetSize(size, size)
	cells[at]:SetPoint("BOTTOMLEFT", line, "BOTTOMLEFT", at * size, 0)
end

local function place()
	local size = pixel()
	line:SetHeight(size)
	for at in pairs(cells) do placeCell(at, size) end
end
line:SetPoint("BOTTOMLEFT", nil, "BOTTOMLEFT", 0, 0)
line:SetPoint("BOTTOMRIGHT", nil, "BOTTOMRIGHT", 0, 0)

-- Takes `count` pixels from `first` on. The function it returns paints them, 0 to 7 each: red * 4 + green * 2 + blue. nil blanks them,
-- and the line hides once nobody uses it.
function ns.LineCells(first, count)
	local painted, size = {}, pixel()
	for at = first, first + count - 1 do
		cells[at], painted[at] = texture("OVERLAY"), 0
		placeCell(at, size)
	end

	return function(values)
		for i = 1, count do
			local at, v = first + i - 1, values and values[i] or 0
			if painted[at] ~= v then
				painted[at] = v
				cells[at]:SetVertexColor(math.floor(v / 4) * LEVEL, math.floor(v / 2) % 2 * LEVEL, v % 2 * LEVEL)
			end
		end
		users[first] = values and true or nil
		line:SetShown(next(users) ~= nil)
	end
end

ns.LineCells(0, 2)({ 0, 7 })
users[0] = nil
line:Hide()
place()

for _, event in ipairs({ "PLAYER_LOGIN", "DISPLAY_SIZE_CHANGED", "UI_SCALE_CHANGED", "FWT_SCREEN" }) do ns.Listen(event, place) end

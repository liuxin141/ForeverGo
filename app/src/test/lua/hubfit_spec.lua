-- Run from the repo root: lua app/src/test/lua/hubfit_spec.lua
-- The ForeverGo window with its side tabs stays inside the game's picture, upright, in landscape and at the Virtual pad's size, and a wide
-- picture shows it as large as before.
dofile("app/src/test/lua/guard.lua")
local world = dofile("app/src/test/lua/grid_world.lua")
for _, name in ipairs({ "Quests", "Upright", "Hub" }) do table.insert(world.FILES, name) end
GetCurrentKeyBoardFocus, GetProfessions = function() end, function() return nil, nil, nil, 4 end

local TABS, BODY_W, SCALE, MARGIN = 9, 465, 0.8, 16
-- A Galaxy S26 Ultra. The interface heights are the ones the game reported on that phone.
local flat = { w = 3120, h = 1440, density = 3.75, heightIn = 2.7, cutout = 37 }
local up = { w = 1440, h = 3120, density = 3.75, heightIn = 5.9, cutout = 0, top = 37, middle = true, rects = {} }
local SIZES = {
	{ name = "upright", w = 816, h = 1766, height = 1200, screen = up },
	{ name = "landscape", w = 1766, h = 816, height = 725, screen = flat, full = true },
	{ name = "pad", w = 1342, h = 1074, height = 820, screen = flat, full = true },
}

local function check(size)
	local mine = { wheel = { point = "BOTTOMRIGHT", x = 100, y = 130, scale = 1.1, visible = true } }
	local ns = world.boot({ char = { layout = mine }, fishing = true, screen = size.screen, pixels = { size.w, size.h }, height = size.height, core = { "Line", "Control", "Beacon" }, setup = function(n) n.WindowStrata = function() end end })
	assert(ns.Fishing() == (size.h > size.w), size.name)
	local function skip(name) return name:find("^ForeverGoHub") end
	local before = world.snapshot(skip)
	ns.Hub.Open("fishing")
	assert(ns.Hub.IsOpen(), size.name .. " opens")

	local W, H = ns.Screen()
	local hub = world.named.ForeverGoHub
	local function inside(f, what)
		local l, t, r, b = world.rect(f)
		assert(l >= 0 and t >= 0 and r <= W - MARGIN + 1e-6 and b <= H, ("%s: %s at %.1f %.1f %.1f %.1f of %.1f x %.1f"):format(size.name, what, l, t, r, b, W, H))
		return l, t, r, b
	end
	local _, _, right, bottom = inside(hub, "the window")
	local count, fishing = 0, false
	for _, f in ipairs(world.frames) do
		if rawget(f, "page") and f:GetParent() and f:GetParent():GetParent() == hub and f:IsVisible() then
			local l, _, _, b = inside(f, "tab " .. f.id)
			assert(math.abs(l - right) < 1e-6 and b <= bottom, size.name .. ": the tab is beside the window " .. f.id)
			count, fishing = count + 1, fishing or f.id == "fishing"
		end
	end
	assert(count == TABS and fishing, size.name .. ": all tabs, with Fishing: " .. count)
	if size.full then
		assert(math.abs(hub:GetScale() - ns.Dp(SCALE)) < 1e-9 and math.abs(world.rect(hub) - ns.Dock().left) < 1e-6, size.name .. ": as large as before, at the left")
		assert(hub.w == BODY_W, size.name)
	end

	local after = world.snapshot(skip)
	for name, line in pairs(before) do assert(after[name] == line, size.name .. " moved " .. name) end
	io.write(("%-9s window and tabs %.0f to %.0f of %.0f units, scale %.3f\n"):format(size.name, world.rect(hub), right + 36 * hub:GetScale(), W, hub:GetScale()))
end
for _, size in ipairs(SIZES) do check(size) end
io.write("hubfit_spec ok\n")

dofile("app/src/test/lua/guard.lua")
-- Slotless.lua: slot-free action buttons. Attributes per kind, out of combat only; native drops; our own visuals; no action slot.

local function eq(a, b, msg) if a ~= b then error((msg or "") .. " expected " .. tostring(b) .. " got " .. tostring(a), 2) end end

local combat, cursor, slotCalls, errors = false, nil, 0, {}
local function frame(kind)
	local f = { kind = kind, attrs = {}, scripts = {}, shown = true }
	function f:SetAttribute(k, v) if combat then error("SetAttribute in combat") end self.attrs[k] = v end
	function f:GetAttribute(k) return self.attrs[k] end
	function f:SetScript(k, fn) self.scripts[k] = fn end
	function f:HookScript(k, fn)
		local old = self.scripts[k]
		self.scripts[k] = old and function(...) old(...) fn(...) end or fn
	end
	function f:RegisterForClicks(...) self.clicks = { ... } end
	function f:RegisterForDrag(...) self.drag = { ... } end
	function f:CreateFontString() local t = frame("text") function t:SetPoint() end function t:SetText(v) self.text = v end return t end
	function f:SetTexture(v) self.texture = v end
	function f:SetVertexColor(r, g, b) self.colour = { r, g, b } end
	function f:SetCooldown(s, d) self.cd = { s, d } end
	function f:Clear() self.cd = nil end
	function f:IsVisible() return self.shown end
	return f
end
local made = {}
CreateFrame = function(kind, _, _, template) local f = frame(kind) f.template = template made[#made + 1] = f return f end
InCombatLockdown = function() return combat end
GetTime = function() return 50 end
GetCursorInfo = function() if cursor then return cursor[1], cursor[2], cursor[3], cursor[4] end end
ClearCursor = function() cursor = nil end
UIErrorsFrame = { AddMessage = function(_, m) errors[#errors + 1] = m end }
ERR_NOT_IN_COMBAT = "You can't do that while in combat"
PickupAction = function() slotCalls = slotCalls + 1 end
PlaceAction = function() slotCalls = slotCalls + 1 end
GetActionInfo = function() slotCalls = slotCalls + 1 end
UnitExists = function() return true end
local inRange, usable, noMana = true, true, false
C_Spell = {
	GetSpellName = function(id) return ({ [772] = "Rend", [6547] = "Rend" })[id] end,
	GetSpellTexture = function(id) return "spell" .. id end,
	GetSpellCooldown = function() return { startTime = 10, duration = 6 } end,
	IsSpellUsable = function() return usable, noMana end,
	IsCurrentSpell = function() return false end,
	IsSpellInRange = function() return inRange end,
	PickupSpell = function(id) cursor = { "spell", 1, "spell", id } end,
}
C_Item = {
	GetItemIconByID = function(id) return "item" .. id end, GetItemCount = function() return 5 end,
	IsItemInRange = function() return nil end, PickupItem = function(id) cursor = { "item", id } end,
}
C_Container = { GetItemCooldown = function() return 0, 0 end }
GetMacroInfo = function(i) if i == 3 or i == "Mine" then return "Mine", "macroicon" end end
GetMacroSpell = function() return nil end
PickupMacro = function(name) cursor = { "macro", 3 } end

local listened = {}
local ns = { app = true }
ns.Listen = function(e, fn)
	local old = listened[e]
	listened[e] = old and function(...) old(...) fn(...) end or fn
end
local dirty, jobs = 0, {}
ns.Dirty = function() dirty = dirty + 1 end
ns.Fire = function(e, ...) if listened[e] then listened[e](...) end end
ns.AfterCombat = function(key, fn) if combat then jobs[key] = fn else fn() end end
ns.Slot = {
	Skin = function(owner) local s = { icon = frame("icon"), box = frame("box") } owner.slot = s return s end,
	Cooldown = function(owner, cd) owner.slotCd = cd end,
	Empty = function(owner, e) owner.empty = e end,
	Selected = function(owner, on) owner.selected = on end,
	Flash = function(owner, on) owner.flash = on end,
	Secret = function() return false end,
	-- Wheel.lua's Slot.SetCooldown with plain values (wheel_spec covers the secret path).
	SetCooldown = function(cd, start, duration) if start and duration and duration > 0 then cd:SetCooldown(start, duration) else cd:Clear() end end,
	Press = function(owner, down) owner.pressed = down end,
}
local tip = { shown = false }
GameTooltip = tip
function tip:SetOwner(owner) self.owner, self.spell, self.shown = owner, nil, false end
function tip:IsOwned(owner) return self.owner == owner end
function tip:SetSpellByID(id) self.spell = id end
function tip:SetItemByID(id) self.item = id end
function tip:Show() self.shown = true end
function tip:Hide() self.shown = false end
local placed = 0
ns.TipPlace = function(t) assert(t == tip) placed = placed + 1 end
ns.GoActions = { EnsureMacro = function(row) return "FG " .. row[1] end }
ForeverGoUI = ns
assert(loadfile("app/src/main/assets/wow/addons/ForeverGo_Touch/Slotless.lua"))("ForeverGo", ns)
local S = ns.Slotless

-- Attributes per kind: a Max spell by name, a rank by its ID, an item as "item:ID", a macro by name.
local REND_MAX = { kind = "spell", id = 6547, name = "Rend", max = true }
local REND_1 = { kind = "spell", id = 772, name = "Rend" }
local POTION = { kind = "item", id = 929 }
local MINE = { kind = "macro", id = "Mine" }
local a = S.Attributes(REND_MAX) eq(a.type, "spell") eq(a.spell, "Rend", "Max: by name, the highest rank")
a = S.Attributes(REND_1) eq(a.spell, 772, "a rank: exactly that ID")
a = S.Attributes(POTION) eq(a.type, "item") eq(a.item, "item:929")
-- The game's own vehicle / override slot (the wheel's page 1 on such a bar): shown and used, never written.
a = S.Attributes({ kind = "action", id = 157 }) eq(a.type, "action") eq(a.action, 157) eq(S.Attributes(nil).action, nil)
a = S.Attributes(MINE) eq(a.type, "macro") eq(a.macro, "Mine")
eq(next(S.Attributes(nil)), nil, "nothing clears")
eq(S.Key(REND_MAX), "max:Rend") eq(S.Key(REND_1), "id:772") eq(S.Key(POTION), "item:929") eq(S.Key(MINE), "macro:Mine")

-- A button: secure action template, left clicks, draggable, our cooldown and count.
local stored
local b = S.Make("ForeverywhereTouchQuick1", nil, function(button, entry) stored = entry S.Set(button, entry) end)
eq(b.template, "SecureActionButtonTemplate") eq(b.clicks[1], "LeftButtonUp") eq(b.drag[1], "LeftButton") eq(b.attrs.action, nil, "no action slot")
-- A touch-down that becomes a drag must not cast: release only, whatever ActionButtonUseKeyDown says.
eq(#b.clicks, 1, "no LeftButtonDown") eq(b.attrs.useOnKeyDown, false, "acts on release")
eq(b.empty, true, "empty: the black disc")
assert(S.Set(b, REND_1))
-- Tap: the finger lands (enter: pressed), the app's left click at release casts; no tooltip at any point.
b.scripts.OnEnter(b) eq(b.pressed, true, "pressed as the finger lands") eq(tip.shown, false, "no tooltip on touch-down")
b.scripts.OnMouseDown(b, "LeftButton") eq(tip.shown, false, "no tooltip on a tap")
-- Hold: the app's right click at 450 ms shows it over the chat; right clicks are not registered, so no cast.
b.scripts.OnMouseDown(b, "RightButton")
eq(tip.shown, true, "a hold shows the tooltip") eq(tip.owner, b) eq(tip.spell, 772) eq(placed, 1, "placed over the chat")
for _, c in ipairs(b.clicks) do assert(not c:find("^Right"), "a hold never casts") end
b.scripts.OnLeave(b) eq(tip.shown, false, "hidden when the finger lifts (the app parks the cursor)") eq(b.pressed, false)
b.scripts.OnMouseDown(b, "RightButton") b.scripts.OnDragStart(b) eq(tip.shown, false, "hidden on a drag")
b.scripts.OnMouseDown(b, "RightButton") b.scripts.OnMouseDown(b, "LeftButton") eq(tip.shown, false, "hidden by a tap")
eq(b.attrs.type, "spell") eq(b.attrs.spell, 772) eq(b.icon.texture, "spell772") eq(b.fgCooldown.cd[2], 6, "its cooldown") eq(b.empty, false)
eq(S.Get(b), REND_1)
-- Usable greying, no mana blue, out of range red.
usable = false S.Update(b) eq(b.icon.colour[1], 0.4, "unusable: grey")
usable, noMana = false, true S.Update(b) eq(b.icon.colour[3], 1, "no mana: blue") eq(b.icon.colour[1], 0.5)
usable, noMana = true, false inRange = false S.Update(b) S.Range(b) eq(b.icon.colour[1], 0.8, "out of range: red") eq(b.icon.colour[2], 0.1)
inRange = true S.Update(b) S.Range(b) eq(b.icon.colour[1], 1, "in range: plain")
-- A wheel (action template) button: the HotKey becomes the native range dot, whose indicator needs the RANGE_INDICATOR text.
local hot = frame("hotkey") function hot:SetText(t) self.text = t end function hot:GetText() return self.text end
local seen
b.fgAction, b.HotKey, RANGE_INDICATOR, ActionButton_UpdateRangeIndicator = true, hot, "*", function(_, checks, inside) seen = { checks, inside, hot.text } end
inRange = false S.Range(b) eq(seen[1], true) eq(seen[2], false, "out of range reaches the indicator") eq(seen[3], "*", "dot text set first")
inRange = true S.Range(b) eq(seen[1], false, "in range: no dot (no grey one)")
b.fgAction, b.HotKey, RANGE_INDICATOR, ActionButton_UpdateRangeIndicator, inRange = nil, nil, nil, nil, true
assert(S.Set(b, POTION)) eq(b.attrs.type, "item") eq(b.attrs.spell, nil, "the old kind's attribute cleared") eq(b.fgCount.text, 5, "item count")
-- Combat: refused, nothing changed.
combat = true eq(S.Set(b, MINE), false) eq(b.attrs.type, "item") combat = false
assert(S.Clear(b)) eq(b.attrs.type, nil) eq(b.empty, true)

-- Native drop (OnReceiveDrag): what the cursor holds, the cursor let go, the owner stores it.
cursor = { "spell", 12, "spell", 772 }
b.scripts.OnReceiveDrag(b)
eq(stored.kind, "spell") eq(stored.id, 772) eq(stored.name, "Rend") eq(cursor, nil) eq(b.attrs.spell, 772)
cursor = { "macro", 3 } b.scripts.OnReceiveDrag(b) eq(stored.id, "Mine", "a macro by name")
-- Our book's drag: the book entry wins (a Max entry stays Max).
ns.Book = { DragEntry = function() return { spell = 6547, name = "Rend", max = true } end }
cursor = { "spell", 12, "spell", 6547 } b.scripts.OnReceiveDrag(b) eq(stored.max, true) eq(b.attrs.spell, "Rend") ns.Book = nil
-- A click while holding something places it and does not cast: no type for that click, back after it.
cursor = { "item", 929 } b.scripts.PreClick(b) eq(b.attrs.type, nil, "no cast on the dropping click") eq(stored.id, 929)
b.scripts.PostClick(b) eq(b.attrs.type, "item", "type back")
b.scripts.PreClick(b) eq(b.attrs.type, "item", "a plain click casts")
-- In combat: refused with the client's message, the cursor kept.
combat = true cursor = { "spell", 1, "spell", 772 } b.scripts.OnReceiveDrag(b)
eq(errors[1], "You can't do that while in combat") eq(stored.id, 929) eq(cursor[4], 772) combat = false cursor = nil

-- Mounts: the game ignores one cast by ID, so it goes by name, saved entries too; a mount dragged from Collections is taken.
do
	local names = C_Spell.GetSpellName
	C_Spell.GetSpellName = function(id) return id == 18990 and "Brown Kodo" or names(id) end
	C_MountJournal = {
		GetMountFromSpell = function(id) return (id == 18990 or id == 458) and 7 or nil end,
		GetMountInfoByID = function(id) if id == 7 then return "Brown Kodo", 18990 end end,
	}
	eq(S.Attributes({ kind = "spell", id = 18990 }).spell, "Brown Kodo", "a saved mount: by name")
	eq(S.Attributes({ kind = "spell", id = 458, name = "Brown Horse" }).spell, "Brown Horse", "its stored name while the client has none")
	eq(S.Attributes(REND_1).spell, 772, "a rank still by its ID")
	cursor = { "mount", 7, 1 } b.scripts.OnReceiveDrag(b)
	eq(stored.kind, "spell") eq(stored.id, 18990) eq(stored.name, "Brown Kodo") eq(cursor, nil) eq(b.attrs.type, "spell") eq(b.attrs.spell, "Brown Kodo")
	cursor = { "mount", 8, 2 } eq(S.FromCursor(), nil, "an unknown mount") cursor = nil
	C_Spell.GetSpellName, C_MountJournal = names, nil
	S.Set(b, POTION)
end

-- Issue #54. Improved Ghost Wolf puts 1238640 in Ghost Wolf's (2645) place and the spellbook lists 1238640. The game ignores that
-- one cast by ID, so the button casts the spell it replaced. Another rank is never taken for one.
do
	local names, talent = C_Spell.GetSpellName, true
	C_Spell.GetSpellName = function(id) return (id == 2645 or id == 1238640) and "Ghost Wolf" or names(id) end
	C_Spell.GetBaseSpell = function(id) return talent and id == 1238640 and 2645 or id == 6547 and 772 or id end
	C_Spell.GetSpellSubtext = function(id) return ({ [772] = "Rank 1", [6547] = "Rank 2" })[id] or "" end
	local wolf = S.FromBook({ spell = 1238640, name = "Ghost Wolf" })
	assert(S.Set(b, wolf)) eq(b.attrs.type, "spell") eq(b.attrs.spell, 2645, "casts the replaced spell")
	eq(b.icon.texture, "spell1238640", "shows the talent's") eq(wolf.id, 1238640) eq(S.Key(wolf), "id:1238640", "still marked as placed")
	eq(S.Attributes({ kind = "spell", id = 6547 }).spell, 6547, "a rank by its own ID")
	eq(S.Attributes({ kind = "spell", id = 2645 }).spell, 2645, "the trained spell as it is")
	talent = false eq(S.Attributes(wolf).spell, 2645, "still casts after the talent is gone")

	-- Saved by an older version, and the client learns of the talent after the button was set: right from then on, not in combat.
	local old, before = { kind = "spell", id = 1238640 }, dirty
	S.Set(b, old) eq(b.attrs.spell, 1238640)
	talent = true combat = true ns.Fire("SPELLS_CHANGED") eq(b.attrs.spell, 1238640, "waits for combat to end")
	combat = false jobs["slotless:spells"]() eq(b.attrs.spell, 2645) eq(old.base, 2645) eq(dirty, before + 1, "saved")
	ns.Fire("SPELLS_CHANGED") eq(dirty, before + 1, "once")

	-- Without C_Spell.GetBaseSpell: C_SpellBook's function, then the old global.
	local find = C_Spell.GetBaseSpell
	local function casts() return S.Attributes({ kind = "spell", id = 1238640 }).spell end
	C_Spell.GetBaseSpell, C_SpellBook = nil, { FindBaseSpellByID = find } eq(casts(), 2645, "C_SpellBook")
	C_SpellBook, FindBaseSpellByID = nil, find eq(casts(), 2645, "the global")
	eq(S.Attributes({ kind = "spell", id = 6547 }).spell, 6547, "a rank by its own ID there too")

	-- The Debug Log: nothing while it is off, then each line once.
	local lines = {}
	ns.Debug = function(part, text, level, private) lines[#lines + 1] = table.concat({ part, level, tostring(private), text }, " ") end
	casts() eq(#lines, 0, "logging is off")
	ns.debugOn = true casts() casts() eq(#lines, 1, "once") eq(lines[1], "button I true spell 1238640 casts as 2645")
	talent = false S.Attributes(wolf) eq(lines[2], "button I true spell 1238640 casts as 2645, remembered")
	S.Attributes(REND_1) eq(#lines, 2, "nothing for a spell cast as it is")
	FindBaseSpellByID = nil eq(casts(), 1238640) casts() eq(#lines, 3) eq(lines[3], "button W nil no API for the spell a talent replaced")
	ns.debugOn, ns.Debug = nil, nil
	C_Spell.GetSpellName, C_Spell.GetBaseSpell, C_Spell.GetSpellSubtext = names, nil, nil
	S.Set(b, POTION)
end

-- More spells like Ghost Wolf (#54): what the button holds must be something the game casts.
do
	local names, book = C_Spell.GetSpellName, C_SpellBook
	local NAMES = { [1238640] = "Ghost Wolf", [2645] = "Ghost Wolf", [5782] = "Fear", [403828] = "Menace", [1752] = "Sinister Strike", [1757] = "Sinister Strike",
		[1240193] = "Slam", [1310196] = "Slam", [1464] = "Slam", [1310197] = "Slam", [5487] = "Bear Form", [9634] = "Dire Bear Form", [688] = "Summon Imp" }
	local BASE = { [1238640] = 2645, [403828] = 5782, [1310196] = 1240193, [1310197] = 1464 }
	local RANKS = { [5782] = "Rank 1", [1752] = "Rank 1", [1757] = "Rank 2", [1240193] = "Rank 1", [1310196] = "Rank 1", [1464] = "Rank 2", [1310197] = "Rank 2" }
	local talent, known, byName = true, {}, {}
	C_Spell.GetSpellName = function(id) return NAMES[id] or names(id) end
	C_Spell.GetBaseSpell = function(id) return talent and BASE[id] or id end
	C_Spell.GetOverrideSpell = function(id) for now, base in pairs(BASE) do if talent and base == id then return now end end return id end
	C_Spell.GetSpellSubtext = function(id) return RANKS[id] or "" end
	C_Spell.GetSpellInfo = function(name) return byName[name] and { spellID = byName[name] } or nil end
	C_SpellBook = { IsSpellKnownOrInSpellBook = function(id, bank) return known[id] == (bank or 0) end }
	local function casts(id) return S.Attributes({ kind = "spell", id = id }).spell end

	-- A swap to a spell with another name and rank text is still a swap.
	known[5782] = 0 eq(casts(403828), 5782, "Menace casts through Fear")

	-- A new rank takes the old one's place: the button moves along, out of combat, and what it shows with it.
	known[1752] = 0 byName["Sinister Strike"] = 1752
	local strike = { kind = "spell", id = 1752 }
	S.Set(b, strike) eq(b.attrs.spell, 1752, "the known rank")
	known[1752], known[1757], byName["Sinister Strike"] = nil, 0, 1757
	combat = true ns.Fire("SPELLS_CHANGED") eq(b.attrs.spell, 1752, "not in combat")
	combat = false jobs["slotless:spells"]() eq(b.attrs.spell, 1757, "the rank that replaced it") eq(b.icon.texture, "spell1757") eq(strike.id, 1752, "the entry stays")
	known[1752] = 0 eq(casts(1752), 1752, "a lower rank the player still knows stays that rank")
	-- Trained while a talent swaps both ranks: the new rank's trained spell.
	known[1464], byName.Slam = 0, 1310197 eq(casts(1310196), 1464, "Slam with Improved Slam")
	known[9634] = 0 eq(casts(5487), 9634, "Bear Form becomes Dire Bear Form")
	known[688] = 1 byName["Summon Imp"] = 1757 eq(casts(688), 688, "a spell the pet knows is left alone")
	known[688] = nil byName["Summon Imp"] = nil eq(casts(688), 688, "unlearned: nothing to put in its place")

	-- What a button shows is what it casts now: the talent's version while there is one, a Max spell's newest rank.
	known[2645] = 0
	local wolf = { kind = "spell", id = 1238640 }
	S.Set(b, wolf) eq(b.icon.texture, "spell1238640") eq(S.SpellOf(wolf), 1238640)
	talent = false ns.Fire("SPELLS_CHANGED") eq(b.attrs.spell, 2645) eq(b.icon.texture, "spell2645", "the talent is gone") eq(S.SpellOf(wolf), 2645)
	eq(S.SpellOf({ kind = "spell", id = 1752, name = "Sinister Strike", max = true }), 1757, "Max")
	C_Spell.GetSpellName, C_SpellBook = names, book
	C_Spell.GetBaseSpell, C_Spell.GetOverrideSpell, C_Spell.GetSpellSubtext, C_Spell.GetSpellInfo = nil, nil, nil, nil

	-- A toy in the Toy Box is in no bag, and still usable.
	local count = C_Item.GetItemCount
	C_Item.GetItemCount = function() return 0 end
	S.Set(b, { kind = "item", id = 1973 }) eq(b.icon.colour[1], 0.4, "an item that is gone is grey")
	PlayerHasToy = function(id) return id == 1973 end
	S.Update(b) eq(b.icon.colour[1], 1, "a toy is not")
	C_Item.GetItemCount, PlayerHasToy = count, nil
	S.Set(b, POTION)
end

-- Book entries: spell, rank, item, macro, Go action (its character macro).
eq(S.FromBook({ spell = 6547, name = "Rend", max = true }).max, true)
eq(S.FromBook({ spell = 772, name = "Rend" }).max, nil)
eq(S.FromBook({ item = 929 }).kind, "item") eq(S.FromBook({ macro = "Mine" }).id, "Mine")
eq(S.FromBook({ entry = { "target" } }).id, "FG target", "a Go action: its macro")
-- To a wheel slot: picked up by id.
S.Pickup(REND_1) eq(cursor[4], 772) cursor = nil

eq(slotCalls, 0, "no action slot read, picked up or placed")

-- In combat every spell, item and action answer may be secret: comparing, adding or concatenating one errors (as the
-- client's "attempt to compare ... a secret number value"). Update and Range then run on every kind with no error, and the
-- cooldown widget still gets the values (or the duration object) untouched.
do
	local function boom() error("operated on a secret value", 2) end
	local SECRET = setmetatable({}, { __lt = boom, __le = boom, __eq = boom, __add = boom, __sub = boom, __concat = boom, __len = boom, __unm = boom })
	local DURATION = { duration = SECRET }
	local function all() return SECRET, SECRET, SECRET, SECRET end
	ns.Slot.Secret = function(...) for i = 1, select("#", ...) do if rawequal(select(i, ...), SECRET) then return true end end return false end
	ns.Slot.SetCooldown = function(cd, start, duration) if not (ns.Slot.Secret(start, duration)) then cd.cd = { start, duration } end end
	local saved = { C_Spell = C_Spell, C_Item = C_Item, C_Container = C_Container, C_ActionBar = C_ActionBar, GetActionInfo = GetActionInfo, GetMacroSpell = GetMacroSpell, UnitExists = UnitExists }
	C_Spell = {
		GetSpellName = C_Spell.GetSpellName, GetSpellTexture = C_Spell.GetSpellTexture,
		GetSpellCooldown = function() return { startTime = SECRET, duration = SECRET, isActive = SECRET } end,
		IsSpellUsable = all, IsCurrentSpell = all, IsSpellInRange = all,
	}
	C_Item = { GetItemIconByID = C_Item.GetItemIconByID, GetItemCount = all, IsItemInRange = all }
	C_Container = { GetItemCooldown = all }
	C_ActionBar = { GetActionTexture = function() return "act" end, GetActionCooldown = all, IsUsableAction = all, IsCurrentAction = all, GetActionCount = all, IsActionInRange = all }
	GetActionInfo, GetMacroSpell, UnitExists = all, all, function() return true end
	local kinds = { REND_1, POTION, MINE, { kind = "action", id = 157 } }
	for _, button in ipairs({ S.Make("ForeverywhereTouchQuick9", nil), b }) do
		for _, entry in ipairs(kinds) do
			button.fgEntry = entry
			local ok, err = pcall(function() S.Update(button) S.Range(button) end)
			assert(ok, entry.kind .. ": " .. tostring(err))
		end
	end
	-- The client's SetCooldown refuses secrets from addon code: a secret start or duration never reaches it.
	b.fgCooldown.cd = { "kept" }
	for _, entry in ipairs({ REND_1, POTION, { kind = "action", id = 157 } }) do
		b.fgEntry = entry S.Update(b)
		assert(b.fgCooldown.cd[1] == "kept", entry.kind .. ": no SetCooldown with secret values")
	end
	-- The duration API (as Blizzard's buttons and Controller Tweaks): its object, cleared when it returns nothing.
	C_Spell.GetSpellCooldownDuration = function() return DURATION end
	function b.fgCooldown:SetCooldownFromDurationObject(o) self.object = o end
	b.fgEntry = REND_1 S.Update(b)
	assert(b.fgCooldown.object == DURATION and b.fgCooldown.cd[1] == "kept", "spell: its duration object, SetCooldown untouched")
	C_Spell.GetSpellCooldownDuration = function() end
	local cleared
	function b.fgCooldown:Clear() cleared = true end
	b.fgCooldown.object = nil S.Update(b)
	assert(cleared and b.fgCooldown.object == nil and b.fgCooldown.cd[1] == "kept", "no duration object: cleared, never SetCooldown")
	-- Secret glow and cast events light nothing and raise nothing.
	assert(pcall(listened.SPELL_ACTIVATION_OVERLAY_GLOW_SHOW, SECRET), "secret glow event")
	assert(pcall(listened.UNIT_SPELLCAST_START, SECRET, nil, SECRET), "secret cast event")
	for k, v in pairs(saved) do _G[k] = v end
end

-- Macros with one name (issue #5): several named " ", two of them alike, and an ordinary one. The client keeps them by index.
do
	local account, char = {}, {}
	local function at(i) if type(i) == "number" then return (i > 120 and char or account)[i > 120 and i - 120 or i] end end
	GetNumMacros = function() return #account, #char end
	GetMacroInfo = function(i)
		local m = at(i)
		if type(i) == "string" then for _, list in ipairs({ account, char }) do for _, one in ipairs(list) do m = m or one.name == i and one end end end
		if m then return m.name, m.icon, m.body end
	end
	PickupMacro = function(i) cursor = { "macro", i } end
	GetCursorInfo = function() if cursor then return cursor[1], cursor[2] end end
	local function macro(name, body) return { name = name, body = body, icon = "icon " .. body } end
	local function changed() ns.Fire("UPDATE_MACROS") end
	-- What the client would run for a button's attribute.
	local function runs(button)
		local now = button.attrs.macro
		return button.attrs.type == "macro" and now and select(3, GetMacroInfo(now)) or nil
	end
	ns.Actions = nil
	assert(loadfile("app/src/main/assets/wow/addons/ForeverGo_Touch/Actions.lua"))("ForeverGo", ns)

	account = { macro(" ", "a"), macro(" ", "b"), macro(" ", "twin"), macro(" ", "twin"), macro("Plain", "p") }
	char = { macro(" ", "c") }
	changed()
	local buttons, saved, bodies = {}, {}, { "a", "b", "twin", "twin", "p", "c" }
	local list = ns.Actions.Macros()
	eq(#list, 6)
	ns.Wheel = { PageSet = function(page) return page end, Entry = function(set, i) return set == 1 and i <= 3 and saved[i] or nil end }
	ns.char = { quick = { n = 3 } }
	ns.Buttons = { QuickEntry = function(i) return saved[i + 3] end }
	-- Placed one by one, three on the wheel and three on quick buttons: only those placed so far are marked.
	for i, item in ipairs(list) do
		buttons[i] = S.Make("ForeverywhereTouchMacro" .. i, nil)
		saved[i] = S.FromBook(item)
		assert(S.Set(buttons[i], saved[i]))
		local placedNow = ns.Actions.Placed()
		for k, other in ipairs(list) do eq(not not placedNow[ns.Actions.EntryKey(other)], k <= i, i .. " placed, marker " .. k) end
		eq(saved[i].id, item.name, "the name stays the id")
	end
	local function check(want, why)
		for i, b in ipairs(buttons) do
			eq(runs(b), want[i] or nil, why .. ": " .. i)
			eq(b.icon.texture, want[i] and "icon " .. want[i] or nil, why .. ": icon " .. i)
		end
	end
	local function marked(why)
		local seen = ns.Actions.Placed()
		for i, item in ipairs(ns.Actions.Macros()) do eq(not not seen[item.key], item.icon ~= "icon new", why .. ": marker " .. i) end
	end
	check(bodies, "each runs its own")
	eq(buttons[5].attrs.macro, "Plain", "a unique name runs by name") eq(list[5].key, "macro:Plain")

	-- Others added: every index moves.
	table.insert(account, 1, macro("Aaa", "new")) table.insert(account, 2, macro(" ", "new"))
	changed() check(bodies, "added") marked("added")
	eq(buttons[1].attrs.macro, 3)
	-- Edited, one of the twins too: followed, and the new text saved.
	account[4].body, account[4].icon = "b2", "icon b2" changed()
	account[5].body, account[5].icon = "twin2", "icon twin2"
	local before = dirty
	changed()
	bodies = { "a", "b2", "twin2", "twin", "p", "c" }
	check(bodies, "edited") marked("edited") eq(saved[2].body, "b2") assert(dirty > before, "saved")
	-- An ordinary macro edited or not found by its body: still by name.
	account[7].body, account[7].icon = "p2", "icon p2" changed() bodies[5] = "p2" check(bodies, "ordinary, edited")

	-- In combat nothing is set; after it every button is right again.
	combat = true
	table.insert(account, 1, macro("Aab", "new")) changed()
	eq(buttons[1].attrs.macro, 3, "waits")
	combat = false
	for _, job in pairs(jobs) do job() end
	check(bodies, "after combat") eq(buttons[1].attrs.macro, 4)

	-- A login: entries as plain saved data, the lists empty at first, then account macros only, then all.
	local function login(step)
		for i, entry in ipairs(saved) do
			local out = {}
			for k, v in pairs(entry) do assert(type(v) ~= "table" and type(v) ~= "function", "plain") out[k] = v end
			saved[i] = out
		end
		S.buttons = {}
		assert(loadfile("app/src/main/assets/wow/addons/ForeverGo_Touch/Slotless.lua"))("ForeverGo", ns)
		S = ns.Slotless
		local a, c = account, char
		account, char = {}, {} changed()
		local data = {}
		for i, entry in ipairs(saved) do
			buttons[i] = S.Make("ForeverywhereTouchMacro" .. i, nil)
			assert(S.Set(buttons[i], entry))
			data[i] = entry.index
		end
		account = a changed()
		eq(runs(buttons[6]), nil, "its list isn't there yet: nothing else runs")
		for i, entry in ipairs(saved) do eq(entry.index, data[i], "nothing overwritten") end
		char = c changed()
	end
	ForeverGoUI = ns
	login() check(bodies, "after a login") marked("after a login")

	-- One deleted: it runs nothing, the others go on; a new one on its old index isn't it, the same text again is.
	local gone = table.remove(account, 5) eq(gone.body, "b2") changed()
	bodies[2] = false check(bodies, "deleted") eq(buttons[2].attrs.type, "macro", "still there to lift or replace") eq(S.Key(saved[2]), nil)
	S.Pickup(saved[2]) eq(cursor, nil, "nothing to pick up")
	table.insert(account, 5, macro(" ", "new")) changed() check(bodies, "another in its place")
	account[5] = gone changed() bodies[2] = "b2" check(bodies, "back again")

	-- Down to one: the one left runs by name, the renamed one's button never turns into it.
	account, char = { macro(" ", "a"), macro(" ", "b2") }, {} changed()
	bodies = { "a", "b2", false, false, false, false } check(bodies, "two left")
	account = { macro(" ", "a"), macro("Bar", "b2") } changed()
	bodies[2] = false check(bodies, "renamed") eq(buttons[1].attrs.macro, " ", "unique again: by name")
	account[1].body, account[1].icon = "a2", "icon a2" changed() bodies[1] = "a2" check(bodies, "then edited")
	table.insert(account, 1, macro(" ", "new")) changed() check(bodies, "shared again")
	eq(buttons[1].attrs.macro, 2)
	-- Renamed with the first of the two: the one left moves to its index and isn't an edit of it.
	local first = S.MacroEntry(" ", 1)
	S.Set(buttons[3], first) eq(runs(buttons[3]), "new")
	account = { macro(" ", "a2"), macro("Bar", "new") } changed() eq(runs(buttons[3]), nil, "renamed away")

	-- An old entry, the name only: the first with that name, kept from then on. A unique one isn't touched.
	account = { macro(" ", "x"), macro(" ", "y"), macro("Plain", "p") } changed()
	local old, plain = { kind = "macro", id = " " }, { kind = "macro", id = "Plain" }
	S.Set(buttons[4], old) S.Set(buttons[5], plain)
	eq(runs(buttons[4]), "x") eq(old.body, "x") eq(old.index, 1) eq(plain.body, nil) eq(buttons[5].attrs.macro, "Plain")
	table.insert(account, 1, macro(" ", "w")) changed() eq(runs(buttons[4]), "x", "kept")

	-- Drops from Blizzard's window and slots take the index; a Go action is its name alone.
	cursor = { "macro", 3 } eq(S.FromCursor().body, "y") cursor = nil
	GetActionInfo = function() return "macro", 1 end eq(S.FromSlot(5).body, "w")
	account[1].name = "FG:Sit" changed() eq(S.MacroEntry("FG:Sit", 1).body, nil)
	S.Pickup(old) eq(cursor[2], 2, "picked up by index") cursor = nil
end

-- What a button held is gone: a tap says so once, in the game's red text, and changes nothing. What only can't be used now is
-- the game's to say.
do
	local FIELDS = { "C_SpellBook", "C_MountJournal", "C_Timer", "GetNumMacros", "GetMacroInfo", "PlayerHasToy", "GetTime" }
	local saved, timers, clock, reply = {}, {}, 100, nil
	for _, name in ipairs(FIELDS) do saved[name] = _G[name] end
	local spells, counts, worn, toys, list, collected = { [772] = true }, { [929] = 1 }, {}, {}, { "Mine", "FG:Sit" }, true
	GetTime = function() return clock end
	C_Timer = { After = function(wait, fn) assert(wait <= 0.1, "no noticeable delay") timers[#timers + 1] = fn end }
	C_SpellBook = { IsSpellKnownOrInSpellBook = function(id, bank) return not bank and spells[id] or false end }
	C_MountJournal = {
		GetMountFromSpell = function(id) return id == 18990 and 7 or nil end,
		GetMountInfoByID = function() return "Brown Kodo", 18990, 1, false, true, 1, false, false, nil, false, collected end,
	}
	local itemCount = C_Item.GetItemCount
	C_Item.GetItemCount, C_Item.IsEquippedItem = function(id) return counts[id] or 0 end, function(id) return worn[id] or false end
	PlayerHasToy = function(id) return toys[id] or false end
	GetNumMacros = function() return #list, 0 end
	GetMacroInfo = function(i) for n, name in ipairs(list) do if i == n or i == name then return name, "icon", "/sit" end end end

	-- One whole tap: the game's answer (reply) comes in the click. Returns the messages it brought.
	local function tap(button)
		errors, timers, clock = {}, {}, clock + 5
		button.scripts.PreClick(button, "LeftButton")
		if reply then ns.Fire(reply, "player") end
		button.scripts.PostClick(button, "LeftButton")
		for _, fn in ipairs(timers) do fn() end
		return table.concat(errors, "|")
	end
	local function copy(t) local out = {} for k, v in pairs(t) do out[k] = v end return out end
	local function same(a, was, what)
		for k, v in pairs(a) do eq(v, was[k], what .. " " .. tostring(k)) end
		for k in pairs(was) do assert(a[k] ~= nil, what .. " lost " .. tostring(k)) end
	end
	local SPELL, ITEM, MACRO = "You no longer have this spell", "You no longer have this item", "You no longer have this macro"
	local rend, max = { kind = "spell", id = 772, name = "Rend" }, { kind = "spell", id = 772, name = "Rend", max = true }
	local potion, mine, go = { kind = "item", id = 929 }, { kind = "macro", id = "Mine" }, { kind = "macro", id = "FG:Sit" }
	local kodo = { kind = "spell", id = 18990, name = "Brown Kodo" }
	local cases = { { rend, SPELL }, { max, SPELL }, { potion, ITEM }, { mine, MACRO }, { go, MACRO }, { kodo, "You no longer have this mount" } }
	ns.Fire("UPDATE_MACROS")
	for _, case in ipairs(cases) do
		S.Set(b, case[1]) eq(tap(b), "", "still there")
		usable, noMana, inRange = false, true, false eq(tap(b), "", "only unusable now") usable, noMana, inRange = true, false, true
	end
	spells, counts, list, collected = {}, {}, {}, false
	ns.Fire("UPDATE_MACROS") ns.Fire("SPELLS_CHANGED")
	for _, case in ipairs(cases) do
		local entry, text = case[1], case[2]
		S.Set(b, entry)
		local attrs, data, before = copy(b.attrs), copy(entry), dirty
		eq(tap(b), text, "once") eq(tap(b), text, "each tap")
		combat = true eq(tap(b), text, "in combat") combat = false
		-- The game spoke itself, or cast it after all.
		reply = "UI_ERROR_MESSAGE" eq(tap(b), "", "the game's own message only") reply = "UNIT_SPELLCAST_SENT" eq(tap(b), "", "it was cast") reply = nil
		same(b.attrs, attrs, "attribute") same(entry, data, "entry") eq(dirty, before, "nothing saved") eq(S.Get(b), entry) eq(b.shown, true)
		-- Edit Mode clears "type": the tap ran nothing.
		b.attrs.type = nil eq(tap(b), "", "Edit Mode") b.attrs.type = attrs.type
	end
	S.Set(b, potion)
	worn[929] = true eq(tap(b), "", "equipped") worn[929] = nil
	toys[929] = true eq(tap(b), "", "a toy") toys[929] = nil
	cursor = { "item", 930 } eq(tap(b), "", "a tap that drops something") eq(stored.id, 930) cursor = nil
	S.Clear(b) eq(tap(b), "", "an empty button")
	S.Set(b, { kind = "action", id = 157 }) eq(tap(b), "", "the game's own slot")
	C_SpellBook = nil ns.Fire("SPELLS_CHANGED") S.Set(b, rend) eq(tap(b), "", "a client that can't tell")
	C_Item.GetItemCount, C_Item.IsEquippedItem = itemCount, nil
	for _, name in ipairs(FIELDS) do _G[name] = saved[name] end
end
-- Pictures between the game's events: on the next frame after one, on the next poll for a button that was hidden then, and once a second.
do
	local poller
	for _, f in ipairs(made) do if f.kind == "Frame" and f.scripts.OnUpdate then poller = f end end
	local look, texture = "stance", C_Spell.GetSpellTexture
	C_Spell.GetSpellTexture = function() return look end
	local function pass(dt) poller.scripts.OnUpdate(poller, dt) end
	S.buttons = { b }
	S.Set(b, REND_1) pass(1) eq(b.icon.texture, "stance")
	look = "wolf" ns.Fire("UPDATE_SHAPESHIFT_FORM") pass(0.01) eq(b.icon.texture, "wolf", "a form, on the next frame")
	look, b.shown = "stance", false ns.Fire("SPELL_UPDATE_USABLE") pass(0.01) eq(b.icon.texture, "wolf", "hidden")
	b.shown = true pass(0.2) eq(b.icon.texture, "stance", "shown again")
	look = "quiet" pass(0.2) eq(b.icon.texture, "stance", "no event") pass(0.9) eq(b.icon.texture, "quiet", "within a second")
	C_Spell.GetSpellTexture = texture
end
print("slotless_spec ok")

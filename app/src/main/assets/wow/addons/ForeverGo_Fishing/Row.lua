local ns = ForeverGoUI
if not (ns and ns.app and ns.app.fishing) then return end
-- The fishing screen's own small buttons, one row over the stick: the switch (Gear.lua), the lure (Lure.lua), the
-- food (Food.lua, only when there was some as the mode opened) and throw again (Again.lua).
-- They stand in line with the stances and custom buttons, which start right of them (ForeverGo_Touch/Fishing.lua rows). Only upright, never
-- movable, nothing about their place is saved. In a fight they stay as they are; the way back to landscape hides them at once.
-- WIDEST: dp from the row to the spell's name, which hangs under the cast bar.
local FISHING, WIDEST = 7620, 32
local FOOD = 3
local U, Slot = ns.FISHING_DP, ns.Slot

local root = CreateFrame("Frame", "ForeverGoFishingRow", UIParent, "SecureHandlerBaseTemplate")
root:SetAllPoints(UIParent)
-- Under every window of the game.
root:SetFrameStrata("LOW")
root:Hide()
local Row = { root = root, buttons = {} }
ns.FishRow = Row

-- As large as the custom buttons beside them.
local function size() return math.min(ns.Buttons.QuickGrid().slot, WIDEST) end
-- dp the row takes from the others', with the space to them.
function ns.FishingRowWidth() return (ns.FishRow.food and 4 or 3) * (size() + U.gap) + U.gap end

-- As in Spellbook.lua: the client reports one of these locales.
local STRINGS = {
	enUS = { equipAsk = "Equip fishing pole?", equip = "Equip", later = "Not now", backAsk = "Back to your weapons?", back = "Switch", keep = "Keep pole",
		noPole = "No fishing pole", full = "Bags are full", noWeapons = "No weapons to switch to", noLure = "No lures", counts = "%d caught · %d got away",
		gearAsk = "Back to your gear?", noFood = "No fishing food", lureOff = "Lure is off", title = "Fishing", quiet = "Quieter music, clearer splash", quietNote = "Only in fishing mode", thisTime = "This time",
		casts = "Casts", caught = "Caught", away = "Got away", time = "Time", minutes = "%d min", nothing = "Nothing caught yet" },
	deDE = { equipAsk = "Angel anlegen?", equip = "Anlegen", later = "Nicht jetzt", backAsk = "Zurück zu deinen Waffen?", back = "Wechseln", keep = "Angel behalten",
		noPole = "Keine Angel", full = "Taschen sind voll", noWeapons = "Keine Waffen zum Wechseln", noLure = "Keine Köder", counts = "%d gefangen · %d entwischt",
		gearAsk = "Zurück zu deiner Ausrüstung?", noFood = "Kein Angelessen", lureOff = "Köder ist ab", title = "Angeln", quiet = "Leisere Musik, klareres Platschen", quietNote = "Nur im Angelmodus", thisTime = "Dieses Mal",
		casts = "Würfe", caught = "Gefangen", away = "Entwischt", time = "Zeit", minutes = "%d Min.", nothing = "Noch nichts gefangen" },
	frFR = { equipAsk = "Équiper la canne à pêche ?", equip = "Équiper", later = "Pas maintenant", backAsk = "Reprendre vos armes ?", back = "Changer", keep = "Garder la canne",
		noPole = "Pas de canne à pêche", full = "Les sacs sont pleins", noWeapons = "Aucune arme à reprendre", noLure = "Pas d'appât", counts = "%d pris · %d échappés",
		gearAsk = "Reprendre votre équipement ?", noFood = "Pas de plat de pêche", lureOff = "L'appât n'agit plus", title = "Pêche", quiet = "Musique plus basse, plouf plus net", quietNote = "Seulement en mode pêche", thisTime = "Cette fois",
		casts = "Lancers", caught = "Pris", away = "Échappés", time = "Durée", minutes = "%d min", nothing = "Rien de pris" },
	esES = { equipAsk = "¿Equipar la caña de pescar?", equip = "Equipar", later = "Ahora no", backAsk = "¿Volver a tus armas?", back = "Cambiar", keep = "Seguir con la caña",
		noPole = "No hay caña de pescar", full = "Las bolsas están llenas", noWeapons = "No hay armas que recuperar", noLure = "No hay cebos", counts = "%d capturados · %d escapados",
		gearAsk = "¿Volver a tu equipo?", noFood = "No hay comida de pesca", lureOff = "El cebo se acabó", title = "Pesca", quiet = "Música más baja, chapoteo más claro", quietNote = "Solo en el modo de pesca", thisTime = "Esta vez",
		casts = "Lanzamientos", caught = "Capturados", away = "Escapados", time = "Tiempo", minutes = "%d min", nothing = "Nada capturado aún" },
	itIT = { equipAsk = "Equipaggiare la canna da pesca?", equip = "Equipaggia", later = "Non ora", backAsk = "Tornare alle tue armi?", back = "Cambia", keep = "Tieni la canna",
		noPole = "Nessuna canna da pesca", full = "Le borse sono piene", noWeapons = "Nessuna arma da riprendere", noLure = "Nessuna esca", counts = "%d presi · %d scappati",
		gearAsk = "Tornare al tuo equipaggiamento?", noFood = "Nessun cibo da pesca", lureOff = "L'esca è finita", title = "Pesca", quiet = "Musica più bassa, tonfo più chiaro", quietNote = "Solo in modalità pesca", thisTime = "Questa volta",
		casts = "Lanci", caught = "Presi", away = "Scappati", time = "Tempo", minutes = "%d min", nothing = "Ancora niente" },
	ptBR = { equipAsk = "Equipar a vara de pesca?", equip = "Equipar", later = "Agora não", backAsk = "Voltar às suas armas?", back = "Trocar", keep = "Manter a vara",
		noPole = "Sem vara de pesca", full = "As bolsas estão cheias", noWeapons = "Nenhuma arma para trocar", noLure = "Sem iscas", counts = "%d pescados · %d escaparam",
		gearAsk = "Voltar ao seu equipamento?", noFood = "Sem comida de pesca", lureOff = "A isca acabou", title = "Pesca", quiet = "Música mais baixa, respingo mais claro", quietNote = "Só no modo de pesca", thisTime = "Desta vez",
		casts = "Arremessos", caught = "Pescados", away = "Escaparam", time = "Tempo", minutes = "%d min", nothing = "Nada pescado ainda" },
	ruRU = { equipAsk = "Взять удочку?", equip = "Взять", later = "Не сейчас", backAsk = "Вернуть оружие?", back = "Сменить", keep = "Оставить удочку",
		noPole = "Нет удочки", full = "Сумки заполнены", noWeapons = "Нет оружия для смены", noLure = "Нет наживки", counts = "поймано %d · сорвалось %d",
		gearAsk = "Вернуть снаряжение?", noFood = "Нет еды для рыбалки", lureOff = "Наживка кончилась", title = "Рыбная ловля", quiet = "Музыка тише, всплеск яснее", quietNote = "Только в режиме рыбалки", thisTime = "В этот раз",
		casts = "Забросы", caught = "Поймано", away = "Сорвалось", time = "Время", minutes = "%d мин", nothing = "Пока ничего" },
	koKR = { equipAsk = "낚싯대를 착용할까요?", equip = "착용", later = "나중에", backAsk = "무기로 다시 바꿀까요?", back = "바꾸기", keep = "낚싯대 유지",
		noPole = "낚싯대가 없습니다", full = "가방이 가득 찼습니다", noWeapons = "바꿀 무기가 없습니다", noLure = "미끼가 없습니다", counts = "잡음 %d · 놓침 %d",
		gearAsk = "원래 장비로 바꿀까요?", noFood = "낚시 음식이 없습니다", lureOff = "미끼 효과가 끝났습니다", title = "낚시", quiet = "음악은 작게, 물소리는 또렷하게", quietNote = "낚시 모드에서만", thisTime = "이번",
		casts = "던진 횟수", caught = "잡음", away = "놓침", time = "시간", minutes = "%d분", nothing = "아직 잡은 것이 없습니다" },
	zhCN = { equipAsk = "装备鱼竿？", equip = "装备", later = "暂不", backAsk = "换回武器？", back = "更换", keep = "保留鱼竿",
		noPole = "没有鱼竿", full = "背包已满", noWeapons = "没有可换回的武器", noLure = "没有鱼饵", counts = "钓到 %d · 逃脱 %d",
		gearAsk = "换回装备？", noFood = "没有钓鱼食物", lureOff = "鱼饵已失效", title = "钓鱼", quiet = "音乐更轻，水花声更清楚", quietNote = "仅在钓鱼模式中", thisTime = "本次",
		casts = "抛竿", caught = "钓到", away = "逃脱", time = "时间", minutes = "%d 分钟", nothing = "还没有钓到" },
	zhTW = { equipAsk = "裝備魚竿？", equip = "裝備", later = "暫不", backAsk = "換回武器？", back = "更換", keep = "保留魚竿",
		noPole = "沒有魚竿", full = "背包已滿", noWeapons = "沒有可換回的武器", noLure = "沒有魚餌", counts = "釣到 %d · 逃脫 %d",
		gearAsk = "換回裝備？", noFood = "沒有釣魚食物", lureOff = "魚餌已失效", title = "釣魚", quiet = "音樂更輕，水花聲更清楚", quietNote = "僅在釣魚模式中", thisTime = "本次",
		casts = "拋竿", caught = "釣到", away = "逃脫", time = "時間", minutes = "%d 分鐘", nothing = "還沒有釣到" },
}
local ALIASES = { enGB = "enUS", esMX = "esES" }
local code = GetLocale and GetLocale() or "enUS"
Row.STRINGS, Row.T = STRINGS, STRINGS[ALIASES[code] or code] or STRINGS.enUS

-- Fishing lines are private: only in the saved copy of the log. Items by their number.
function Row.Log(text) if ns.debugOn then ns.Debug("fishing", text, "I", true) end end
function Row.Refuse(text, why)
	Row.Log("refused: " .. why)
	UIErrorsFrame:AddMessage(text, 1, 0.1, 0.1)
end
-- A short notice on the same line, in the game's yellow.
function Row.Notice(text)
	Row.Log("notice: " .. text)
	UIErrorsFrame:AddMessage(text, 1, 0.82, 0)
end

-- By name, which casts the highest rank the player has; nil without the profession.
function Row.Spell() return GetProfessions and select(4, GetProfessions()) and C_Spell.GetSpellName(FISHING) or nil end

-- Button i of the row, acting once, on the release.
function Row.Button(name, i)
	local button = CreateFrame("Button", name, root, "SecureActionButtonTemplate")
	button.icon = Slot.Skin(button).icon
	ns.Slotless.Release(button)
	Row.buttons[i] = button

	return button
end

local function sync()
	local slot = size()
	for i, button in pairs(Row.buttons) do
		local at = i > FOOD and not Row.food and i - 1 or i
		if i == FOOD then button:SetShown(Row.food) end
		button:SetSize(ns.Dp(slot), ns.Dp(slot))
		Slot.Size(button, ns.Dp(slot))
		button:ClearAllPoints()
		button:SetPoint("BOTTOMLEFT", UIParent, "BOTTOMLEFT", ns.Dp(U.latch + (at - 1) * (slot + U.gap)), ns.Dp(U.row))
	end
	root:SetShown(ns.Fishing() and ns.Session())
end
for _, event in ipairs({ "FWT_READY", "FWT_SCREEN", "FWT_ENABLED", "FWT_QUICK", "PLAYER_ENTERING_WORLD" }) do
	ns.Listen(event, function() ns.AfterCombat("fishing:row", sync) end)
end
-- Behind an open window as faint as the rest of the HUD (Windows.lua).
ns.Listen("FWT_SHEET", function(open)
	local alpha = open and ns.SHEET_ALPHA or 1
	root:SetAlpha(alpha)
	ns.FishRow.Info:SetAlpha(alpha)
end)
-- The app's key for a new shape of the screen, before what Fishing.lua does with it.
SecureHandlerWrapScript(_G.ForeverGoFishingSwap, "OnClick", root, [[
	if button == "FISH_OFF" then control:Hide() end
	local box = control:GetFrameRef("box")
	if box and box:GetAttribute("kind") ~= (button == "FISH_ON" and "enter" or "leave") then box:Hide() end
]])

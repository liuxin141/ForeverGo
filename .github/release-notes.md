Beta 6 adds two new ways to play, a fishing mode and a Virtual pad, and gives you more say over what is on your screen. ForeverGo plays World of Warcraft: Forever with touch controls on Android.

Both new modes are off until you switch them on in **Settings → Controls → Extra modes**. Start the game again after that.

## New: Fishing mode

Hold your phone upright and fish with one hand. Tap **Fishing mode** in the **Quick Menu** or in the gear's menu to go in and out.

- **Fishing** is on the main button. More buttons put on a lure, eat fishing food, throw the line again, and switch between your weapons and your fishing gear.
- Your phone vibrates on a bite. You can turn that off.
- The **Fishing** page in the ForeverGo settings shows what you caught. There you can also choose quieter music and a clearer splash.

When you switch the mode on, the app tells you that it may break Blizzard's terms. We are not sure. You use it at your own risk.

## New: Virtual pad

The game is in the upper part of the screen, with an on-screen controller below it. Choose **Virtual pad** under **Play with**. Its settings page lets you change the layout, the size of the buttons and sticks, and the camera speed. [lucasvllima](https://github.com/lucasvllima) made this in [#56](https://github.com/racha/ForeverGo/pull/56).

## New: your boxes, your places

- The **Quest box** can be moved in **Edit Mode**.
- Party, raid and quests can have a box each. Turn off **Group party, raid and quests in one box** on the **Windows/HUD** page of the ForeverGo settings.

## Ghost Wolf

A tap on Ghost Wolf, or on another spell that a talent changes, could do nothing ([#54](https://github.com/racha/ForeverGo/issues/54)). The button now casts the spell the talent gives you, and it follows a spell to its new rank. If a spell still does nothing, tell us in [#54](https://github.com/racha/ForeverGo/issues/54).

If you no longer have the spell, item or macro on a button, a red message says so.

## New: totem bar for shamans

Your totems have their own bar next to the Wheel or the Grid. Hold a totem to choose another one. You can move or hide the bar in **Edit Mode**.

## Also new

- **Folding phones:** the game's screen follows when you fold or unfold the phone while you play, on Android 11 or later. Buttons stay on the screen, also in a fight. [lucasvllima](https://github.com/lucasvllima) made this in [#51](https://github.com/racha/ForeverGo/pull/51).
- **Less work for your phone:** the app draws and wakes up less often while you play and while it is in the background. [lucasvllima](https://github.com/lucasvllima) made this in [#53](https://github.com/racha/ForeverGo/pull/53).
- The trinkets you wear can go on a button.
- Hold an entry in the gear's menu, then drag it, to put the menu in your order.
- **Addons:** each addon shows its own update. A star puts an addon first in the list, and discontinued addons are marked. **Settings → Game → Auto-update addons** updates them when you open the app. It is off until you turn it on.
- **Adreno 850:** two more Turnip drivers to download. They are not tested yet.
- **Adreno 845:** **Automatic** now uses your phone's own driver, and there is a Turnip driver to download. The download is not tested yet.

## Fixes

- The black cover at the edge of the picture is gone.
- With LSFG frame generation, moving objects smear less.
- Window pictures no longer take up more and more memory.
- Windows settings that were damaged, for example when the phone lost power, are repaired when the game starts.
- Wine programs left behind after you swipe the app away are ended.
- The Battle.net sign-in tells you to open the Battle.net app first, and what to do if you are sent back.
- **Mouse:** turning the camera no longer stops at the edge of the screen, and a click reaches the app's own buttons.
- **Keyboard:** Caps Lock and Num Lock stay on, the number pad types digits, and pasting text no longer freezes the app.
- **Controller:** it is found again after a late reconnect, a lost connection no longer crashes the game, and a stick used as keys no longer flickers at the edge.
- If you change the mode during a loading screen, the last one you chose counts.
- Debug Log optimisation.

These fixes are for phones and devices we haven't tried ourselves. Tell us if they help:

- Android 17 phones with newer ARMv9 chips, where the game could crash at the start.
- Some Samsung and Xiaomi phones, where the game couldn't look up server names.
- Pixel 10 and 11, where touch controls could miss what the game told them.
- Retroid Pocket 6 and AYN Thor, where **Cool down when hot** had no effect.
- Handhelds whose built-in controller counted twice.
- Phones that hide a USB drive until ForeverGo restarts. The app now tells you and offers the restart.

Everything in the last update is in the [Beta 5.5 release notes](https://github.com/racha/ForeverGo/releases/tag/v0.0.1-beta.5.5%2B505).

## Good to know

ForeverGo now uses **Ctrl+Shift+F5** and **Ctrl+Shift+F9** in the game, and **Ctrl+Shift+F6** to **F8** with Fishing mode on. If you put something of your own on these keys, choose other ones.

## Known problems

- **Pixel 10 and 11:** support is still experimental, and the game may not start.
- **Phones with 8 GB of memory or less:** if textures look worse or the game won't start, set **Settings → Graphics → Driver → Fine tuning → Video memory limit** to 4 GB and tell us.
- **Legacy frame generation** may not work on Mali, Xclipse and PowerVR, and it can add no frames on some phones, such as the Galaxy S26 Ultra. If you see no extra frames with it, use **Native (renderer)**.
- With frame generation at 2× or more on the **Legacy** backend, the FPS limit, **Save when idle** and **Cool down when hot** have no effect.
- With frame generation at 2× and a low FPS limit, such as 20 FPS, movement can look uneven.

If the game crashes or looks wrong after you change a graphics setting, use **Settings → Graphics → Driver → Reset all**.

## Thanks

To lucasvllima for three pull requests, and to the projects these changes came from:

- [GameNative](https://github.com/utkarshdalal/GameNative) (GPL-3.0)
  - utkarshdalal: Android 17 ([#2520](https://github.com/utkarshdalal/GameNative/pull/2520), [#2562](https://github.com/utkarshdalal/GameNative/pull/2562)), name lookups ([#2228](https://github.com/utkarshdalal/GameNative/pull/2228), [lsfg-vk-android #9](https://github.com/GameNative/lsfg-vk-android/pull/9)), Pixel 10 and 11 ([#2686](https://github.com/utkarshdalal/GameNative/pull/2686)), heat ([#2434](https://github.com/utkarshdalal/GameNative/pull/2434)), handheld controllers ([#2212](https://github.com/utkarshdalal/GameNative/pull/2212)), pasting ([#2331](https://github.com/utkarshdalal/GameNative/pull/2331))
  - butilly: controller ([#2508](https://github.com/utkarshdalal/GameNative/pull/2508), [#2175](https://github.com/utkarshdalal/GameNative/pull/2175), [#2162](https://github.com/utkarshdalal/GameNative/pull/2162))
  - kudyk: sticks as keys ([#2272](https://github.com/utkarshdalal/GameNative/pull/2272))
  - tapionallanaire: mouse buttons ([#2110](https://github.com/utkarshdalal/GameNative/pull/2110))
  - moi952: end of an earlier game ([#1997](https://github.com/utkarshdalal/GameNative/pull/1997))
  - Lisallaroundus: USB drives ([#2527](https://github.com/utkarshdalal/GameNative/pull/2527))
- [We Have Phones](https://github.com/ashmerra/wehavephones) by ashmerra (MIT): the ideas for the totem bar, trinkets on buttons and the mouse camera, and fixes for the keyboard (by 0xBADBAC0N), leftover Wine programs and window pictures (one by Danysh S)
- DroidDeck (GPL-3.0): the LSFG fix, and the Windows repair by MaxsTechReview
- [wow-forever-android](https://github.com/jaredgei/wow-forever-android) by jaredgei (GPL-3.0): the Turnip drivers for Adreno 845 and 850
- [Banners-Turnip](https://github.com/The412Banner/Banners-Turnip) by The412Banner (GPL-3.0): a Turnip driver for Adreno 850, and the changes in jaredgei's
- [gi4c0's wow-forever-android](https://github.com/gi4c0/wow-forever-android) (GPL-3.0): Caps Lock and Num Lock

## Files

- `ForeverGo-v0.0.1-beta.6+600.apk`: the app. Check it against `ForeverGo-v0.0.1-beta.6+600.apk.sha256`.
- `ForeverGo-addon-v0.0.1-beta.6+600.zip`: the touch UI addon on its own. The app installs it for you; you only need this to install it by hand.
- `WoW-Foreverywhere.apk`: the same APK under the name beta 1's updater looks for. You don't need to download it.

You can check these files with GitHub's attestation: [how to check a download](https://github.com/racha/ForeverGo#check-where-a-download-came-from).

## Update

Close the game, then open **Settings → App** and tap **Update app**. It installs over the top; your sign-in, settings and addons stay.

New install: [racha.github.io/ForeverGo](https://racha.github.io/ForeverGo). ForeverGo Dev test builds install separately, so you can keep or remove them.

Tell us how it runs in the [ForeverGo Discord](https://discord.gg/CZVhmYg8qa). Include your phone model, GPU and Android version. For confirmed bugs, open a [GitHub issue](https://github.com/racha/ForeverGo/issues).

ForeverGo is not affiliated with or endorsed by Blizzard Entertainment.

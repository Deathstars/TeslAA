# Model Y test sheet

[Overview](../README.md) · [Implementation plan](implementation-plan.md)

**Version 0.1.20 needs a parked test.** Use this sheet while safely parked. Run each column with only that phone's hotspot active, then test switching with both phones present. Mark each result Pass, Fail or Skipped. Record the first failed step and a short error message. Keep names, addresses, hotspot passwords, pairing codes and destinations out of the sheet.

| Record before testing | OnePlus | Samsung Galaxy |
| --- | --- | --- |
| Android version and manufacturer software build | — | — |
| Phone Settings language and exact hotspot switch label | — | — |
| Android Auto version and menu language | — | — |
| Receiver name and version | — | — |
| Tesla software version and test date | — | — |
| Connection method, Wi-Fi band, VPN already in use | — | — |

## First session with TeslAA

1. On the unlocked phone, complete Android Auto setup. Under **About**, expand **Version** and tap **Version and permission info** ten times, then confirm developer mode. Under **Previously connected cars**, check **Add new cars to Android Auto**. In the three-dot menu, choose **Start head unit server**. Check its notification. [Google's setup guide](https://developer.android.com/training/cars/testing)
2. **Optional for development only.** For a developer baseline, connect the phone to the PC with USB debugging authorized. With one USB device selected and the ports free, run these commands in PowerShell. An unrelated existing port forward must be left alone.

```powershell
adb devices
adb forward --list
adb forward --no-rebind tcp:5277 tcp:5277
```

   Only after the forward succeeds, run the emulator. Finish setup on the phone and check the desktop display. Exit the emulator before trying another receiver.

```powershell
try {
    & "$env:LOCALAPPDATA\Android\Sdk\extras\google\auto\desktop-head-unit.exe"
} finally {
    adb forward --remove tcp:5277
}
```

   Disconnect USB. Debugging and a PC are only for this [desktop test](https://developer.android.com/training/cars/testing/dhu). If it fails, check the cable, Android Auto notification, phone prompts and whether another receiver is already connected.

3. Enable normal internet sharing on the phone. On OnePlus search Settings for [Personal hotspot](https://community.oneplus.com/thread/1606664672046481415) and check idle shutdown and battery saver. On Samsung look under [Connections → Mobile Hotspot and Tethering](https://www.samsung.com/us/support/answer/ANS10002546/) and check timeout and band. Try 5 GHz where supported, then 2.4 GHz if necessary. Verify the actual menu labels. Keep device security settings intact if [Samsung Auto Blocker](https://www.samsung.com/ca/support/mobile-devices/protect-your-samsung-galaxy-with-auto-blocker/) limits installation.
4. Tap **Permissions → Test Tesla address** in TeslAA. Load the exact address shown by the phone on the parked Tesla. Tap **Test touch** and expect **Touch reached the phone**. Compare with a laptop on the same hotspot if needed. Tap **Stop**. The browser test checks connectivity and return input only.
5. Tap **Start**. Accept the receiver notice if you agree. Keep Bluetooth connected and wait at least a minute without opening the bookmark. Check that projection stays idle. With assistance enabled, unlock the phone when opening the bookmark. Otherwise start the developer server manually. Pair the first time the browser opens the bookmark. Try a live Maps screen on the laptop, disconnect it using **Permissions → Disconnect browser**, then repeat in the car. Check moving video and center and corner taps. Verify the audio source is the same phone.
6. Stop the session. Stop a manually started server through the Android Auto menu. Turn off the hotspot manually when finished.

## Record the first trial

| Test | OnePlus | Samsung Galaxy |
| --- | --- | --- |
| Desktop Head Unit displays Android Auto and accepts a tap | — | — |
| Laptop opens phone page and returns a test tap | — | — |
| Start waits for a paired browser. A health check and a wrong PIN leave projection idle. Change DPI while waiting and verify that the first projection uses the new size | — | — |
| Tap Stop before opening the bookmark. A later browser request cannot start Android Auto | — | — |
| Tesla opens the page and pairs with phone approval | — | — |
| Tesla plays live video and registers center and corner taps | — | — |
| At 480p and 720p, tap near the top right of the picture. Verify Android Auto receives the tap and there is no Controls button | — | — |
| Open the gear. A new installation shows 720p and 140 DPI · Smallest. An upgrade keeps an explicitly saved 480p choice and saved DPI. Labels are readable and corner taps align with the map | — | — |
| From 140 DPI · Smallest, select 220 DPI · Larger and tap Set during projection. Check that the button shows the saved size. The bookmark stays visible, the browser reconnects without a PIN, controls grow and taps stay aligned | — | — |
| In Settings, change Resolution from 720p to 480p and back while parked. Check the four corners and center. The compact layout option appears only at 720p when supported by the window shape | — | — |
| Reopen the app and check the saved resolution and DPI. Cancel a change and confirm the current projection continues | — | — |
| Change size with the server off and verify that it waits for Start. Stop during a restart and check that it stays stopped | — | — |
| Pan, zoom and navigation respond promptly without pauses or audio skips | — | — |
| Browser opens projection without a PIN on the next drive, even after switching to the other paired phone and back | — | — |
| Forget paired browsers on this phone restores its PIN prompt without affecting the other phone | — | — |
| Bookmark stays visible on the phone before and after pairing, throughout projection and during retries, and disappears on Stop | — | — |
| Saved address works after two hotspot restarts | — | — |
| Same-phone receiver displays live Android Auto on laptop without USB | — | — |
| Tesla shows live Android Auto and a tap opens Maps | — | — |
| Map drags correctly after browser resize, with no offset | — | — |
| Navigation is audible, music ducks and resumes after a call | — | — |
| Stop closes the stream, disallows further input and releases the receiver | — | — |
| First failed step and error, if any | — | — |

**Interpret results independently.** If the laptop works but the Tesla cannot load the page, investigate the address and browser. If the page loads but video fails, check the selected network path and H.264 playback. If the touch test works but real Android Auto fails, check the receiver and first-use prompts. If only sound fails, verify that the Bluetooth source is the same phone as the hotspot.

## Battery optimization

While parked, record the original battery setting on each phone. Restore it after any temporary changes.

| Test | OnePlus | Samsung Galaxy |
| --- | --- | --- |
| Open Permissions → Battery optimization. Record the colored status and compare with Android’s app settings | — | — |
| With Optimized or Restricted, enable Bluetooth auto-start or update an already linked phone and open TeslAA while idle. Dismiss the advice. Reopen the app and confirm it does not repeat | — | — |
| Tap Open battery settings. Check the app’s battery page or App info fallback. Return and check that TeslAA reads the current setting | — | — |
| Verify that dismissing the advice leaves manual Start and the saved Bluetooth link available. Check whether the server starts after the phone has been idle | — | — |
| If available, try Unrestricted and repeat the idle test. Record any separate manufacturer limits. Unlock the phone for hotspot assistance | — | — |

## Automatic hotspot

Start with Bluetooth auto-start linked to the car and the hotspot off. Test only while parked. Use a password-protected hotspot and check the actual switch in phone Settings after each step. Record any unlock request, unsupported label or manufacturer confirmation.

| Test | OnePlus | Samsung Galaxy |
| --- | --- | --- |
| Reopen the gear. Automatic hotspot starts off on a fresh install. Upgrades keep the saved choice for the linked car. Cancel the consent dialog and verify it stays off | — | — |
| Enable Automatic hotspot and approve Android Auto server assistance in Accessibility if needed. Reopen TeslAA and confirm the hotspot setting is saved independently of the head unit helper | — | — |
| Connect only earbuds or the phone key. The hotspot stays off. Connect the selected car for music or calls. Check that the hotspot starts, the Tesla joins and the bookmark works | — | — |
| Close the browser tab. The hotspot stays on. Disconnect both Bluetooth audio profiles and reconnect within 30 seconds. The hotspot stays on | — | — |
| Disconnect both profiles for 30 seconds. Only the hotspot TeslAA started turns off. Repeat with Do not disconnect automatically enabled and verify the web server stays active | — | — |
| Tap Stop on the phone while still connected. The app-started hotspot turns off. Reconnect for a fresh session | — | — |
| Connect with the hotspot already on. After disconnect and Stop, verify it stays on. Repeat after manually turning an app-started hotspot off and back on | — | — |
| Connect while locked. Unlock and check that the helper can proceed. Repeat during shutdown, first unlocking promptly, then waiting until manual help is needed | — | — |
| Disable Accessibility or test an unfamiliar menu. Check for a manual prompt with notifications allowed and confirm that unrelated switches and system dialogs stay untouched | — | — |
| Disable Automatic hotspot while it is in use. The hotspot keeps its current state. Repeat by disabling Bluetooth auto-start. Turn off the hotspot manually | — | — |

## Device acceptance tests

These targets still need measurement. Run the complete set on both phones with Automatic hotspot off to check manual control.

| Pass condition | OnePlus | Samsung Galaxy |
| --- | --- | --- |
| Three starts in a row. Live screen within 15 seconds once connected, paired and past setup | — | — |
| During a 30-minute parked session, phone lock and an incoming call do not leave a frozen screen or stuck touch | — | — |
| Approve Start server on car Bluetooth. Close the app, lock the phone and connect only the phone key or earbuds. The server stays off | — | — |
| Connect the selected Tesla for calls or music with the screen locked. Check for one TeslAA notification. Turn on the hotspot, then open the bookmark with the head unit server running | — | — |
| Press Stop. Stay connected and verify no restart. Disconnect, reconnect and confirm a new session. Repeat with Do not disconnect automatically enabled | — | — |
| Restart and unlock the phone. Confirm auto-start still works. Disable the switch, reconnect and verify the car pairing remains and the server stays off | — | — |
| With the selected car connected, close the tab for two minutes and reopen the bookmark. The server stays on and projection returns without another PIN | — | — |
| With car Bluetooth connected, interrupt the hotspot for a minute. Restore it and reopen the bookmark | — | — |
| Turn on Do not disconnect automatically during the countdown. Wait 40 seconds, confirm the bookmark still works, then tap Stop | — | — |
| Relaunch the app. Check the gear, saved switch and selected car. Start disconnected, then turn the switch off. A new 30-second countdown begins | — | — |
| With automatic stopping enabled, disconnect car Bluetooth and reconnect within 30 seconds. The countdown clears and the server stays on | — | — |
| With the tab open, disconnect the car from calls and audio for 30 seconds. The server stops even if earbuds remain connected | — | — |
| App and notification Stop both work. A second browser cannot watch or control the active session | — | — |
| Deny notification, Bluetooth or Accessibility separately. Manual steps remain available. Denied required LAN access gives a clear recovery action | — | — |
| Helper starts and stops only the server it owns. Pre-existing manual server stays running. Unknown language or locked screen prompts for help | — | — |
| Switch from this phone to the other with both present. Correct picture and audio, no data from the previous session | — | — |
| Owner completes an unaided start and stop after setup. No repeated address entry or unexplained permission prompts | — | — |

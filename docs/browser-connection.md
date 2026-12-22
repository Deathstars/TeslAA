# Model Y browser connection in TeslAA 0.1.19

Use the saved bookmark `http://169.254.77.1:8765/` on both phones. Keep the exact scheme and port. The phone shows the bookmark while the server is running, including during retries and after pairing. Check the status above the address to see when the server is ready.

## Pair once per phone

Tap **Start** or enable **Settings → Start server on car Bluetooth**. The automatic option watches the approved Tesla for a call or music connection and starts the web server. Turn on the hotspot yourself or return to the gear and enable [Automatic hotspot](../README.md#automatic-hotspot). Unlock the phone if prompted and check that the Tesla joins its Wi-Fi network. For Bluetooth starts, check that Android Auto’s developer head unit server is already on. Android Auto waits for a paired browser to request projection. When using the phone’s **Start** button with server assistance, leave the phone unlocked when opening the bookmark. Otherwise, start the developer head unit server manually before opening the bookmark. An unrecognized browser prompts the phone to display a one-time PIN. Enter it in the car and tap **Pair and open**. On the next drive the remembered browser opens automatically. Use the same browser profile and allow site cookies. The PIN from older builds never created a permanent pairing.

If the PIN expires, retry to get a fresh one. Five wrong attempts cause a one-minute pause. If the same browser asks again after every drive, check whether it retains cookies. After clearing site data, changing phones or revoking access, pair again. **Stop** closes access for this drive. **Permissions → Forget paired browsers** clears saved access for this phone.

## Closing and reopening a tab

TeslAA keeps the server running after you close the Tesla tab. Use the same bookmark to return. If the hotspot disconnects, reconnect the Tesla to that phone and reopen the bookmark. When you tap **Start** on each phone, allow **Nearby devices** and select the Tesla that handles calls and music. You can change that selection in **Permissions → Car Bluetooth**.

Open the gear at the bottom right and turn on **Do not disconnect automatically** to keep the session running even if Bluetooth disconnects. Each phone remembers this choice. It cancels the web server countdown. **Automatic hotspot** still turns off a hotspot TeslAA started after 30 seconds without the car’s Bluetooth connection. Reconnect the car and check Wi-Fi before reopening the bookmark. Tap **Stop** to end the drive.

With the switch off, a 30-second countdown starts when the selected Tesla is disconnected from both audio and calls. If it reconnects, the countdown stops. If auto-stop is off or Bluetooth status is unknown, use **Stop** on the phone. The browser test always ends manually.

## Test without Android Auto

1. Park the Tesla. Turn on your phone’s hotspot manually for this test. In [Controls → Wi-Fi](https://www.tesla.com/ownersmanual/modely/en_us/GUID-1FE9620C-3D7F-4FD3-BBD9-28DD342AC150.html), check for the green mark next to this phone’s private hotspot.
2. On the phone choose **Permissions → Test Tesla address**. Review the local VPN notice. Android can ask for VPN access. The app uses the VPN slot for one address and no remote gateway. Other VPNs can prevent a session.
3. Wait for the phone to finish checking the address. The bookmark stays visible even while the server is starting. In the car load the bookmark and tap **Test touch**. The phone should show **Touch reached the phone**. No pairing code or head unit server is needed for this test.
4. For a text-only connection check, open `http://169.254.77.1:8765/api/health`. A reachable server displays **Tesla Hub OK**. Return to the bookmark for touch testing.
5. Tap **Stop** to close the test before using **Start** for projection. Test one client per session. A prior touch can stay on screen until Stop.

## Troubleshooting

| Phone message | What to check |
| --- | --- |
| No server after Bluetooth connects | Confirm the selected Tesla is connected for calls or music. Check [Permissions → Battery optimization](../README.md#battery-optimization) for background restrictions. Try **Start** manually. |
| Turn on your hotspot | Open **Permissions → Hotspot settings**. The app waits for a confirmed hotspot, even if Wi-Fi is already on. |
| Hotspot needs help | Unlock the phone. Check **Settings → Automatic hotspot** and use **Open Accessibility settings** if offered. For a missing switch, confirmation prompt or unsupported phone menu, finish manually in **Permissions → Hotspot settings**. |
| Hotspot stayed on after Stop | If TeslAA started it, unlock the phone promptly. If the switch is still on, turn it off manually. The app leaves a hotspot you started or restarted yourself alone. |
| Another VPN is active | TeslAA leaves it in place. The Tesla address requires an available VPN slot. |
| No browser connection yet | The phone answered its own test. Check the connected Wi-Fi network in the car, reload the bookmark and check the full address. |
| Browser tried HTTPS | Enter the full HTTP address with port 8765. This session serves only HTTP. |
| Browser requested the page | The request reached TeslAA. Tap **Test touch** on the page. |
| Waiting for the Tesla browser | Open the saved bookmark. A health check or a page waiting for a PIN leaves Android Auto idle. |
| Browser paired | Keep the phone unlocked for server assistance. Leave the page open while it retries automatically. |
| Browser connected | One client has the current session. Use **Permissions → Disconnect browser** to let another browser connect. |
| Head unit server still active | Tap **Stop** again if the app offers cleanup, or check Android Auto’s three-dot menu manually. |

## Picture and touch

The regular bookmark has no Controls overlay. To open the player tray while parked, append `#player` to the bookmark address. Return to the regular bookmark to hide the tray.

Tap the gear on the phone. **Resolution** offers **720p (1280 × 720)** by default or **480p (800 × 480)**, both at 30 fps. An upgrade keeps your saved resolution. The compact media layout requires 720p. **Display size** changes the size of controls independently, starting at **140 DPI · Smallest** unless you already saved a different size. Tap **Set** to save the value. During projection this also restarts the session. The paired browser should reconnect. Reload the same bookmark if needed. Check touch accuracy in the center and corners. Try a map pan, a zoom and a route preview while parked. Check for stutter, delayed responses or audio interruptions. The browser uses shorter playback buffers for live video. Compare on the same phone with an actual Android Auto session before assuming any improvement.

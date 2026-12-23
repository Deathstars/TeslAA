# TeslAA

**Use Android Auto in your Tesla browser over your phone’s hotspot.** TeslAA runs the Android Auto receiver and web server on your phone. Open the local address in the car to see Android Auto and control it by touch. You can start the server manually or have it start when your phone connects to the car’s Bluetooth.

One Android app handles the connection. No cloud server, domain name or vehicle modification is required.

[**Download TeslAA 0.1.20 debug APK**](https://github.com/Deathstars/TeslAA/releases/download/v0.1.20/TeslAA-0.1.20-debug.apk) · [Installation](#installation) · [Release notes and checksums](https://github.com/Deathstars/TeslAA/releases/tag/v0.1.20) · [Build from source](#build-from-source)

> [!IMPORTANT]
> This is an experimental debug build. Set it up and test it while parked. The browser connection uses unencrypted HTTP. Use a password-protected hotspot with only trusted devices. Never expose port 8765 to the internet.

## Screenshots

The **Night** interface keeps Start or Stop, Permissions and the settings gear within reach. While the server is running, Home shows the address to open in the Tesla browser.

<p align="center">
  <a href="docs/screenshots/home.png"><img src="docs/screenshots/home.png" width="23%" alt="TeslAA Home with the blue Start button, Permissions and Settings"></a>
  <a href="docs/screenshots/settings.png"><img src="docs/screenshots/settings.png" width="23%" alt="Settings with 720p and 140 DPI selected and Bluetooth automation options"></a>
  <a href="docs/screenshots/pair.png"><img src="docs/screenshots/pair.png" width="23%" alt="First connection showing the browser address and a sample six-digit PIN"></a>
  <a href="docs/screenshots/active.png"><img src="docs/screenshots/active.png" width="23%" alt="Active Android Auto session with Bluetooth status, browser address and Stop button"></a>
</p>

[Home](docs/screenshots/home.png) · [Settings](docs/screenshots/settings.png) · [First pairing](docs/screenshots/pair.png) · [Connected](docs/screenshots/active.png)

Captured on an Android emulator. The last two screens use a sample PIN and simulated car and browser connections. Use the PIN on your own phone.

## Before you start

- A compatible Android phone with Android Auto installed, updated and set up. The APK requires Android 9 or newer. Bluetooth auto-start requires Android 12 or newer with companion device support.
- Wi-Fi hotspot service on the phone, the Tesla browser and a Bluetooth connection for calls or media.

> [!IMPORTANT]
> **Disconnect any other VPN on your phone before starting the TeslAA server.** TeslAA uses Android’s VPN connection to provide the local browser address. Keep other VPNs disconnected while the server is running.

**Updating from TeslAA or Ram Auto?** Install the new APK over your existing installation. TeslAA keeps the package `com.ramproject.autobridge`, the browser address and your saved preferences. The app appears under **TeslAA** in the launcher. A build signed with a different key cannot update an existing installation.

## Installation

1. On the phone, open the [GitHub release](https://github.com/Deathstars/TeslAA/releases/tag/v0.1.20). Under **Assets**, download `TeslAA-0.1.20-debug.apk`. The source archives are for developers.
2. Open the downloaded APK. If Android asks, allow the browser or file manager you used to [install apps from this source](https://support.google.com/android/answer/9457058?hl=en). Install the app and turn that permission off again afterward.
3. Open **TeslAA → Permissions → Android Auto settings**. Scroll to **Version**, expand it, tap **Version and permission info** ten times and confirm [Android Auto developer mode](https://developer.android.com/training/cars/testing). You only need to do this once.
4. In Android Auto’s three-dot menu, choose **Start head unit server**. If you see **Stop head unit server**, it is already running. Leave it on for the first test.

## First connection

1. Pair the phone with the Tesla for **calls or music**. The Bluetooth phone key is a separate connection. Select the phone as the car’s audio source.
2. Turn on the phone’s private hotspot. In the Tesla, open [Controls → Wi-Fi](https://www.tesla.com/ownersmanual/modely/en_us/GUID-1FE9620C-3D7F-4FD3-BBD9-28DD342AC150.html) and join that hotspot.
3. Disconnect any other VPN on the phone, then open **TeslAA** and tap **Start**. If the receiver notice opens, read it, save your choice if you agree, then tap **Start** again. Allow **Nearby devices** and select the car’s audio entry for automatic stopping, or choose **Use manual Stop**. Approve the local VPN prompt to enable the browser address.
4. Wait for the app to report it is ready. In the Tesla browser, type the complete address below and bookmark it. Keep the `http://` prefix and the port.

   ```text
   http://169.254.77.1:8765/
   ```

5. Enter the six digits displayed on the phone and tap **Pair and open**. The PIN expires after five minutes. Android Auto starts when the paired browser requests it. The browser remembers this phone if cookies are retained.

**Want to test the connection first?** Use **Permissions → Test Tesla address** instead of Start. Open the bookmark and tap **Test touch**. The phone should show **Touch reached the phone**. Tap **Stop** to leave test mode, then **Start** for projection.

## Everyday use

| Action | What to do |
| --- | --- |
| Start | Disconnect any other VPN on your phone. Check the head unit server and hotspot, connect the car to the phone, tap **Start** and open the bookmark. |
| Resume | Reopen the same tab or bookmark. Closing the tab leaves the session running. |
| Stop | Tap **Stop** on the phone or its notification. Stop a manually started head unit server in Android Auto and turn off a manually enabled hotspot yourself. |
| Switch phones | Stop the first session, switch both Wi-Fi and Bluetooth to the other phone and use the same bookmark. Each phone pairs separately. |
| Revoke access | Use **Permissions → Forget paired browsers** before sharing or selling a device. **Disconnect browser** only drops the active viewer. |

One browser can control a session at a time. Remembered access can last up to one year after the last successful connection. Clearing cookies, clearing app data or forgetting a browser requires a new PIN.

## Settings

Open the **gear** at the bottom right. Settings are saved on each phone.

### Resolution and display size

Choose **480p** or **720p** and tap **Display size** to select a DPI. Tap **Set** to apply both choices. During projection the button reads **Set and restart**. The back arrow cancels pending display changes. Your bookmark stays the same. Leave the tab open and reload if the picture does not return.

| Setting | Choices |
| --- | --- |
| Resolution | **720p** (1280 × 720, default) or **480p** (800 × 480). Both request H.264 at 30 fps. |
| Display size | **140 DPI** (Smallest, default), 160 (Small), 180 (Medium), 200 (Large), 220 (Larger), 240 (Largest) |

New installations and upgrades without a saved resolution start at **720p**. If you previously saved 480p, choose **Settings → Resolution → 720p** and tap **Set** to switch. Try 480p if playback lags.

Increase DPI for larger controls without changing the phone’s display settings. The normal bookmark keeps the picture clear. Append `#player` to the address for optional playback tools while parked. The compact media layout requires 720p.

### Bluetooth auto-start and stop

1. Enable **Start server on car Bluetooth**. Allow Nearby devices, select the Tesla that handles calls or music and approve Android’s companion device request.
2. When the selected car connects for calls or music, TeslAA starts the web server and waits for the paired browser. **Android Auto’s head unit server must already be running for automatic starts.**
3. After 30 seconds without the selected car’s call and media connections, TeslAA stops the session. Reconnecting within that time cancels the countdown. **Do not disconnect automatically** keeps the web server running until you tap **Stop**.

Manual **Stop** pauses automatic starts until the next car connection. After force-stopping the app in Android, open it once to restore monitoring.

### Automatic hotspot

After linking the car, reopen the gear and enable **Automatic hotspot**. Review the separate consent prompt and enable **Android Auto server assistance** in Android Accessibility settings if you choose to use it.

On an unlocked phone, TeslAA opens the system hotspot panel and looks for one recognized English or Hebrew switch. It verifies the network change. If the hotspot was already on, TeslAA leaves it under your control. A hotspot started by TeslAA turns off after 30 seconds of confirmed Bluetooth disconnection or when you tap **Stop**, even if the web server is set to stay running.

If the phone is locked, unlock it when prompted. Shutdown waits up to five minutes. If the phone asks for confirmation or the switch cannot be identified, use **Permissions → Hotspot settings**. Device software and menu language can affect this feature.

### Head unit server assistance

**Permissions → Server assistance · Accessibility** is a separate opt-in. When you tap **Start** on the phone, the helper waits for the paired browser before operating Android Auto’s developer menu. Keep the phone unlocked. Supported menu labels include English and Portuguese. Tap **Stop** on the unlocked phone to close a server the helper started. Manual operation is always available.

### Battery optimization

**Permissions → Battery optimization** shows Android’s reported state. Tap **Open battery settings** to review it and return to refresh the result. The app never changes this setting. When Bluetooth auto-start is enabled, a one-time suggestion may appear while the app is idle.

| Status | Guidance |
| --- | --- |
| Restricted | Android can prevent background startup. Review background use for TeslAA. |
| Optimized | Try this first. If starts are delayed or missed, consider Unrestricted. |
| Unrestricted | Android exempts the app from most battery optimizations. This can increase battery use. |
| Unknown | Android did not provide a clear reading. Check the phone’s app settings. |

Manufacturer sleep controls can apply separately. On OnePlus, check background activity. On Samsung, check [sleeping apps](https://www.samsung.com/ca/support/mobile-devices/galaxy-phone-sleeping-apps/). A battery exemption does not unlock the phone for hotspot changes.

## Troubleshooting

| Symptom | First check |
| --- | --- |
| Connection refused | Confirm the Tesla is on this phone’s hotspot and TeslAA is ready. Use the exact bookmark above. If another VPN is active on the phone, disconnect it and restart the TeslAA server. |
| The page opens but Android Auto does not | Confirm the head unit server is running in Android Auto, accept any setup prompt on the phone and reload the page. |
| A PIN appears on every visit | Allow cookies and use the same browser profile. After five wrong attempts, wait one minute. |
| No audio | Select the same phone for Bluetooth media in the car. Check the phone’s audio output. |
| Automatic startup is unreliable | Confirm the car’s audio entry, Nearby devices access and companion approval. Check background activity and the battery status. |

See [browser diagnostics](docs/browser-connection.md), the [parked test checklist](docs/device-checklist.md) and [known limitations](docs/validation.md). When reporting a problem, include the phone model, Android version and the last status shown. Keep PINs, cookies, hotspot credentials and personal locations private.

## Build from source

The tested build path uses Windows, PowerShell, Git, JDK 21 and Android SDK platforms 34 and 36. Set `JAVA_HOME` and `ANDROID_HOME`. The receiver preparation step must run **before** Gradle or Android Studio sync.

```powershell
git clone https://github.com/Deathstars/TeslAA.git
Set-Location TeslAA
.\tools\Prepare-Receiver.ps1
.\tools\Prepare-Receiver.ps1 -CheckOnly
.\gradlew.bat :app:testDebugUnitTest :mobile:testDebugUnitTest :mobile:assembleDebug
```

The single installable APK is `mobile/build/outputs/apk/debug/mobile-debug.apk`. The `app` module contains the controller, HTTP server and browser client. The `mobile` module packages them with the patched receiver. The [receiver build guide](docs/receiver-sources.md) explains the pinned revision and patch verification.

With Node.js installed, run the browser unit tests from the repository root.

```powershell
node --test app/src/test/browser/latency.test.cjs app/src/test/browser/pairing.test.cjs
```

## Security, source and credits

The local VPN provides a stable browser address. It does not encrypt the browser stream. The PIN, browser session, video and touch data travel over local HTTP. Do not enter account credentials in this page or forward the port. The receiver includes public upstream test key material. Treat it as shared test data. This is a development build with [known receiver limitations](docs/validation.md#technical-limits).

TeslAA is an independent community project, unaffiliated with Tesla or Google. It builds on [Teslink](https://github.com/pedro26santos/Teslink/tree/575af3f4794827c2496f04100665423be46d566f) and [Open Headunit](https://github.com/andreknieriem/open-headunit/tree/4ee1d58f6cf7f39f7dc0a6ef93509553401ec6aa). See the [AGPL-3.0-or-later license](LICENSE), [credits and modifications](LICENSE_NOTICES.md), [Michael A. Reid’s notice](third_party/open-headunit/COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt) and [third-party notices](docs/third-party-notices.md).

The [release](https://github.com/Deathstars/TeslAA/releases/tag/v0.1.20) includes the APK, SHA-256 checksums and the matching source archive with the receiver preparation script. A paired browser can also use `#player` → **Home** → **TeslAA source** to download the source embedded in the APK.

# Implementation plan

**Current build 0.1.20.** The Night home screen keeps the server controls and gear within reach. In Settings, choose a resolution and display size, then apply both with one restart. The back arrow discards pending display changes. Automation switches work independently.

**Build 0.1.19.** Android Auto defaults to 720p (1280 × 720) at 30 fps with 140 DPI. Users can still select 480p. Previously saved resolution and DPI choices take precedence.

**Build 0.1.18.** First public TeslAA debug build. The Android app was renamed from Ram Auto to TeslAA. The inactive DNS setup has no default hostname. The local browser address, pairing, preferences and Android package ID are unchanged.

**Build 0.1.17.** Permissions includes an optional battery check and a shortcut to the app’s system settings. Offer advice once for Restricted or Optimized after Bluetooth auto-start setup. Existing links qualify on the next idle foreground opening. Keep startup independent of the check and leave all battery changes to the user.

**Build 0.1.16.** The gear offers Automatic hotspot after Bluetooth auto-start setup. Separate approval lets TeslAA open the trusted hotspot Settings page on an unlocked phone for the selected car’s call or music connection. Only one exact English or Hebrew hotspot switch may be used. Confirm a new tether before taking responsibility for it. Give up control if that tether disappears or changes. Stop or 30 seconds of confirmed disconnection ends an app-started hotspot independently of the web server preference. If the phone stays locked or automation is unavailable, show a manual action. The [parked test sheet](device-checklist.md) covers both phones.

**Build 0.1.15.** The usual Tesla bookmark leaves the upper right of Android Auto available for touch. The player tray is accessible while parked using the optional `#player` address fragment.

**Build 0.1.14.** The gear opens Settings for Display size and Resolution. The saved choices are independent. Android Auto uses native 800 × 480 by default or 1280 × 720, both at 30 fps. Compact margins apply only to 720p. A display change restarts active projection and leaves an idle session idle.

**Build 0.1.13.** Android’s Companion Device Manager observes the user-approved car. Its service verifies a connected call or media profile before starting the local browser session. Observation resumes after boot or an app update. The server waits for the phone hotspot and a paired browser. Stop suppresses repeat starts until the car disconnects. The automatic path leaves hotspot and head unit menu settings under the user’s control.

**Build 0.1.12.** The bottom-right gear opens Settings. Do not disconnect automatically cancels the car Bluetooth countdown and keeps the selected vehicle. The switch saves immediately. Existing manual-stop choices carry over.

**Build 0.1.11.** Start brings up the local web server. The first authenticated browser session for this drive starts the bound Android Auto receiver, including any requested assistance. Closing the tab leaves the receiver running. Stop and confirmed Bluetooth disconnection cancel pending starts too. The default is 140 DPI (Smallest). A saved size still takes precedence.

**Build 0.1.10.** Automatic shutdown uses the selected car’s Bluetooth call and media connections. Closing a tab or interrupting the hotspot leaves the session running. A confirmed disconnect starts a 30-second countdown. Reconnecting or losing a reliable reading cancels it.

**Build 0.1.9.** Android Auto starts at 200 DPI (Large) on phones without a saved size. The 160 DPI option is now called Small.

**Build 0.1.8.** Display size lists six choices with a numeric DPI and size name. The home screen shows the saved selection.

**Build 0.1.7.** Set the Android Auto display size on the phone. The choice persists across drives. On a running session a new HTTP listener and receiver apply the change while the local VPN and stored pairing stay in place.

**Build 0.1.6.** The fixed bookmark stays on the phone screen for the whole server session.

**Build 0.1.5.** Pair once per browser and phone. Start authorizes one receiver session. Opening the bookmark requests a session automatically. After a successful PIN the browser keeps a separate cookie for that phone. Stop invalidates live access. Forget paired browsers revokes saved credentials.

**Build 0.1.4.** The parked Model Y reached the fixed Tesla address. Start now requests that local address automatically and opens only its listener. Permissions contains setup and testing. Android Auto uses the 720p profile at 160 DPI. The current [guide](../README.md) supersedes earlier connection instructions.

**Earlier tests on 22 December 2026.** Version 0.1.3 adds a dedicated DuckDNS name for HTTP, an on-phone DNS check and optional IP and certificate setup. The 0.1.2 update adds phone-side HTTP checks, an optional local Tesla address and trusted HTTPS certificate import. See [connection tests](browser-connection.md). The local 0.1.0 debug build integrates Teslink and Open Headunit. It includes a touch-only browser test, six-digit session pairing, an Android Auto receiver and optional menu assistance. The proof on physical devices remains open. Follow [the current guide](../README.md) and [parked tests](device-checklist.md) first. The comparisons below record the original plan, including alternatives for connectivity problems. WheelPlay and a cloud service are not prerequisites for this build.

[Overview](../README.md) · [Test sheet for the two phones](device-checklist.md)

The first useful build displays live Android Auto, sends a tap back to Android Auto and plays navigation and music through the selected phone's Bluetooth connection. A second build should make that work with a single Start button after the user enables the hotspot. The helper must remain optional.

## 1. Prove the receiver and the browser independently

Do these tests before building a custom UI. Record results for each phone separately.

| Test | Method | Decision |
| --- | --- | --- |
| Phone setup | Manually start the head unit server. Use [Google's Desktop Head Unit](https://developer.android.com/training/cars/testing/dhu) over USB as a control. Finish first-use prompts. Disconnect it before the next test. | An interactive Android Auto screen here isolates setup issues. This result alone says nothing about a same-phone receiver. |
| Browser | Serve a numbered test picture, moving H.264 sample and visible tap targets from the phone. Test a laptop on the hotspot, then the parked Model Y. Repeat after restarting the hotspot. | Record page, pairing, video, return input and address stability individually. Check the network options below if only the Tesla fails. |
| Same phone | Try [WheelPlay's Android Auto mode](https://wheelplay.gwo.app/en/docs/sources/) with the developer server on `127.0.0.1:5277`. First use the laptop viewer over a trusted connection. Open Maps, pan it, then repeat in the Model Y. | Require real frames and a visible response to input. If Android Auto rejects the receiver, halt that integration. A hosted page cannot fix receiver compatibility. |
| Audio | Pair through the Model Y Bluetooth menu, select the phone as media source, then test music, a route preview with speech and an incoming call. | Require intelligible guidance, pause or duck, and music resumption. Confirm the other parent's phone stays silent. |

**Codebase decision.** Benchmark [WheelPlay v1.2.0](https://github.com/fython/wheelplay/blob/v1.2.0/README.md) first. Its diagnostic sources, browser pairing, local WebRTC and Android Auto support put the main tests in one APK. A [reported Android Auto 18.2 connection failure](https://github.com/fython/wheelplay/pull/70) on a different device makes this a candidate only. Use the published baseline for evaluation, with unrelated sources disabled. Keep all platform authentication intact.

If it passes on both phones, pin the tested revision and adapt only its required components. If it fails, compare [Open Headunit's same-phone mode](https://headunit.andrerinas.com/guides/wireless/) as an independent receiver. [Teslink](https://github.com/pedro26santos/Teslink/blob/main/ARCHITECTURE.md) demonstrates a browser interface around that receiver, including headless video and a settings helper. Its two-APK design and manufacturer-specific hotspot automation add maintenance. Choose one working codebase after the tests. If neither receiver is accepted, report the affected versions and pause projection work until a compatible receiver is available.

**Build preparation.** This PC already has SDK 36, build tools 36.0.0, ADB, JDK 21 and Desktop Head Unit 2.0. The pinned WheelPlay build specifies JDK 25, NDK 28.2.13676358 and CMake 3.22.1. These were absent from the checked SDK and JDK directories. Install them only for that build, keep the existing JDK available and run the upstream checks before editing. Use a stable private signing key for upgrades.

**Before sharing an APK**, review [WheelPlay's GPLv3 license](https://github.com/fython/wheelplay/blob/v1.2.0/LICENSE), native dependencies and notices, or [Teslink's AGPL and open distribution items](https://github.com/pedro26santos/Teslink/blob/main/LICENSE_NOTICES.md) if selected. Keep attribution, matching source, changes and reproducible build instructions with the release. Include any required network source offer. Resolve missing redistribution rights or source first.

## 2. Choose the simplest connection that passes

1. **Local test, no cloud.** Use a normal internet-sharing hotspot. Android's [local-only hotspot](https://developer.android.com/develop/connectivity/wifi/localonlyhotspot) gives the car no internet. Discover the tethering interface and its current address, bind only to that interface and fail closed if it is ambiguous. Compare a laptop with the car using the full address and port. Use plain HTTP only for harmless test patterns. Never expose the developer server or forward port 5277.
2. **Local setup.** Test one trusted HTTPS hostname per phone with a DNS record pointing to its reachable hotspot address. Use a certificate valid for that name, an individual key on each phone and a renewal plan. Use [DNS validation](https://letsencrypt.org/docs/challenge-types/#dns-01-challenge) from a separate management machine if needed. Keep DNS administration credentials out of the APK. Test resolution in the car, address changes, certificate renewal and saved bookmarks. This can require a domain and DNS service without a running cloud instance. No certificate warnings should need dismissal.
3. **If ordinary addresses fail**, evaluate the [experimental local address option](https://wheelplay.gwo.app/en/docs/tesla/) only with informed consent, a nonpublic local address, a working trusted name and no existing VPN conflict. A configured address does not prove that a tethered car can reach it. Never claim a public IP belonging to someone else or route unrelated phone traffic.
4. **If the car needs a public HTTPS page**, try [Firebase Hosting](https://firebase.google.com/docs/hosting) for a stable bookmark and [Cloud Run](https://firebase.google.com/docs/hosting/cloud-run) for temporary pairing and WebRTC connection setup. Both devices contact the service outbound. Expire connection metadata within minutes and rate-limit pairing. The browser and phone must still establish a [direct peer connection](https://webrtc.org/getting-started/peer-connections) over the hotspot. Confirm the selected connection and data usage. A public page alone cannot guarantee this. This option needs internet, billing setup and budget alerts.
5. **If a direct connection is impossible**, record the limitation. A [TURN relay](https://webrtc.org/getting-started/turn-server) would carry the stream remotely and add data use, cost and latency. At an illustrative 4 Mbit/s, video alone is roughly 1.8 GB per hour each way, potentially 3.6 GB of mobile data through the same phone. Leave this off pending a separate decision.

## 3. Build one working manual session

- **Android** — Use Kotlin, a single activity and a user-started foreground service. Keep the receiver, hotspot address detection, browser pairing, and server start/stop helper separate. Give one session owner responsibility for all resources. Remove unrelated receiver features and audit the merged manifest.
- **Display** — Request H.264 at 800 × 480 or 1280 × 720 at 30 fps. Prefer forwarding encoded frames over local WebRTC to avoid a second encode. Verify real decoding, time to first frame, stale frames and thermal behavior. Bound the queue and recover at a fresh keyframe. Use low-rate test images to diagnose a decoder failure.
- **Controls** — Return pointer down, move, up and cancel to the receiver's Android Auto input channel. Map coordinates into the visible video rectangle, excluding letterboxing. Cancel touches on page hide, resize, disconnect or stale video. No general phone control from the browser.
- **Sound** — Keep playback on Android and use the ordinary Bluetooth audio route. If the receiver consumes Android Auto audio, render its music and guidance streams locally with correct audio focus. Verify call interruptions. Leave microphone input and browser audio out of this build.
- **Pairing** — Require a short-lived one-time code and phone approval on first use. Remember each approved browser separately with a revocable device token. Permit one viewer/controller and issue fresh session credentials on Start. Verify origin and host for browser requests, rate-limit failures, and block media and input before approval. Keep codes out of URLs. No analytics, screenshots, screen text, destinations or audio in logs.
- **Stop** — Immediately block input, blank the viewer, revoke session credentials, close the receiver and browser connections, then release any app-owned network route and service. A brief reload may resume only the approved session. After 30 seconds without a viewer, stop an established session. A user-initiated Stop cancels all reconnects.

## 4. Ask only when a feature needs access

| Feature | Android request | If denied or unavailable |
| --- | --- | --- |
| Local server | Declare `INTERNET` and `ACCESS_NETWORK_STATE`. Use `FOREGROUND_SERVICE`, type `connectedDevice`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` on API 34+ and a qualifying prerequisite such as `CHANGE_NETWORK_STATE` for the network connection. [Service requirements](https://developer.android.com/develop/background-work/services/fgs/service-types#connected-device) | These are manifest declarations. Start from the visible app and show a specific connection error if startup fails. |
| Incoming LAN connections | On Android 17+ **when targeting API 37+**, request `ACCESS_LOCAL_NETWORK` before local traffic. For target 36 or earlier, use `INTERNET` under the default rules. [Android local network access](https://developer.android.com/privacy-and-security/local-network-permission) | Explain why the car needs access and offer Retry or Settings. |
| Visible Stop action | Ask for `POST_NOTIFICATIONS` on Android 13+ when starting the first session. Always post the foreground notification. [Notification rules](https://developer.android.com/develop/ui/compose/notifications/notification-permission) | Keep Stop available in the app. Notification denial alone does not block the service. |
| Nearby devices | Ask for [`BLUETOOTH_CONNECT`](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions) on Android 12+ only if the user enables a paired-car status check. Request [`NEARBY_WIFI_DEVICES`](https://developer.android.com/develop/connectivity/wifi/wifi-permissions) on 13+ only if a selected Wi-Fi management API needs it. | Normal OS audio routing and manual hotspot setup remain available. No Bluetooth scan or precise location for the bridge. |
| Android Auto menu helper | Provide a separate explanation and opt-in. Open [Accessibility settings](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService) for the user to enable the service. Protect the service with `BIND_ACCESSIBILITY_SERVICE` and set `isAccessibilityTool=false`. | Use guided manual controls. [Restricted settings](https://support.google.com/android/answer/12623953) may affect sideloaded builds. |
| Battery optimization | Read Android’s [background restrictions](https://developer.android.com/reference/android/app/ActivityManager#isBackgroundRestricted()) and [power allowlist](https://developer.android.com/reference/android/os/PowerManager#isIgnoringBatteryOptimizations(java.lang.String)). No new permission is needed. | Report Unknown if status cannot be determined. Fall back to App info if the direct battery page is unavailable. |
| Automatic hotspot | Obtain a separate opt-in for the linked car. The same Accessibility service may act on the verified hotspot switch during an unlocked, authorized request. | Leave the hotspot under manual control and offer **Permissions → Hotspot settings**. |
| Experimental local route | Only if selected, protect the service with `BIND_VPN_SERVICE` and request [system VPN consent](https://developer.android.com/develop/connectivity/vpn) via `VpnService.prepare()`. | Leave existing VPNs alone. Disable this route on refusal or revocation. |

Do not request camera, microphone, SMS, contacts, call logs, file access, screen capture, overlay, notification reading or battery exemptions for this scope. Android Auto and the navigation apps handle their own prompts. Before considering Google Play distribution, check [Accessibility automation rules](https://support.google.com/googleplay/android-developer/answer/10964491?hl=en) and [VPN eligibility](https://support.google.com/googleplay/android-developer/answer/12564964?hl=en). Declaration and review may be required. Approval is unverified.

## 5. Make Start and Stop dependable

Show **Hotspot**, **Android Auto** and **Tesla browser** status, a large **Start** or **Stop** button, and one next action. Example messages are “Turn on your hotspot”, “Open the saved page in the car” and “Unlock your phone to finish stopping Android Auto”. Keep diagnostic detail behind Help.

1. Guide the owner through [Android Auto developer mode](https://developer.android.com/training/cars/testing#developer-mode) once. The owner accepts terms, grants Android Auto permissions and enables any optional service.
2. On Start or Stop from the phone, the optional helper can inspect only the verified Android Auto settings screen during that request. Validate package, page markers and the exact localized menu action. Make one selection and confirm the state changed. Never use fixed coordinates, accept dialogs, enter credentials or inspect unrelated apps.
3. If already running, leave that server under its original owner's control. Record when the app starts the server. After disconnecting the receiver, stop only a server the app started. Keep manual hotspot controls independent.
4. On lock, ambiguous text, timeout, changed menus or revoked consent, end the helper action. Show the manual menu path. If cleanup remains unconfirmed, say **Projection stopped. Android Auto server may still be running.** Offer a user-initiated retry after unlock.
5. Verify both handsets using the [device checklist](device-checklist.md). Ship only after testing the clean install, update, permission denials, parent handoff and recovery. Repeat the short connection and stop tests after Android Auto, OS or Tesla updates.

**Automated checks before device testing.** Unit-test the session state machine, timeout handling, duplicate taps, manual ownership, stale callbacks and failure cleanup. Test permission denials and localized menu matching with synthetic screens. Exercise browser resize, touch cancellation, expired pairing, two simultaneous clients, video stalls and reconnect with a synthetic stream. A successful emulator run never substitutes for the two phone columns.

# TeslAA 0.1.18 development notes

The user reported that the bookmarked Tesla address worked in the Model Y after ordinary address and DuckDNS tests were refused. The earlier build already requested 1280×720 at 30 fps. This build offers 480p and 720p with six Android Auto densities from 140 to 240 DPI. Each new receiver connection reads both saved values from its startup message. The default resolution is 480p. The default is 140 DPI (Smallest). A saved selection takes precedence on each phone. No improvement has been measured in the car yet.

## Battery checks on real phones

Compare **Permissions → Battery optimization** with Android’s app settings. The label reflects background restrictions and the power allowlist. Manufacturer sleep rules can apply separately. On each phone, test a Bluetooth start after an idle period and check for the web server before testing hotspot activation. A request to unlock for hotspot assistance is expected even with Unrestricted selected. Record observations on the [parked test sheet](device-checklist.md#battery-optimization).

## Automatic hotspot on real phones

OnePlus and Samsung Galaxy phones still need [parked tests](device-checklist.md). Menu labels, the arrangement of switches and whether Settings can open in the background depend on the phone and software version. The helper requires a verified Settings page, one recognized English or Hebrew hotspot switch and an unlocked screen. It leaves confirmation prompts for the user. Test the hotspot and the separate Android Auto menu helper independently.

Check that a successful switch action is followed by one confirmed new Wi-Fi tether. If the hotspot was already active, the app loses track of the original tether, or the app process ends, the hotspot needs manual control. Check for a prompt to unlock or finish manually when shutdown cannot complete. A web server that stays active after Bluetooth loss still needs a working hotspot to serve the Tesla.

## Checks in the development workspace

- BatteryOptimizationScreenTest ran on a disposable Android 17 emulator with a simulated saved Bluetooth link. It verified the one-time advice, dismissal across launches, the system shortcut and the status on return. The test changed only the test package’s background restriction and power exemption on that emulator and observed Optimized, Unrestricted and Restricted. BatteryOptimizationTest also covers conflicting and unavailable readings. These checks do not measure manufacturer sleep rules or real-world battery life.

- HotspotDriveTest on the isolated Android 17 emulator checks the actual bound Accessibility service, including its window capability and event types. The test supplies car Bluetooth readings and a simulated expired timer. The service opens the system tethering panel and Android reports the Wi-Fi tether starting and stopping. The test leaves the hotspot off. This test does not measure a physical car or carrier connection.
- HotspotPanelTest uses the Android test framework to exercise the dedicated hotspot switch bar and the general tethering list. CarHotspotPreferenceTest verifies that old settings and server assistance do not grant hotspot approval. HotspotTripTest checks manual takeovers, delays and reconnection.

- The Chrome fixture tests taps in the former Controls button area at 800 × 480 and 1280 × 720. It also exercises the optional player tray and verifies that the regular bookmark hides it.

- CarCompanionTest uses the Android system companion service on a disposable emulator with a test association and simulated Bluetooth events. A test-only audio profile stands in for the car. The test covers BLE proximity, the selected classic connection, browser waiting, manual Stop and reconnection. It does not supply physical Bluetooth audio, a real Android Auto session or either vendor’s background restrictions. Test the system approval screen and a cold start on both phones.

- AutoStopSettingTest checks default and legacy preferences, disables automatic stopping during a countdown, waits 33 seconds, restores the timer and checks manual Stop on a new session. It uses an emulator with an absent test car and a simulated receiver.

- HTTP tests check that opening the page, health checks, failed PIN entry and requests without the viewer cookie leave Android Auto idle. The first valid session request asks the app to start projection. The browser test waits through two temporary 503 responses, opens a single video socket and checks that leaving the page cancels delayed retries.
- The timing test simulates a successful address check, waits 32 seconds before pairing, verifies that a stale request leaves projection pending, then substitutes the receiver at handoff. It closes the simulated tab for 35 seconds and disconnects the simulated car. The production receiver, real hotspot and assisted Android Auto menu still require a parked test.

- The car connection tests simulate media and call profiles, unrelated audio devices, missing readings and the 30-second disconnect timer. The bookmark test simulates closing and reopening the tab. The opt-in CarServiceTest runs the foreground service on an emulator, substitutes the selected car in the media profile and waits past the previous browser timeout. Real Tesla Bluetooth behavior and the phones’ background restrictions require parked tests.

- The controller and receiver unit tests cover DPI selection, restart cancellation, both native video profiles and changes between them, frame data, one-time startup, cancellation, request origin and hotspot client restrictions. The receiver source patch was independently reapplied to the original pinned files.
- Two Android instrumentation runs in separate emulator processes confirmed that the first drive remembers the browser, the second drive accepts the credential without a PIN, and revocation restores the PIN challenge. These runs simulate the browser cookie jar. Tesla browser storage behavior still needs an in-car test.
- Browser tests cover pairing, live playback timing, seeking and pause. A Chrome fixture checks synthetic AVC playback, browser fallbacks and touch geometry at 800×480 and 1280×720. At 480p it checks that taps in empty bars are ignored and compact layout stays off.
- For 0.1.4 a disposable Android emulator upgraded from 0.1.3, displayed only Start and Permissions on the idle screen, and handled local VPN cancellation and approval. Approval alone did not start a session. Permissions → Test Tesla address returned the page and a successful health response at the fixed address. The ordinary hotspot address refused the same request. Stop removed the virtual address.
- The emulator’s placeholder Android Auto package cannot provide a real projection session. Validate real navigation, audio, assisted server control and reconnects on both phones in the parked Model Y. See the [test sheet](device-checklist.md).

## Technical limits

The Tesla address uses unencrypted local HTTP and an Android VPN slot restricted to TeslAA. There is no direct-IP or DNS fallback. The six-digit code, cookies and pictures are sensitive. Do not connect untrusted clients or expose a port to the public internet. Android Auto uses its own local receiver connection. The bundled Open Headunit project includes its publicly available raw receiver key material. Treat that as shared test material. It cannot establish the private identity of a phone or protect the browser connection. No personal certificate or signing key belongs in the project source ZIP.

Android lint on the controller reports warnings. The imported receiver has unresolved errors, including permission guards in Bluetooth and microphone paths, API compatibility, settings resources and the bundled key. Several findings refer to upstream screens and connection modes outside this launcher's features. Those code paths still need review before wider use. Do not add permissions solely to silence a diagnostic. The full mobile lint scan stalled in the AndroidX Fragment lifecycle detector. A separate diagnostic run omitted that detector only for that run. That scan reported 76 errors in the imported receiver and one MissingClass finding on the manifest removal marker for a Google Nearby service. The merged app must exclude that service. The project keeps the default checks.

Before release, validate the [phone and car test sheet](device-checklist.md), review the receiver dependencies and remove unused modes where feasible. Resolve the lint findings, browser transport protection, reproducible source distribution and third-party notices. Do not assume that the development server, phone hotspot address, browser support, menu language or audio route will be stable across updates.

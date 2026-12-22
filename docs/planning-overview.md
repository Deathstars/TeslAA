# Android Auto in the Model Y browser

**Historical design notes · 22 December 2026**

For current setup, see the [installation guide](../README.md#installation). Earlier HTTPS and cloud options described below are outside the current connection path.
  
Target a Model Y and two phones, a OnePlus and a Samsung Galaxy. The goal is one Android app on each phone, a saved browser page in the car, and a single active phone at a time.

**Start with the phone and the car. Hold off on a GCP instance.** The first milestone is to see a live Android Auto screen, tap it from the parked Model Y and hear a navigation prompt through the car. Prove that on each phone before spending time on automatic setup.

[Implementation plan and permissions](implementation-plan.md) · [Parked test checklist](device-checklist.md)

## How to use two phones

**Once per phone** — Complete Android Auto setup, enable its developer mode, save a distinct password-protected hotspot in the Model Y and pair that phone for Bluetooth media and calls. Save the working browser address and approve the car on the phone. Offer optional help starting and stopping the head unit server.

**Each session** — Turn on the chosen phone's hotspot, tap **Start**, and open the saved page in the Tesla. Check that Wi-Fi and Bluetooth are both connected to that phone. If the helper is off, the app opens Android Auto settings and shows which menu item to select. Tap **Stop** in the app or notification when finished. A manually enabled hotspot stays under the owner's control.

**Switching phones** — Stop the first session before selecting the other phone's hotspot and Bluetooth audio source. The second phone must approve its own browser pairing. No automatic race between two phones in the same car.

## How the pieces connect

```text
On the selected phone                              In the Model Y

Android Auto head unit server
           ↕  127.0.0.1:5277
Android app with a receiver  ── video over Wi-Fi ──▶ browser
                             ◀─ touch over Wi-Fi ── browser
Phone audio                  ── Bluetooth ────────▶ speakers
```

Google documents the [head unit server](https://developer.android.com/training/cars/testing/dhu) for developer testing. It speaks the Android Auto protocol. A receiver on the phone must turn that session into browser video and send touch events back. The car never opens port 5277. Only the Android Auto interface should appear, even when the phone user opens another app.

Two things need physical tests. [WheelPlay's same-phone receiver](https://wheelplay.gwo.app/en/docs/sources/) is experimental. Separately, [some Tesla browsers have trouble opening local addresses](https://wheelplay.gwo.app/en/docs/tesla/). A laptop test isolates these issues. Neither a web page loading nor an open TCP port proves live projection works.

## What we need

| Area | Initial choice |
| --- | --- |
| Phones | Up-to-date Android Auto, normal internet-sharing hotspot with carrier support, mobile data for live services, and power for longer sessions. Record the actual OS, language and app version on each. |
| Model Y | Working front browser, saved [Wi-Fi hotspots](https://www.tesla.com/ownersmanual/modely/en_us/GUID-1FE9620C-3D7F-4FD3-BBD9-28DD342AC150.html) and separate [Bluetooth audio pairing](https://www.tesla.com/ownersmanual/modely/en_us/GUID-3D90EA76-8DE3-4808-B7E4-1979EF299F3A.html) for both phones. A phone key alone does not establish media pairing. |
| Development | Windows PC, Android Studio, USB data cable, Android SDK, Google's Desktop Head Unit for diagnosis and a laptop browser for comparison. Native build tools depend on the receiver selected. |
| Hosting | Test locally with no cloud compute. For everyday use, test trusted HTTPS with a stable name per phone. If the car cannot open it, evaluate a hosted page and short-lived connection setup. Keep the video and touch path local. |
| Outside the first version | Tesla account or Fleet API access, in-car hardware, root, mirroring the entire phone, unattended startup, voice input and relaying video through the cloud. |

**Use the parked car for setup and testing.** Tesla's Wi-Fi setting to stay connected in Drive only controls the network. Browser behavior can vary by vehicle software and region. Respect all vehicle restrictions. This plan makes no claim of in-motion support.

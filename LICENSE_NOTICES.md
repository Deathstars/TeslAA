# TeslAA licenses and modifications

**23 December 2026 · Version 0.1.20.** This project adapts Teslink and Open Headunit into one Android app, distributed as TeslAA. Earlier prototypes used the name Ram Auto. The application ID remains `com.ramproject.autobridge`.

The Night interface uses original Android vector controls. The [mountain and vehicle artwork](app/src/main/res/drawable-nodpi/night_hero.png) was generated for this project with OpenAI image generation from the design preview.

## License and attribution

The project source follows the [GNU Affero General Public License, version 3 or later](LICENSE). Keep copyright and attribution notices with their respective components, including the [Open Headunit license](third_party/open-headunit/LICENSE) and [Michael A. Reid’s copyright and safety notice](third_party/open-headunit/COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt). Headunit for Android Auto is copyright 2011–2015 Michael A. Reid. This software is experimental. Test only while parked.

| Source | Contribution |
| --- | --- |
| [Teslink 1.4.2](https://github.com/pedro26santos/Teslink/tree/575af3f4794827c2496f04100665423be46d566f) by pedro26santos and contributors | Controller, browser player, receiver patch, headless integration and vehicle images. |
| [Open Headunit / Headunit Revived](https://github.com/andreknieriem/open-headunit/tree/4ee1d58f6cf7f39f7dc0a6ef93509553401ec6aa) by andreknieriem and contributors | Receiver and IPC contract derived from the original Headunit project. |
| [H.264 decoder](https://github.com/yume-chan/h264bsd/tree/d082cc95ed6f23631940248d085a7cab2a75eb06) | JavaScript and WebAssembly from `@yume-chan/h264bsd` 1.1.1. See the [included notice](app/src/main/assets/web/h264bsd/NOTICE) for Android Open Source Project and Simon Chan attribution. |

For binary dependencies, see the [versioned dependency inventory and source links](docs/third-party-notices.md) and [collected third-party license texts](docs/third-party-licenses.md). Each component retains its own terms. Android Auto and Tesla software are separate products. This project is independent of Google and Tesla.

## Source access

The [build guide](docs/receiver-sources.md) identifies the exact upstream commits, [cumulative patch](third_party/open-headunit/receiver.patch), [overlay](third_party/open-headunit/headless/) and [preparation script](tools/Prepare-Receiver.ps1). The source archive in the debug APK is `assets/ram-source.zip`. It includes the controller, integration, build and test files, instructions and notices. The preparation script fetches the pinned upstream source separately.

A paired browser can retrieve the source for the running version from the phone’s local source endpoint at `/api/projection/ram-source.zip` while the server is running. This address is local to the phone session. The public repository’s release tag also identifies the matching source. Keep source access available to remote users when modifying and distributing the program. See [AGPL sections 5, 6 and 13](LICENSE).

## Changes from upstream

- The single app combines the phone controller and a separate-process headless receiver. The browser uses the local Tesla address, a one-time pairing PIN, remembered browsers, H.264 playback and touch input. The launcher displays the address throughout a session.
- The selected car’s Bluetooth audio or call connection can start the browser service through Companion Device Manager. Projection waits for a paired browser. The launcher adds optional hotspot and Android Auto menu assistance, a disconnect timer, battery diagnostics, and saved resolution and DPI choices.
- These changes supersede the earlier 0.1.2–0.1.6 experiments with certificate import, DuckDNS, ACME issuance, fixed 720p at 160 DPI and the original launcher. The current local HTTP session does not require cloud services. Earlier certificate support used acme4j, jose4j and Bouncy Castle. The dependency inventory still lists those libraries.

## Historical integration notes

The [original Teslink receiver notes](third_party/open-headunit/README.md) describe a different build with separate APKs and native USB, audio and HEVC components. Their old package names, build scripts and FFmpeg/libusb inventory apply to that upstream configuration. TeslAA’s Gradle build omits those native helpers. Its Android native libraries come from Conscrypt. Teslink’s Vodafone TV diagnostics, Shaka Player and test media are also omitted.

Earlier engineering work considered [iConsole OpenHU](https://github.com/iConsole/OpenHU), [OpenAuto](https://github.com/f1xpl/openauto), [aasdk](https://github.com/f1xpl/aasdk) and DiAuto as references. The project does not integrate these alternatives, paid Castla PRO or Headunit Reloaded code. The public TeslaMirror FAQ and MacroDroid documentation were consulted for connection and setup context. No TeslaMirror or MacroDroid code, APK, assets, certificates or private keys were imported. No license to those products is implied.

# Receiver sources for TeslAA

## Prepare a fresh checkout

Use Git for Windows and PowerShell. From the repository root, run the first command before Android Studio sync. The second command is an optional read-only check.

```powershell
.\tools\Prepare-Receiver.ps1
.\tools\Prepare-Receiver.ps1 -CheckOnly
```

On first use the script creates `.tooling/receiver-source`, initializes Git, adds the public Open Headunit remote and fetches just the pinned revision at depth one. It checks out the detached commit with `core.autocrlf=false` and checks and applies the [Teslink patch](../third_party/open-headunit/receiver.patch) with `git apply --ignore-space-change`. This is the only source patch. The initial fetch needs GitHub access. Gradle may separately need access to its dependency repositories.

A second run verifies all 24 patched files locally. The script accepts LF and CRLF endings. It checks the SHA-256 of the LF-normalized patch and of the space-separated Git blob IDs for the patched files in patch order, with line endings normalized for verification. It only applies the patch to a clean checkout at the expected origin and commit. It leaves unfamiliar, partially patched or locally modified sources in place. If a check fails, inspect the checkout with `git -C .tooling/receiver-source status --short` and preserve any work. A fresh copy of the TeslAA project in a separate folder gives you an independent checkout.

## Build from the repository root

```powershell
.\gradlew.bat :app:testDebugUnitTest :mobile:testDebugUnitTest :mobile:assembleDebug
```

Use Android Studio's JBR 21 and Android SDK platform 36. The pinned `:contract` module declares platform 34, so install it too if Gradle requests it. The TeslAA build produces one app in `mobile/build/outputs/apk/debug/`. The `:app` library supplies the controller and browser assets. `:mobile` uses the patched Android sources, the [headless receiver overlay](../third_party/open-headunit/headless/) and `:contract` in the same APK. The receiver runs in its own private process.

This build targets same-phone TCP, H.264 video and phone audio. It omits Open Headunit's native USB helper, AAudio output and FFmpeg HEVC decoder. It requires no NDK or CMake. Some dependencies supply their own compiled libraries. The [original integration notes](../third_party/open-headunit/README.md) describe Teslink's separate two-APK build.

## Origin and distribution

- [Open Headunit](https://github.com/andreknieriem/open-headunit/tree/4ee1d58f6cf7f39f7dc0a6ef93509553401ec6aa) at `4ee1d58f6cf7f39f7dc0a6ef93509553401ec6aa` supplies the receiver and contract. Credit the Open Headunit contributors and retain [Michael A. Reid's original notice](../third_party/open-headunit/COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt).
- [Teslink 1.4.2](https://github.com/pedro26santos/Teslink/tree/575af3f4794827c2496f04100665423be46d566f) by pedro26santos and contributors supplies the controller, browser player, receiver patch and headless integration. TeslAA adapts these sources for a single APK. Preserve the [upstream inventory](../LICENSE_NOTICES.md) and notices for every component used.
- The combined work follows [AGPL-3.0-or-later](../LICENSE). Keep attribution, modification dates, license text and build instructions with the matching source. Section 13 calls for a prominent offer of corresponding source to users who interact remotely with a modified program, including through the browser. Include the exact source revision, patch, modified files and scripts necessary to reproduce the build. A link to unmodified upstream code alone is insufficient.

See the [dependency inventory](third-party-notices.md) and [validation notes](validation.md). The debug release includes the corresponding project sources. The preparation script fetches the exact upstream receiver revision. Test only while parked.

# TeslAA dependency inventory

This inventory covers the 0.1.18 debug build. It records the controller, receiver, browser code and selected runtime dependencies. The [license texts](third-party-licenses.md) include notices supplied by the upstream projects and dependency archives. The [project notices](../LICENSE_NOTICES.md) identify changes to the integrated application and explain which historical components have been removed.

## Controller and receiver

| Component | Source and notices |
| --- | --- |
| Teslink controller and browser player | [Teslink 1.4.2, pinned commit](https://github.com/pedro26santos/Teslink/tree/575af3f4794827c2496f04100665423be46d566f) by pedro26santos and contributors. The controller, web assets, vehicle images, headless integration and receiver patch derive from this project. |
| Open Headunit receiver and contract | [Open Headunit, pinned commit](https://github.com/andreknieriem/open-headunit/tree/4ee1d58f6cf7f39f7dc0a6ef93509553401ec6aa) by andreknieriem and contributors. Keep the [receiver license](../third_party/open-headunit/LICENSE) and [Michael A. Reid notice](../third_party/open-headunit/COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt). |
| Integration | [Receiver patch](../third_party/open-headunit/receiver.patch), [headless sources](../third_party/open-headunit/headless/), [source preparation script](../tools/Prepare-Receiver.ps1) and [build instructions](receiver-sources.md). |

## Compiled components

### H.264 browser decoder

The JavaScript and WebAssembly decoder comes from [`@yume-chan/h264bsd` 1.1.1](https://www.npmjs.com/package/@yume-chan/h264bsd/v/1.1.1). The npm package identifies [source revision d082cc9](https://github.com/yume-chan/h264bsd/tree/d082cc95ed6f23631940248d085a7cab2a75eb06). See the [shipped files](../app/src/main/assets/web/h264bsd/) and [Apache 2.0 notice](../app/src/main/assets/web/h264bsd/NOTICE) crediting the Android Open Source Project and Simon Chan.

The WebAssembly file matches the npm release byte for byte. The module and notice match after line ending normalization.

### Conscrypt and BoringSSL

The Android archive [Conscrypt 2.6.1](https://repo.maven.apache.org/maven2/org/conscrypt/conscrypt-android/2.6.1/) supplies `libconscrypt_jni.so`. See the [Conscrypt source](https://github.com/google/conscrypt/tree/2.6.1), [build instructions](https://github.com/google/conscrypt/blob/2.6.1/BUILDING.md) and [Conscrypt notices](third-party-licenses.md#conscrypt-261-notice) including Netty and Apache Harmony. The archive’s `org/conscrypt/conscrypt.properties` identifies [BoringSSL 5ac7567](https://github.com/google/boringssl/tree/5ac7567c234514157a504ff3fbedc0f5eddbf678). See the [BoringSSL license](third-party-licenses.md#boringssl-license).

The following checksums identify the packaged files in the 0.1.17 reference APK. The 0.1.18 build uses the same decoder and Conscrypt dependency. Compare extracted files when rebuilding. All four Android native libraries matched the original Conscrypt AAR bytes.

| Packaged path | SHA-256 |
| --- | --- |
| `assets/web/h264bsd/h264bsd.wasm` | `7544e78e76699de5d57ca247c8e5d8095d97022d468046d237a36aa5c0a25cba` |
| `lib/arm64-v8a/libconscrypt_jni.so` | `0b9ac95fe4e7ef7404cb015b54a58d4a31194fb8d0249da83c47468590dcc60b` |
| `lib/armeabi-v7a/libconscrypt_jni.so` | `f636e341b0e41e527a057a4d8d2423aad1c9533597daa955fabe5335b4ef79c9` |
| `lib/x86/libconscrypt_jni.so` | `73b2d4699bb625f1671847af0d64b8f4fda9c76e9813fe6edeabe9935a74a708` |
| `lib/x86_64/libconscrypt_jni.so` | `59ce9d9925c7e7bd324f5daf52347749dcbf20ab98a01ad811266ea8914db66b` |

## Runtime license map

| Family | Attribution and reference |
| --- | --- |
| AndroidX, Material Components, Guava ListenableFuture, Error Prone | Apache 2.0. [AndroidX](https://android.googlesource.com/platform/frameworks/support/), [Material Components](https://github.com/material-components/material-components-android/tree/1.10.0), [Guava](https://github.com/google/guava) and [Error Prone](https://github.com/google/error-prone). |
| Kotlin standard library, Kotlin coroutines and JetBrains annotations | Apache 2.0. [Kotlin](https://github.com/JetBrains/kotlin/tree/v2.2.20), [coroutines](https://github.com/Kotlin/kotlinx.coroutines/tree/1.7.3), [annotations](https://github.com/JetBrains/java-annotations/tree/23.0.0) and [Kotlin notice](third-party-licenses.md#kotlin-2220-notice). |
| Glide, DiskLruCache, GIF decoder and annotations | [Glide 4.16.0](https://github.com/bumptech/glide/tree/v4.16.0) includes multiple licenses. See the [Glide texts](third-party-licenses.md#glide-4160-and-its-components). |
| libsu, DexMaker and repackaged Dalvik DX | Apache 2.0. [libsu](https://github.com/topjohnwu/libsu/tree/6.0.0), [DexMaker](https://github.com/linkedin/dexmaker) and [Dalvik DX package](https://repo.maven.apache.org/maven2/com/jakewharton/android/repackaged/dalvik-dx/9.0.0_r3/). |
| Shizuku API, AIDL and shared library | [Shizuku API](https://github.com/RikkaApps/Shizuku-API) by RikkaW, [MIT license](third-party-licenses.md#shizuku-api). |
| Protocol Buffers for Java | [Protobuf v25.5](https://github.com/protocolbuffers/protobuf/tree/v25.5), [BSD-style terms and attribution](third-party-licenses.md#protocol-buffers-for-java). |
| ZXing core | [ZXing 3.5.3](https://github.com/zxing/zxing/tree/zxing-3.5.3), Apache 2.0 and [upstream notice](third-party-licenses.md#zxing-353-notice). |
| acme4j and jose4j | [acme4j](https://github.com/shred/acme4j) by Richard Körber and contributors, [jose4j](https://bitbucket.org/b_c/jose4j/) by Brian Campbell and contributors. Apache 2.0. |
| Bouncy Castle Java | [Bouncy Castle 1.87](https://www.bouncycastle.org/download/bouncy-castle-java/) by The Legion of the Bouncy Castle Inc. [MIT license](third-party-licenses.md#bouncy-castle-java-187). |
| SLF4J API | [SLF4J](https://www.slf4j.org/) by QOS.ch Sarl. [MIT license](third-party-licenses.md#slf4j-api-2017). |
| Google Play services Base, Basement, Nearby and Tasks | Google distributes these SDK artifacts under its own terms. See the [Android SDK terms](https://developer.android.com/studio/terms) and [component notices from the archives](third-party-licenses.md#google-play-services-component-notices). The project’s AGPL license does not relicense Google’s SDKs. |

The [Apache License 2.0](third-party-licenses.md#apache-license-20) applies to the components identified above. The [Gradle 8.13 wrapper](../gradle/wrapper/) is a build tool. Its JAR includes `META-INF/LICENSE`. Android Studio, the Android SDK, the JDK and the Kotlin compiler are external build tools.

## Resolved debug graph

The following list records selected versions from `:mobile:dependencies --configuration debugRuntimeClasspath`. It includes metadata, platform modules and transitive dependencies. Some classes are unused by the launcher. This list does not imply every service or feature is enabled.

| Group | Modules and selected versions |
| --- | --- |
| `androidx.activity` | `activity-ktx:1.8.2`, `activity:1.8.2` |
| `androidx.annotation` | `annotation-experimental:1.3.0`, `annotation-jvm:1.6.0`, `annotation:1.6.0` |
| `androidx.appcompat` | `appcompat-resources:1.6.1`, `appcompat:1.6.1` |
| `androidx.arch.core` | `core-common:2.2.0`, `core-runtime:2.2.0` |
| `androidx.cardview` | `cardview:1.0.0` |
| `androidx.collection` | `collection-ktx:1.1.0`, `collection:1.1.0` |
| `androidx.concurrent` | `concurrent-futures:1.1.0` |
| `androidx.constraintlayout` | `constraintlayout-solver:2.0.1`, `constraintlayout:2.0.1` |
| `androidx.coordinatorlayout` | `coordinatorlayout:1.1.0` |
| `androidx.core` | `core-ktx:1.12.0`, `core:1.12.0` |
| `androidx.cursoradapter` | `cursoradapter:1.0.0` |
| `androidx.customview` | `customview-poolingcontainer:1.0.0`, `customview:1.1.0` |
| `androidx.documentfile` | `documentfile:1.0.0` |
| `androidx.drawerlayout` | `drawerlayout:1.1.1` |
| `androidx.dynamicanimation` | `dynamicanimation:1.0.0` |
| `androidx.emoji2` | `emoji2-views-helper:1.2.0`, `emoji2:1.2.0` |
| `androidx.exifinterface` | `exifinterface:1.3.6` |
| `androidx.fragment` | `fragment-ktx:1.6.2`, `fragment:1.6.2` |
| `androidx.interpolator` | `interpolator:1.0.0` |
| `androidx.legacy` | `legacy-support-core-utils:1.0.0` |
| `androidx.lifecycle` | `lifecycle-common:2.6.2`, `lifecycle-extensions:2.2.0`, `lifecycle-livedata-core-ktx:2.6.2`, `lifecycle-livedata-core:2.6.2`, `lifecycle-livedata:2.6.2`, `lifecycle-process:2.6.2`, `lifecycle-runtime-ktx:2.6.2`, `lifecycle-runtime:2.6.2`, `lifecycle-service:2.6.2`, `lifecycle-viewmodel-ktx:2.6.2`, `lifecycle-viewmodel-savedstate:2.6.2`, `lifecycle-viewmodel:2.6.2` |
| `androidx.loader` | `loader:1.0.0` |
| `androidx.localbroadcastmanager` | `localbroadcastmanager:1.0.0` |
| `androidx.media` | `media:1.6.0` |
| `androidx.multidex` | `multidex:2.0.1` |
| `androidx.navigation` | `navigation-common-ktx:2.3.5`, `navigation-common:2.3.5`, `navigation-fragment-ktx:2.3.5`, `navigation-fragment:2.3.5`, `navigation-runtime-ktx:2.3.5`, `navigation-runtime:2.3.5`, `navigation-ui-ktx:2.3.5`, `navigation-ui:2.3.5` |
| `androidx.print` | `print:1.0.0` |
| `androidx.profileinstaller` | `profileinstaller:1.3.0` |
| `androidx.recyclerview` | `recyclerview:1.3.2` |
| `androidx.resourceinspection` | `resourceinspection-annotation:1.0.1` |
| `androidx.savedstate` | `savedstate-ktx:1.2.1`, `savedstate:1.2.1` |
| `androidx.startup` | `startup-runtime:1.1.1` |
| `androidx.tracing` | `tracing:1.0.0` |
| `androidx.transition` | `transition:1.3.0` |
| `androidx.vectordrawable` | `vectordrawable-animated:1.1.0`, `vectordrawable:1.1.0` |
| `androidx.versionedparcelable` | `versionedparcelable:1.1.1` |
| `androidx.viewpager2` | `viewpager2:1.1.0` |
| `androidx.viewpager` | `viewpager:1.0.0` |
| `com.github.bumptech.glide` | `annotations:4.16.0`, `disklrucache:4.16.0`, `gifdecoder:4.16.0`, `glide:4.16.0` |
| `com.github.topjohnwu.libsu` | `core:6.0.0` |
| `com.google.android.gms` | `play-services-base:18.5.0`, `play-services-basement:18.4.0`, `play-services-nearby:19.3.0`, `play-services-tasks:18.2.0` |
| `com.google.android.material` | `material:1.10.0` |
| `com.google.errorprone` | `error_prone_annotations:2.15.0` |
| `com.google.guava` | `listenablefuture:1.0` |
| `com.google.protobuf` | `protobuf-java:3.25.5` |
| `com.google.zxing` | `core:3.5.3` |
| `com.jakewharton.android.repackaged` | `dalvik-dx:9.0.0_r3` |
| `com.linkedin.dexmaker` | `dexmaker:2.28.3` |
| `dev.rikka.shizuku` | `aidl:13.1.5`, `api:13.1.5`, `shared:13.1.5` |
| `org.bitbucket.b_c` | `jose4j:0.9.7` |
| `org.bouncycastle` | `bcpkix-jdk18on:1.87`, `bcprov-jdk18on:1.87`, `bcutil-jdk18on:1.87` |
| `org.conscrypt` | `conscrypt-android:2.6.1` |
| `org.jetbrains.kotlin` | `kotlin-bom:1.8.22`, `kotlin-stdlib-common:2.2.20`, `kotlin-stdlib-jdk7:1.8.22`, `kotlin-stdlib-jdk8:1.8.22`, `kotlin-stdlib:2.2.20` |
| `org.jetbrains.kotlinx` | `kotlinx-coroutines-android:1.7.3`, `kotlinx-coroutines-bom:1.7.3`, `kotlinx-coroutines-core-jvm:1.7.3`, `kotlinx-coroutines-core:1.7.3` |
| `org.jetbrains` | `annotations:23.0.0` |
| `org.shredzone.acme4j` | `acme4j-client:2.16` |
| `org.slf4j` | `slf4j-api:2.0.17` |

## Checking the inventory

From a [prepared checkout](receiver-sources.md), run the following commands in PowerShell.

```powershell
.\gradlew.bat :mobile:dependencies --configuration debugRuntimeClasspath
.\gradlew.bat :mobile:assembleDebug
jar tf mobile/build/outputs/apk/debug/mobile-debug.apk | Select-String '(^lib/.*[.]so$|[.]wasm$|LICENSE|NOTICE|assets/ram-source[.]zip)'
```

If a version changes, compare the resolved graph and the APK files, then update the notices and source references before publishing the build. The Play services texts are indexed by byte offset and length in each Android archive’s `third_party_licenses.json` against `third_party_licenses.txt`. The [collected texts](third-party-licenses.md) preserve distinct entries and group duplicates.

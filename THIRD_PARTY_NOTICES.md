# Third-party notices

Home Dashboard itself is under the MIT licence (see [LICENSE](LICENSE)). The source repository contains no
third-party library code apart from the Gradle wrapper. A **built package** is different: it bundles the
libraries listed here, and the Windows package also bundles a Java runtime. If you pass a built package on,
these notices have to go with it. The build puts this file and `LICENSE` into the portable bundle and into the
Windows zip. It does not add them to the bare app folder that `createDistributable` leaves behind, nor to `.msi`
or `.deb` installers made with the Compose plugin's own tasks.

This is a list of components and licences, not legal advice.

**How this list was made.** The library list is the `runtimeClasspath` of the `:desktop` project as resolved by
Gradle (`gradlew :desktop:dependencies --configuration runtimeClasspath`), plus the two Linux native libraries
that `desktop/build.gradle.kts` adds to the portable bundle. It was compared with the `lib` folder of a
portable bundle built on Windows: 62 jars, of which 3 are this project (`core.jar`, `ui.jar`, `desktop.jar`)
and 59 are the third-party jars below. Licence names come from each library's own Maven POM file, or from the
licence file inside its jar where the POM names none (SLF4J). Versions change when the versions in
`build.gradle.kts` or `gradle.properties` change: run the command again and update this file.

## What each package contains

| Package | Gradle task | Third-party content |
|---|---|---|
| Portable bundle, `HomeDashboard-portable-<version>.tar.gz` | `:desktop:portableTar` | all 59 jars below. No Java runtime: it uses the Java installed on the computer. |
| Windows app folder and zip, `HomeDashboard-windows-x64-<version>.zip` | `:desktop:createDistributable`, `:desktop:windowsZip` | the same jars without the two Linux native libraries, plus a Java runtime, the Microsoft C and C++ runtime files that come with it, and the launcher (see "Java runtime") |

The portable bundle always holds the Skiko native libraries for Linux x64 and Linux arm64, plus the one for the
system it was built on (Windows x64 when built on Windows).

**File names.** The names below are those in the `lib` folder of the portable bundle. In the Windows package the jars
are in the `app` folder and every name has a hash added at its end: `jna-<version>.jar` is
`jna-<version>-<hash>.jar` there.

## Licence texts

| Licence | Full text |
|---|---|
| Apache License 2.0 | https://www.apache.org/licenses/LICENSE-2.0 , and in every package as `META-INF/AL2.0` inside `jna-<version>.jar` |
| MIT License (SLF4J) | `META-INF/LICENSE.txt` inside `slf4j-api-<version>.jar` and `slf4j-nop-<version>.jar`; https://www.slf4j.org/license.html |
| GNU LGPL 2.1 (the other choice for JNA) | `META-INF/LGPL2.1` inside `jna-<version>.jar`; https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html |
| Mozilla Public License 2.0 (Public Suffix List) | https://mozilla.org/MPL/2.0/ |
| BSD 3-Clause (Skia) and the licences of the other native components | the links in "Inside the Skiko native libraries" |
| GNU GPL 2 with the Classpath Exception (Java runtime) | `runtime/legal/java.base/LICENSE` in the Windows package; https://openjdk.org/legal/gplv2+ce.html |
| Microsoft licence terms (C and C++ runtime files in the Java runtime) | not open source and not in the package; the links in "Microsoft files in the Java runtime" |

## Libraries

### Kotlin standard library

Licence: Apache License 2.0. Project: https://github.com/JetBrains/kotlin

| Maven coordinates | Version |
|---|---|
| `org.jetbrains.kotlin:kotlin-stdlib` | 2.0.21 |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk7` | 1.9.24 |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk8` | 1.9.24 |

### kotlinx libraries (coroutines, serialization, datetime, io, atomicfu)

Licence: Apache License 2.0. Project: https://github.com/Kotlin

| Maven coordinates | Version |
|---|---|
| `org.jetbrains.kotlinx:atomicfu-jvm` | 0.23.2 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm` | 1.9.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-slf4j` | 1.9.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-swing` | 1.9.0 |
| `org.jetbrains.kotlinx:kotlinx-datetime-jvm` | 0.6.0 |
| `org.jetbrains.kotlinx:kotlinx-io-bytestring-jvm` | 0.5.4 |
| `org.jetbrains.kotlinx:kotlinx-io-core-jvm` | 0.5.4 |
| `org.jetbrains.kotlinx:kotlinx-serialization-core-jvm` | 1.7.3 |
| `org.jetbrains.kotlinx:kotlinx-serialization-json-jvm` | 1.7.3 |

### JetBrains annotations

Licence: Apache License 2.0. Project: https://github.com/JetBrains/java-annotations

| Maven coordinates | Version |
|---|---|
| `org.jetbrains:annotations` | 23.0.0 |

### Compose Multiplatform (JetBrains), based on Jetpack Compose (The Android Open Source Project)

Licence: Apache License 2.0. Project: https://github.com/JetBrains/compose-multiplatform

| Maven coordinates | Version |
|---|---|
| `org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose-desktop` | 2.8.4 |
| `org.jetbrains.compose.animation:animation-core-desktop` | 1.7.3 |
| `org.jetbrains.compose.animation:animation-desktop` | 1.7.3 |
| `org.jetbrains.compose.desktop:desktop-jvm` | 1.7.3 |
| `org.jetbrains.compose.foundation:foundation-desktop` | 1.7.3 |
| `org.jetbrains.compose.foundation:foundation-layout-desktop` | 1.7.3 |
| `org.jetbrains.compose.material:material-desktop` | 1.7.3 |
| `org.jetbrains.compose.material:material-icons-core-desktop` | 1.7.3 |
| `org.jetbrains.compose.material:material-ripple-desktop` | 1.7.3 |
| `org.jetbrains.compose.material3:material3-desktop` | 1.7.3 |
| `org.jetbrains.compose.runtime:runtime-desktop` | 1.7.3 |
| `org.jetbrains.compose.runtime:runtime-saveable-desktop` | 1.7.3 |
| `org.jetbrains.compose.ui:ui-desktop` | 1.7.3 |
| `org.jetbrains.compose.ui:ui-geometry-desktop` | 1.7.3 |
| `org.jetbrains.compose.ui:ui-graphics-desktop` | 1.7.3 |
| `org.jetbrains.compose.ui:ui-text-desktop` | 1.7.3 |
| `org.jetbrains.compose.ui:ui-tooling-preview-desktop` | 1.7.3 |
| `org.jetbrains.compose.ui:ui-unit-desktop` | 1.7.3 |
| `org.jetbrains.compose.ui:ui-util-desktop` | 1.7.3 |

### AndroidX libraries (The Android Open Source Project)

Licence: Apache License 2.0. Project: https://developer.android.com/jetpack/androidx

| Maven coordinates | Version |
|---|---|
| `androidx.annotation:annotation-jvm` | 1.8.0 |
| `androidx.arch.core:core-common` | 2.2.0 |
| `androidx.collection:collection-jvm` | 1.4.0 |
| `androidx.lifecycle:lifecycle-common-jvm` | 2.8.5 |
| `androidx.lifecycle:lifecycle-runtime-desktop` | 2.8.5 |
| `androidx.lifecycle:lifecycle-viewmodel-desktop` | 2.8.5 |

### Skiko (JetBrains): Kotlin bindings plus native libraries that contain Skia

Licence: Apache License 2.0 (Skiko); see "Inside the Skiko native libraries" below. Project: https://github.com/JetBrains/skiko

| Maven coordinates | Version |
|---|---|
| `org.jetbrains.skiko:skiko-awt` | 0.8.18 |
| `org.jetbrains.skiko:skiko-awt-runtime-linux-arm64` | 0.8.18 |
| `org.jetbrains.skiko:skiko-awt-runtime-linux-x64` | 0.8.18 |
| `org.jetbrains.skiko:skiko-awt-runtime-windows-x64` | 0.8.18 |

### Ktor (JetBrains)

Licence: Apache License 2.0. Project: https://github.com/ktorio/ktor

| Maven coordinates | Version |
|---|---|
| `io.ktor:ktor-client-core-jvm` | 3.0.3 |
| `io.ktor:ktor-client-okhttp-jvm` | 3.0.3 |
| `io.ktor:ktor-events-jvm` | 3.0.3 |
| `io.ktor:ktor-http-jvm` | 3.0.3 |
| `io.ktor:ktor-io-jvm` | 3.0.3 |
| `io.ktor:ktor-serialization-jvm` | 3.0.3 |
| `io.ktor:ktor-sse-jvm` | 3.0.3 |
| `io.ktor:ktor-utils-jvm` | 3.0.3 |
| `io.ktor:ktor-websocket-serialization-jvm` | 3.0.3 |
| `io.ktor:ktor-websockets-jvm` | 3.0.3 |

### OkHttp and Okio (Square)

Licence: Apache License 2.0; OkHttp also carries the Public Suffix List, see below. Project: https://github.com/lysine-dev/okhttp , https://github.com/lysine-dev/okio (both formerly under github.com/square)

| Maven coordinates | Version |
|---|---|
| `com.squareup.okhttp3:okhttp` | 4.12.0 |
| `com.squareup.okhttp3:okhttp-sse` | 4.12.0 |
| `com.squareup.okio:okio-jvm` | 3.9.1 |

### Java Native Access (JNA)

Licence: Apache License 2.0 or LGPL 2.1 or later, at your choice. Project: https://github.com/java-native-access/jna

| Maven coordinates | Version |
|---|---|
| `net.java.dev.jna:jna` | 5.19.1 |
| `net.java.dev.jna:jna-platform` | 5.19.1 |

### SLF4J (QOS.ch)

Licence: MIT License. Project: https://www.slf4j.org/license.html

| Maven coordinates | Version |
|---|---|
| `org.slf4j:slf4j-api` | 2.0.20 |
| `org.slf4j:slf4j-nop` | 2.0.20 |

## Inside the jars: things with their own terms

* **Public Suffix List** in `okhttp-<version>.jar` (`okhttp3/internal/publicsuffix/publicsuffixes.gz`), compiled
  from https://publicsuffix.org/list/ . Mozilla Public License 2.0. The notice is in the jar next to the file
  (`okhttp3/internal/publicsuffix/NOTICE`).
* **JNA native libraries** in `jna-<version>.jar` (`com/sun/jna/<platform>/`): the small `jnidispatch` library
  for many platforms, under the same choice of licences as JNA. JNA's own notice (`META-INF/LICENSE`) explains
  the choice. That native library is built with libffi, MIT licence; the jar has no separate notice for it, the
  text is in the JNA repository ([native/libffi/LICENSE](https://github.com/java-native-access/jna/blob/5.19.1/native/libffi/LICENSE)).

## Inside the Skiko native libraries

Each `skiko-awt-runtime-<platform>-<version>.jar` holds one native library (`libskiko-linux-x64.so`,
`libskiko-linux-arm64.so` or `skiko-windows-x64.dll`; the Windows jar also has the ICU data file `icudtl.dat`).
In the Windows package the library and the data file lie next to the jars instead, and that jar is empty.
JetBrains builds it from Skia together with the libraries Skia needs. **The Skiko jars carry no notice file for
those**, so this table was made by hand for Skiko 0.8.18:

| Component | Version | Platform | Licence | Text |
|---|---|---|---|---|
| Skia | m126 (6bfb13368b) | all | BSD 3-Clause | [LICENSE](https://github.com/JetBrains/skia/blob/6bfb13368b/LICENSE) |
| ICU | 74 | all | Unicode License V3 | [LICENSE](https://chromium.googlesource.com/chromium/deps/icu.git/+/364118a1d9da24bb5b770ac3d762ac144d6da5a4/LICENSE) |
| HarfBuzz | not stated | all | "Old MIT" licence | [COPYING](https://chromium.googlesource.com/external/github.com/harfbuzz/harfbuzz.git/+/b74a7ecc93e283d059df51ee4f46961a782bcdb8/COPYING) |
| libpng | 1.6.43 | all | PNG Reference Library License 2 | [LICENSE](https://skia.googlesource.com/third_party/libpng.git/+/ed217e3e601d8e462f7fd1e04bed43ac42212429/LICENSE) |
| libjpeg-turbo | 2.1.4 | all | IJG License, BSD 3-Clause, zlib License | [LICENSE.md](https://chromium.googlesource.com/chromium/deps/libjpeg_turbo.git/+/ed683925e4897a84b3bffc5c1414c85b97a129a3/LICENSE.md) (overview and the BSD text), [README.ijg](https://chromium.googlesource.com/chromium/deps/libjpeg_turbo.git/+/ed683925e4897a84b3bffc5c1414c85b97a129a3/README.ijg) (IJG, under "Legal issues"), [jsimdext.inc](https://chromium.googlesource.com/chromium/deps/libjpeg_turbo.git/+/ed683925e4897a84b3bffc5c1414c85b97a129a3/simd/nasm/jsimdext.inc) (zlib, at its top) |
| libwebp | not stated | all | BSD 3-Clause | [COPYING](https://chromium.googlesource.com/webm/libwebp.git/+/845d5476a866141ba35ac133f856fa62f0b7445f/COPYING) |
| zlib | 1.3.0.1 | all | zlib License | [LICENSE](https://chromium.googlesource.com/chromium/src/third_party/zlib/+/646b7f569718921d7d4b5b8e22572ff6c76f2596/LICENSE) |
| Expat | 2.5.0 | all | MIT License | [COPYING](https://chromium.googlesource.com/external/github.com/libexpat/libexpat.git/+/441f98d02deafd9b090aea568282b28f66a50e36/expat/COPYING) |
| Wuffs | not stated | all | Apache License 2.0 | [LICENSE](https://skia.googlesource.com/external/github.com/google/wuffs-mirror-release-c.git/+/e3f919ccfe3ef542cfc983a82146070258fb57f8/LICENSE) |
| FreeType | not stated | Linux | FreeType License (or GPL 2, at your choice) | [LICENSE.TXT](https://chromium.googlesource.com/chromium/src/third_party/freetype2.git/+/a46424228f0998a72c715f32e18dca8a7a764c1f/LICENSE.TXT) (overview), [FTL.TXT](https://chromium.googlesource.com/chromium/src/third_party/freetype2.git/+/a46424228f0998a72c715f32e18dca8a7a764c1f/docs/FTL.TXT) (FreeType License) |
| Adobe DNG SDK | not stated | Linux | DNG SDK License Agreement | [LICENSE](https://android.googlesource.com/platform/external/dng_sdk.git/+/c8d0c9b1d16bfda56f15165d39e0ffa360a11123/LICENSE) |
| piex | not stated | Linux | Apache License 2.0 | [LICENSE](https://android.googlesource.com/platform/external/piex.git/+/bb217acdca1cc0c16b704669dd6f91a1b509c406/LICENSE) |
| SPIRV-Cross | not stated | Windows | Apache License 2.0 | [LICENSE](https://chromium.googlesource.com/external/github.com/KhronosGroup/SPIRV-Cross/+/b8fcf307f1f347089e3c46eb4451d27f32ebc8d3/LICENSE) |
| D3D12 Memory Allocator (AMD) | not stated | Windows | MIT License | [LICENSE.txt](https://skia.googlesource.com/external/github.com/GPUOpen-LibrariesAndSDKs/D3D12MemoryAllocator.git/+/169895d529dfce00390a20e69c2f516066fe7a3b/LICENSE.txt) |

How it was made: Skiko 0.8.18 names the Skia build it uses
([gradle.properties](https://github.com/JetBrains/skiko/blob/v0.8.18/skiko/gradle.properties)), and that Skia
revision names the exact source of each library ([DEPS](https://github.com/JetBrains/skia/blob/6bfb13368b/DEPS)).
A library from that list is in the table if its name or version text was found in the native files, or, for the
D3D12 Memory Allocator, because the Windows build switches on the Direct3D part that needs it. The Skia version is
the one Skiko names; the other versions are the ones written in the native files; the licence names are from the
linked files. A library that leaves no readable trace could be missing. With another Skiko version the table has
to be made again.

Three of these licences ask for a credit line in the documentation of a binary copy:

* This software is based in part on the work of the FreeType Team (https://freetype.org/).
* This software is based in part on the work of the Independent JPEG Group.
* This product includes DNG technology under license by Adobe Systems Incorporated.

BSD, MIT and similar licences also ask that their text goes along with a binary copy. This file links to the
texts and does not repeat them: **if you publish a built package, add the linked texts to it.**

## Java runtime (Windows package only)

The Windows package contains a cut-down Java runtime in its `runtime` folder. It is made by `jlink` from
**the JDK that ran the build**, so its exact version and vendor are those of that JDK; the `runtime/release`
file in the package names the version. The build asks for a JDK 21, and the README suggests Eclipse Temurin 21.

* Licence of OpenJDK builds such as Eclipse Temurin: GNU General Public License version 2 **with the Classpath
  Exception**. The exception is what allows shipping the runtime together with an application under another
  licence.
* Modules included: `java.base`, `java.datatransfer`, `java.desktop`, `java.logging`, `java.management`,
  `java.naming`, `java.net.http`, `java.prefs`, `java.security.sasl`, `java.xml`, `jdk.crypto.ec`,
  `jdk.unsupported` (as found in a package built with Temurin 21.0.11).
* Full texts and the notices of the open-source code inside the runtime (zlib, ICU and Unicode data, FreeType,
  HarfBuzz, libpng, giflib, libjpeg, Little CMS, Mesa headers and others) are in the package under
  `runtime/legal/<module>/`: `LICENSE`, `ASSEMBLY_EXCEPTION`, `ADDITIONAL_LICENSE_INFO` and one `.md` file per
  component. The Microsoft files in the same runtime are not mentioned there; they have their own section below.
* Source code of the runtime: the vendor of the JDK you built with publishes it (for Temurin:
  https://adoptium.net/temurin/ and https://github.com/adoptium/jdk21u). If you hand out the Windows package,
  say which JDK you built it with.
* "Java" and "OpenJDK" are trademarks of Oracle; "Eclipse Temurin" is a trademark of the Eclipse Foundation.
  This project is not affiliated with either.

The launcher `HomeDashboard.exe` in the Windows package is the application launcher that the JDK's `jpackage`
tool generates; it comes from the same JDK and is covered by the same licence and notices.

### Microsoft files in the Java runtime

A JDK for Windows brings Microsoft's C and C++ runtime along, and `jlink` copies it into `runtime/bin`. In a
package built with Temurin 21.0.11 these are 49 files, (c) Microsoft Corporation:

| Component | Files in `runtime/bin` |
|---|---|
| Microsoft Visual C++ runtime (Visual Studio 2022) | `msvcp140.dll`, `vcruntime140.dll`, `vcruntime140_1.dll` |
| Universal C Runtime (Windows SDK) | `ucrtbase.dll` and 45 files named `api-ms-win-*.dll` |

They are not open source, and no licence text for them is in the package. Microsoft lets holders of a valid
Visual Studio or Windows SDK licence pass them on, unchanged and together with a program, under the terms of that
licence:

* [Distributable code for Visual Studio 2022](https://learn.microsoft.com/en-us/visualstudio/releases/2022/redistribution),
  section "Visual C++ Runtime Files".
* [Windows SDK redist lists](https://learn.microsoft.com/en-us/legal/windows-sdk/redist). The list of October 2024
  names `ucrtbase.dll` and 40 of the 45 `api-ms-win` files; `core-console-l1-2-0`, `core-fibers-l1-1-0`,
  `core-fibers-l1-1-1`, `core-kernel32-legacy-l1-1-1` and `core-sysinfo-l1-2-0` are not on it.
* [Universal CRT deployment](https://learn.microsoft.com/en-us/cpp/windows/universal-crt-deployment), section
  "Local deployment". Windows 10 and later have the Universal C Runtime built in.

If you publish a Windows package, check that these terms cover you.

## Not in any package

* The Gradle wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`) is in the source repository
  only. Apache License 2.0, https://gradle.org/ .
* Build-time tools (the Kotlin compiler, the Compose compiler plugin, Gradle plugins) and the test libraries are
  not part of a package.
* Weather data, radar pictures, maps and news are fetched at run time and are not software. Their terms are
  in the Credits section of the [README](README.md#credits).

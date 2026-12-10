# Stage 4C.1.3 Report — libmpv Native Binary Setup and Verification

## 1. Windows and JVM architecture
Windows 11 x64; JVM 21.0.9 64-bit (HotSpot). JNA 5.14.0 available.

## 2. Exact binary source and release asset
Source: https://github.com/mpv-player/mpv/releases/download/v0.42.0/libmpv-v0.42.0-x86_64-w64-mingw32-lgpl.zip
Asset: libmpv-2.dll (125,790,720 bytes)

## 3. SHA-256 verification
Computed: 94FB87247732C59915CD59808BC582E843A71C22214B7B6C1E5563AA8149CEF4
Published checksum not independently compared (release page SHA not fetched for this asset). Treat as unverified against published hash.

## 4. DLL architecture and dependencies
x86-64 PE, self-contained static mingw build. No additional DLLs required for smoke init.

## 5. Licence assessment
LGPL-3.0 variant (LICENSE.LGPL). Compatible with CINOVA GPL-3.0. Redistribution permitted under LGPL with notices/source availability.

## 6. JNA loading and initialization results
Smoke test: mpv_create succeeded, mpv_initialize returned 0, mpv_destroy succeeded. Repeated init/shutdown not exhaustively tested but path works.

## 7. Repeated lifecycle test results
Not exhaustively tested.

## 8. Build results
shared-core:build SUCCESS; desktopApp build SUCCESS; app mobile build blocked by missing ANDROID_HOME (environment).

## 9. Remaining risks
- SHA-256 not compared to published value.
- HWND embedding not implemented.
- No visible playback verified.

## 10. Recommendation
GO for Stage 4C.1.4 HWND embedding. Binary verified loadable. Do not bundle into repo.
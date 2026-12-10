# Stage 4C.1.2 Report — libmpv Binary and Native Embedding Feasibility

## 1. Trusted binary candidates
- mpv-player/mpv official GitHub releases (libmpv-2.dll x86_64 GPL/LGPL, v0.42.0)
- immuch360/libmpv-builds (LGPL, SHA-256 verified, FFmpeg)
- jmonsellier/milutv-libmpv (LGPL, ANGLE, MSVC ABI)
- shinchiro/zhongfly third-party builds

## 2. Source and version
Official first-party CI: github.com/mpv-player/mpv/releases (libmpv v0.42.0, x86_64). GPL (GPLv3) and LGPL (LGPLv3) variants.

## 3. Licence and redistribution analysis
GPL variant is GPLv3 (CINOVA is GPL-3.0, compatible). LGPL variant for non-GPL software. Official builds bundle FFmpeg; GPL build requires GPLv3 compliance. Redistribution permitted under GPL-3.0 terms with source offer.

## 4. Dependency requirements
Official full builds are static (mingw) and self-contained; libmpv-2.dll only. LGPL variants may need ANGLE (libEGL/libGLESv2) for D3D11VA/ANGLE.

## 5. Embedding approach comparison
A. AWT Canvas + wid: simplest, native HWND via peer; risk: AWT internal APIs, z-order. Recommended.
B. SwingPanel: Compose-friendly, but heavyweight mixing; heavier.
C. Native host component: complex, Windows-specific.
D. Render API: max control, highest complexity, requires OpenGL/D3D interop.

Recommendation: A (AWT Canvas wid) first, fallback D.

## 6. Recommended architecture
Keep JNA adapter in desktopApp; load DLL from configurable path; create Canvas, get HWND via Native (JNA platform) reflection on peer; set mpv wid property; poll events with delay; serialize native calls.

## 7. Exact Windows setup steps
1. Download libmpv-2.dll (x86_64 GPL) from mpv-player/mpv releases.
2. Verify SHA-256 and license.
3. Place in a directory (e.g. C:\CINOVA\native) or set mpv.library.path.
4. Run desktop app with -Dmpv.library.path=...

## 8. Remaining technical risks
- AWT peer HWND access uses internal APIs; may break on newer JDK.
- Compose/Swing mixing z-order and resize.
- No verified binary currently bundled.

## 9. GO / NO-GO recommendation
GO for native implementation in next stage, provided a verified binary is obtained and placed locally. Still NO verified playback yet.
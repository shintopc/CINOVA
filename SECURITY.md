# Security Policy

## Supported versions

Only the latest release on [CINOVA GitHub Releases](https://github.com/shintopc/CINOVA/releases)
receives fixes. Official releases verify APK checksums and release signing certificates before updating.

## Reporting a vulnerability

Please **do not open a public issue**. Use GitHub's private vulnerability reporting:
[Report a vulnerability](https://github.com/shintopc/CINOVA/security/advisories/new).

Include the app version, Android version, steps to reproduce, and impact.

## Scope

In scope: the CINOVA app (`com.shintopc.cinova`), its in-app updater, local cast proxy/subtitle HTTP endpoints,
and repository release workflows. Out of scope: third-party playlists, stream hosts, and user-installed extensions.

## Verifying a download

Before publishing signed releases from `shintopc/CINOVA`, configure CINOVA's own release keystore and place its
64-character SHA-256 certificate digest in `.github/release-signing-cert.sha256` (never reuse upstream keys).
Verify downloaded release APKs using:

```bash
apksigner verify --print-certs CINOVA-v<version>.apk
sha256sum -c SHA256SUMS.txt
```

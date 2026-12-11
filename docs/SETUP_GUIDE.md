# CINOVA Setup Guide

Follow these steps to set up CINOVA on your Android phone, tablet, or Android TV.

---

## 1. Initial Application Setup
1. Install and launch **CINOVA**.
2. On the **Who's watching?** screen, choose the default profile or create profiles for family members.
3. Grant media storage permissions if you want to play local videos and music stored on your device.
4. *(Optional)* Grant local-network / notification permissions when prompted so Chromecast/DLNA discovery and background casting controls work smoothly.

## 2. How to Add Repositories Manually
CINOVA does not ship media files or streams. You choose which public repositories to connect:
1. Open **Settings → Add Source** (or **Market** from Home).
2. Choose the repository type (**CloudStream**, **Stremio**, **Aniyomi**, **Mihon**, or **JavaScript / Mangayomi**).
3. Tap **Add** next to your repositories and paste the repository URL (e.g. `repo.json`, `index.min.json`, `index.json`, or `manifest.json` for Stremio).
4. Alternatively, browse the built-in **Discover** list in Add Source to add community repositories with one tap.

## 3. How to Install Extensions Manually
1. Open **Settings → My Sources** (or **Extensions**).
2. Select an added repository and browse its **Available** extensions.
3. Tap the **Download / Install** icon next to the extensions you want to use.
4. Tap **Trust** when prompted to allow an extension to run.
5. Open **Videos → Online** (or **Search**) to start browsing and watching.

## 4. How to Configure the Application
- **Profiles & Parental Controls**: Open **Settings → Profiles** to set a PIN or device lock on your main profile, configure content filters per profile, or switch profiles using **Sign out & switch profile**.
- **Network / DNS**: If your ISP blocks a source, open **Settings → Network** and enable **DNS-over-HTTPS (DoH)**.
- **Player & Subtitles**: Open **Settings → Video Player** to adjust swipe gestures, Picture-in-Picture on Back press, and subtitle appearance.
- **IPTV / Live TV**: Open **Videos → Live TV**, tap **Tools → Playlists**, and add an M3U URL or local `.m3u` file.

## 5. Using Available Features
- **Direct Search**: Tap the top-bar **Search** icon to search across installed online extensions immediately.
- **Favourite Channels**: In **Videos → Live TV**, tap the star icon on any channel to save it, then use the **Favourites** chip to filter your saved channels.
- **Chromecast / DLNA**: Tap the **Cast** icon in the player to cast to your TV; playback continues even when your phone screen locks.
- **Backups**: Open **Settings → Backup & Restore** to export or restore your profiles, history, playlists, and favourites.

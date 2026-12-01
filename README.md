# Light Explorer

Lightweight Android file manager (Kotlin + XML Views, minSdk 24, dark theme).

## Download the APK
Every push to `main` builds the APK and publishes it under **Releases**.
Pick `arm64-v8a` for most modern phones, `armeabi-v7a` for older 32-bit devices.

## Build locally
```bash
gradle assembleRelease
```

## Features
- Browse internal storage and SD card, list or grid view, search, categories (Images, Videos, Audio, Documents, APKs, Downloads)
- Multi-select copy, move, rename, delete, zip, unzip and share
- Text viewer, image viewer, and APK install through the system installer
- Network: FTP, FTPS, SMB (Windows share) and WebDAV, with download and upload

> Connection passwords are stored in app preferences on the device. Use a dedicated account where possible.

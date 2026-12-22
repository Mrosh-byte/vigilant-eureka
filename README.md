# InboxSort — Offline SMS Organizer (Android)

A privacy-first Android SMS app built with **Kotlin + Jetpack Compose + Material 3** designed to replace Microsoft SMS Organizer.

## What's Included (v1.2.0)
- **Auto-Categorization (`SmsClassifier.kt`)**: Sorts SMS into **Personal**, **Transactions**, **OTPs**, and **Promos** offline (including Indian DLT headers like `VM-HDFCBK`, `AD-SBIINB`, `AX-ICICIB`).
- **Dual-SIM Awareness & Reply Selection**:
  - Reads each message's `sub_id` and displays a **SIM 1 / SIM 2** badge on threads, message bubbles, and incoming notifications.
  - Shows **Reply with SIM 1 / SIM 2** chips above the message composer, automatically defaulting to the SIM that received the last message in that thread.
- **Google Drive Backup & Restore**:
  - Saves `inboxsort_backup.json` privately in your Google Drive hidden **`appDataFolder`** (SMS messages, preferences, and theme settings).
  - Deduplicates on restore so existing messages are never duplicated.
  - Access via the **Cloud** icon in the top bar.
- **Themes & Customizable Palettes**:
  - Switch between **System**, **Light**, **Dark**, and **Liquid Glass** (frosted translucent cards over an ambient gradient backdrop).
  - Pick from 6 preset palettes (**Emerald**, **Ocean**, **Violet**, **Sunset**, **Rose**, **Slate**) or mix any custom color with the built-in **RGB Accent Mixer** (`Palette` icon in the top bar).
- **One-Tap Copy OTP**, **Monthly Finance Summary** (`Rs. / INR / ₹`), and **OTP Auto-Clean** (24h / 3d / 7d).

## How to Build the `.apk`

### Option 1: Build in Android Studio (on your PC/laptop)
1. Unzip `InboxSort-Android-Project.zip`.
2. Open the `InboxSort` folder in **Android Studio** (Ladybug or newer recommended).
3. Wait for Gradle sync to finish.
4. Click **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
5. Install `app/build/outputs/apk/debug/app-debug.apk` on your phone.

### Option 2: Build the `.apk` in the Cloud with GitHub Actions
1. Push/upload the unzipped `InboxSort` files to a private GitHub repository.
2. Open **Actions → Build Debug APK → Run workflow**.
3. Download **`InboxSort-debug-apk`** from **Artifacts**, unzip, and install `app-debug.apk`.

## One-Time Setup for Google Drive Backup
Because Google Sign-In verifies your app's signing certificate, enable it once for your own build:
1. Open [Google Cloud Console](https://console.cloud.google.com/) and create a project.
2. Go to **APIs & Services → Library** and enable **Google Drive API**.
3. Go to **OAuth consent screen**, choose **External**, fill the app name (`InboxSort`), and add your Gmail address as a **Test user**.
4. Go to **Credentials → Create Credentials → OAuth client ID → Android**:
   - **Package name**: `com.inboxsort.sms`
   - **SHA-1 certificate fingerprint**: run `keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android` on your PC (or from your signing keystore) and paste the SHA-1.
5. Re-install/open InboxSort, tap the **Cloud** icon, and sign in with your Google account.

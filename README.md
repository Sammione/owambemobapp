# OwambeFit Android app

A small Android app that opens the OwambeFit website (https://owanbeapp.vercel.app) full screen.

- Photo uploads use the phone's gallery
- WhatsApp, phone and email links open in their own apps
- Back button goes to the previous page; pull down to refresh; offline screen

Website changes show in the app automatically; a new APK is only needed when this app code changes.

## Download

Latest APK: https://github.com/Sammione/owambemobapp/releases/latest/download/OwambeFit.apk

## Build

Every push to `main` builds the APK with GitHub Actions and attaches it to a new release.
To build locally (JDK 17 + Android SDK): `gradle assembleRelease`

The site URL is set in `app/build.gradle` (`SITE_URL`).

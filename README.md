# OwambeFit Android app

A small Android app that opens the OwambeFit website (https://owanbeapp.vercel.app) full screen.

- Photo uploads: take a photo with the camera or pick from the gallery
- WhatsApp, phone and email links open in their own apps; links to other websites open in the browser; Paystack (and the bank's checks) stays in the app
- Back closes an open basket or support panel, then goes to the previous page
- No pull-to-refresh, so scrolling inside a panel never reloads the page
- Stays upright, no accidental zoom, and the phone's font size can't break the layout
- Opening screen and loading bar
- If a page won't load, the app retries quietly, says what is wrong with a short code, and opens by itself when it can
- Follows the phone's light or dark setting

Website changes show in the app automatically; a new APK is only needed when this app code changes.

## Download

Latest APK: https://github.com/Sammione/owambemobapp/releases/latest/download/OwambeFit.apk

## Build

Every push to `main` builds the APK with GitHub Actions and attaches it to a new release.
Before releasing, it opens the app on an emulated phone (`.github/try-app.sh`); a failed check stops the release.
To build locally (JDK 17 + Android SDK): `gradle assembleRelease`

The site URL is set in `app/build.gradle` (`SITE_URL`).

## Signing (do this once)

GitHub makes a new debug key for every build, so without a fixed key a new APK won't install over
the old one. The OwambeFit key is a PKCS12 file with the alias `owambefit` (store and key share one
password). Keep it safe and backed up: if it's lost, updates stop working.

Add these in GitHub under **Settings > Secrets and variables > Actions**:

- `ANDROID_KEYSTORE_B64`: the key file in base64 (`base64 -i owambefit-release.p12`)
- `ANDROID_KEYSTORE_PASSWORD`: its password

Never commit the key file.

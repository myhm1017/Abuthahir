# Cooldown: app blocker for Android

Lock chosen apps (trading apps, social media, anything) until a time you pick.
Once locked there is **no unlock button**. Apps open again automatically when the timer ends.

## Features
- Pick apps from a searchable list of everything installed.
- Choose how long: 1 hour, 4 hours, rest of today, until tomorrow at a set time, or any date and time.
- Opening a locked app sends you to the home screen and shows a countdown.
- Locks end on their own when the time is up.
- Locks can be extended (lock the same app again for longer) but never shortened.
- **Tamper protection** (on by default): while anything is locked, the Settings and uninstall screens
  for Cooldown are closed as soon as they open. It can only be switched off when nothing is locked.
- Changing the phone's clock forward doesn't end a lock early. This is detected while the phone is on; keep
  *Automatic date & time* turned on.
- No ads, no internet permission, no tracking. Everything stays on the phone.

## Install
1. Copy `app-release.apk` to your phone and open it. Allow "Install unknown apps" for your file manager or browser if asked.
2. Open **Cooldown** and tap **Open settings**. Go to *Installed apps* (or *Downloaded apps*) → **Cooldown** and turn it on.
   - If the switch is greyed out ("Restricted setting"), open **App info** for Cooldown → ⋮ menu (top right) →
     **Allow restricted settings**, then turn it on again.
3. Tap **Lock apps**, select your apps, choose a time, and tap **Lock in**.

Samsung, Xiaomi and some other phones: also set Cooldown's battery usage to *Unrestricted*, so the
system doesn't stop the blocking service.

## Limits (honest)
Android doesn't let a normal app be completely impossible to bypass. Booting into *Safe mode*,
using a computer with `adb`, or factory-resetting the phone would get around it. For stopping
in-the-moment impulses (one more trade, a revenge trade) it works well.

## Build it yourself
Requires JDK 17+ and the Android SDK (platform 35).

```bash
cd cooldown-app
echo "sdk.dir=/path/to/Android/sdk" > local.properties
./gradlew assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

The release build is signed with the standard debug key, so it installs directly for personal use.

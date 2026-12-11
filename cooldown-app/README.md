# Cooldown: app blocker for Android

Lock chosen apps (trading apps, social media, anything) until a time you pick.
Once locked there is **no unlock button**. Apps open again automatically when the timer ends.

## Features
- Pick apps from a searchable list of everything installed.
- Choose how long: 1 hour, 4 hours, rest of today, until tomorrow at a set time, or any date and time.
- Opening a locked app covers it with a lock page and a live countdown.
- Locks end on their own when the time is up. If the lock page is open at that moment, it switches
  to "Unlocked" with an **Open** button.
- Locks can be extended (lock the same app again for longer) but never shortened.
- **Tamper protection** (on by default, can only be switched off when nothing is locked): while
  anything is locked, Cooldown's on/off switch in Accessibility settings and the "Force stop?"
  confirmation for Cooldown are closed as soon as they appear.
- No ads, no internet permission, no tracking. Everything stays on the phone.

## Safety guarantees
- **A lock never lasts longer than the time you chose.** With automatic date & time on, the lock
  ends at the earlier of the phone clock and an internal timer, so a network time correction can
  never make it longer.
- **Changing the clock by hand doesn't end a lock early** while the phone stays on: the countdown
  uses the phone's uptime clock, which can't be changed. After a reboot the uptime clock restarts,
  so the normal clock is used from then on.
- **Uninstalling Cooldown always works, even in the middle of a lock**, and instantly releases
  every app. Cooldown changes nothing else on the phone: no system settings, no device admin, no
  backups (locks are never copied to a new phone). Remove the app and everything is back to normal.

## Install
1. Copy `release/Cooldown.apk` to your phone and open it. Allow "Install unknown apps" for your
   file manager or browser if asked.
2. Open **Cooldown** and tap **Open settings**. Go to *Installed apps* (or *Downloaded apps*) →
   **Cooldown** and turn it on.
   - If the switch is greyed out ("Restricted setting"), open **App info** for Cooldown → ⋮ menu (top right) →
     **Allow restricted settings**, then turn it on again.
3. Tap **Lock apps**, select your apps, choose a time, and tap **Lock in**.

Samsung, Xiaomi and some other phones: also set Cooldown's battery usage to *Unrestricted*, so the
system doesn't stop the blocking service.

## Tested on an Android 11 emulator
- Locked app is covered by the lock page; Back goes to the home screen; unlocked apps open normally.
- Uninstalling during an active lock works, removes the accessibility service and lets the locked app open.
- Unit tests for the timer rules (expiry, clock changes, reboot): `./gradlew testReleaseUnitTest`.

## Limits (honest)
Android doesn't let a normal app be completely impossible to bypass, and Cooldown deliberately
keeps uninstall as an emergency exit. Booting into *Safe mode* or using a computer with `adb` also
gets around it. Tamper protection recognises English system screens; on a phone set to another
language it may not catch them. For stopping in-the-moment impulses (one more trade, a revenge
trade) it works well.

## Build it yourself
Requires JDK 17+ and the Android SDK (platform 35).

```bash
cd cooldown-app
echo "sdk.dir=/path/to/Android/sdk" > local.properties
./gradlew testReleaseUnitTest assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

The release build is signed with the standard debug key, so it installs directly for personal use.

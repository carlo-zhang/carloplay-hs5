# Hongqi HS5 integration test

Run these checks while the vehicle is parked. Keep the original phone-link app available so the
head unit can be returned to its known-good state if a vendor service needs to be restarted.

## 0. Build and install

The installable car-test build requires a private, external authentication directory. Do not copy
that directory into the repository:

```sh
DIPLAY_AUTH_ASSETS_DIR=/absolute/path/to/auth-assets \
  ./tools/docker-build-android.sh

adb uninstall com.shihab.diplay.hudtest  # remove the older generic test build, if installed
adb install -r carlocar.apk
adb shell am start -n com.shihab.diplay/com.shilapi.xcertplay.DiPlayActivity
```

The directory must contain `offline-mfi/identity.pk8` and `offline-mfi/certificate.p7b`. A UI/ABI
test package can instead be built with `DIPLAY_SOURCE_ONLY=1`, but it deliberately cannot complete
CarPlay authentication and must not be treated as a vehicle-ready package.

The Docker image runs as `linux/amd64`, and the APK advertises both x86 and x86_64 (as well as ARM)
even when the development Mac uses Apple silicon. The package remains `com.shihab.diplay` and the
launcher label is **CarloCar**. It does not occupy or depend on the firmware-reserved
`ltd.qisi.androidauto` media-source entry.

### Where CarloCar appears on the HS5

The actual HOME in the supplied HS5 firmware is `ltd.qisi.navi/.activity.MainActivity`, not the
otherwise present Android `CarLauncher.apk`. Qisi's right-hand 3-by-4 function grid is fixed and
does not enumerate arbitrary `MAIN + LAUNCHER` activities. Consequently, successful installation
does not imply that a new icon will appear in that grid.

CarloCar no longer exports the firmware-reserved media browser service. Music metadata and
transport buttons use CarloCar's ordinary Android `MediaSession`; HS5 steering-wheel buttons use
Qisi's hard-key listener directly. This avoids changing an OEM package or platform signature.

Verify the install and service independently of the fixed grid:

```sh
adb shell am start -n com.shihab.diplay/com.shilapi.xcertplay.DiPlayActivity
adb shell dumpsys package com.shihab.diplay | grep -E \
  'DiPlayActivity|enabled='
```

The first command must open CarloCar. The fixed **手机互联** icon may still continue to launch the
factory Carlink component; changing that icon's routing is a separate launcher integration. Do not
modify or flash `system.img` merely to replace it: the stock image uses verified boot and a failed
signature/AVB rebuild can leave the head unit unbootable.

### Settings navigation

The settings home opens seven car-sized second-level pages: connection/startup, main display,
instrument cluster/HUD, audio routing, steering-wheel keys, permissions, and general/about. Check
that Back returns to the category list and preserves saved values. Learned-key controls require the
**CarloCar wheel keys** accessibility service; HS5 previous/next, phone and Siri keys continue to
use the direct Qisi listener and do not depend on accessibility.

## 1. Android 9 wireless hotspot

1. In **Connection setup**, enable wireless and choose **Built-in car hotspot**. Android 9 does
   not use the Wi-Fi Direct mode.
2. Enter exactly the same hotspot name and password shown by the HS5 vehicle settings. Prefer the
   original 5 GHz setting; leave the channel on Auto unless the car shows a fixed channel.
3. In CarloCar settings, turn on **Automatically turn on the car hotspot**. On a detected HS5 this
   uses Qisi's original network manager and does not ask for ADB hotspot authorization.
4. Turn the hotspot off in vehicle settings, close CarloCar, then open it again. Expected log:
   `DiPlay-Hongqi-Hotspot: openAP accepted=true`, followed by `Car hotspot is on`.
5. Pair the iPhone with the car Bluetooth, select it in CarloCar and connect wirelessly. The iPhone
   should join the HS5 hotspot while retaining mobile data for internet access.
6. If automatic startup is rejected, **Open car hotspot settings** must open the HS5 “车辆设置”
   app. Turn the hotspot on manually and retry; include the `DiPlay-Hongqi-Hotspot` log in feedback.

The app never replaces the HS5 hotspot name/password/band and never turns the hotspot off.

## 2. Capture one clean log

```sh
adb logcat -c
adb logcat -v threadtime | rg 'DiPlay-Hongqi-HUD|DiPlay-Hongqi-Hotspot|xcertplay-usb|CarPlay|AirPlay|Siri'
```

Keep this terminal running during every test and save the complete output when a failure occurs.

## 3. CarPlay and HUD reconnect

1. Connect the iPhone and start a route with at least two turns.
2. Confirm that the center screen remains interactive and the HS5 HUD/instrument shows the next
   road, maneuver and distance.
3. Interrupt only the phone transport for 10 seconds, then restore it.
4. Expected: DiPlay reconnects without an app or head-unit restart. The HUD service retries every
   two seconds when its Binder is unavailable and republishes the last valid route after recovery.
5. Repeat once by leaving and returning to DiPlay without killing its process.

## 4. Long-running cluster video

1. Keep the instrument map active for at least 35 minutes, then repeat for longer than 70 minutes.
2. Expected log every 30 seconds: `cluster health: requesting preventive keyframe`.
3. Expected log every ten minutes: `periodic cluster decoder refresh` followed by a new first-frame
   message. A short blank is acceptable; tiling, green blocks or a required phone reconnect are not.
4. If corruption still appears, record the exact elapsed time and the preceding 60 seconds of log.
   That distinguishes a decoder reference-frame failure from a Surface/display failure.

## 5. Steering-wheel Siri button

The physical HS5 keys are registered through `QisiSystemService` while a CarloCar session exists.
The expected log is `DiPlay-Hongqi-Wheel: HS5 hard-key service connected; registered=true`.
First verify the fallback Android input path:

```sh
adb shell input keyevent 231
```

Key code 231 is `KEYCODE_VOICE_ASSIST`, the same code handled by the factory HS5 `Carlink.apk`.
Expected: Siri opens on the connected iPhone. Then press the physical voice key and compare the log.
The physical previous/next keys use the direct Qisi listener and CarPlay HID. ADB smoke tests for
the fallback Android media-session route are:

```sh
adb shell input keyevent 85  # play/pause
adb shell input keyevent 87  # next
adb shell input keyevent 88  # previous
```

If the direct listener does not register, capture the `DiPlay-Hongqi-Wheel` log. The analysed HS5
Y22 service registers keys 88, 87, 5, 259 and 110 using temporary listener transactions 12/13.

## 6. Media and navigation audio

1. Open **Settings > Audio routing**.
2. Select and preview **Media audio stream** and **Navigation audio stream** separately. Values
   1–20 are legacy/vendor Android stream IDs; 0 uses automatic routing.
3. Choose the two HS5 outputs that respond to the intended physical volume controls, reconnect,
   play music and trigger repeated navigation prompts.
4. Expected: both are carried by the CarPlay session but use separate Android tracks/focus paths,
   and changing navigation volume does not change the stored media volume.

Record the two working HS5 stream numbers. They can become an automatic Hongqi preset after the
mapping has been reproduced on the vehicle.

## 7. Phone button

With the iPhone connected, test an incoming call and an active call while parked:

```sh
adb shell input keyevent 5  # HS5 combined call key: CarPlay Hook Switch (answer/end)
adb shell input keyevent 6  # explicit end-call key: CarPlay Drop
```

Expected: key 5 answers the incoming call and ends the active call; key 6 ends it. Then repeat with
the physical steering-wheel phone button. While idle, a short press opens the CarPlay phone page;
during ringing/call audio it sends Hook Switch, and a long press sends Drop.

## 8. HVAC voice control status

Do not test HVAC writes yet. The firmware exposes the necessary Qisi ATC controls, but DiPlay does
not currently accept Siri/Shortcut commands or enforce an HVAC command allowlist. Add and validate
authentication, range checks and a parked-only commissioning mode before enabling vehicle writes.

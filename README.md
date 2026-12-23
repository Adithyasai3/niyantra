# Niyantra + Chaabi box

A phone-distraction blocker where the phone is the lock and a box in another room is the key.

To unlock early, you walk to the Chaabi box (an ESP32), press UNLOCK, stay beside it for 5 minutes, and press UNLOCK again.

| Folder | What it is |
|---|---|
| `chaabi_box/` | ESP32 firmware (Arduino) |
| `android/` | Android app (Kotlin, Jetpack Compose) |

## Box wiring

| Part | ESP32 pin |
|---|---|
| OLED SDA / SCL | 21 / 22 |
| UNLOCK, CANCEL, PAIR buttons (other leg to GND) | 13, 14, 27 |
| Buzzer + | 25 |
| Red, green, blue LED (each through a resistor) | 26, 32, 33 |

Open `chaabi_box/chaabi_box.ino` in Arduino IDE, choose **DOIT ESP32 DEVKIT V1**, and upload. It needs the Adafruit SSD1306 and Adafruit GFX libraries.

## Android app

Needs JDK 21 and the Android SDK. Set `sdk.dir` in `android/local.properties`, connect a phone with USB debugging on, then:

    cd android
    gradlew installDebug

Run the tests with `gradlew testDebugUnitTest`.

## How the unlock is protected

- The app keeps its own timer, so a box cannot skip the wait.
- Bluetooth signal strength is checked every second. Walking away resets the wait.
- The box answers a random challenge with HMAC-SHA256, using a secret shared when pairing.

Inspired by Brick, a commercial NFC tag that locks apps.

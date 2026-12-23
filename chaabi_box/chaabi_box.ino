// Chaabi box firmware - Niyantra project
// Board: DOIT ESP32 DEVKIT V1 | Libraries: Adafruit SSD1306, Adafruit GFX
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLE2902.h>
#include <Wire.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <Preferences.h>
#include "mbedtls/md.h"

#define SERVICE_UUID "7a1c0001-4b2e-4d8a-9f10-6e3c2b1a0001"
#define CHAR_UUID    "7a1c0002-4b2e-4d8a-9f10-6e3c2b1a0001"

const int BTN_UNLOCK = 13, BTN_CANCEL = 14, BTN_PAIR = 27;
const int BUZZER = 25, LED_RED = 26, LED_GREEN = 32, LED_BLUE = 33;

Adafruit_SSD1306 display(128, 64, &Wire, -1);
Preferences prefs;
BLECharacteristic *ch;

volatile bool connected = false;
String secretKey;              // 32 hex chars, made once, kept in flash
String modeText = "No phone";  // from STATUS message
long minsLeft = 0, streak = 0;

enum State { IDLE, COUNTING, READY };
volatile State state = IDLE;
volatile unsigned long countEnd = 0;

// ---------- helpers ----------
void beep(int ms) { digitalWrite(BUZZER, HIGH); delay(ms); digitalWrite(BUZZER, LOW); }

void leds(bool r, bool g, bool b) {
  digitalWrite(LED_RED, r);
  digitalWrite(LED_GREEN, g);
  digitalWrite(LED_BLUE, b);
}

void send(const String &msg) {
  if (!connected) return;
  ch->setValue(msg.c_str());
  ch->notify();
  // Never print the pairing secret
  Serial.println(msg.startsWith("PAIR:") ? String("-> PAIR (secret hidden)") : "-> " + msg);
}

String hmacHex(const String &msg) {  // HMAC-SHA256(secretKey, msg) as hex
  byte out[32];
  mbedtls_md_context_t ctx;
  mbedtls_md_init(&ctx);
  mbedtls_md_setup(&ctx, mbedtls_md_info_from_type(MBEDTLS_MD_SHA256), 1);
  mbedtls_md_hmac_starts(&ctx, (const unsigned char *)secretKey.c_str(), secretKey.length());
  mbedtls_md_hmac_update(&ctx, (const unsigned char *)msg.c_str(), msg.length());
  mbedtls_md_hmac_finish(&ctx, out);
  mbedtls_md_free(&ctx);
  String hex = "";
  char buf[3];
  for (int i = 0; i < 32; i++) { sprintf(buf, "%02x", out[i]); hex += buf; }
  return hex;
}

void resetCountdown(const char *why) {
  state = IDLE;
  leds(true, false, false);
  Serial.println(String("Countdown reset: ") + why);
}

// ---------- BLE ----------
class ServerCB : public BLEServerCallbacks {
  void onConnect(BLEServer *s) { connected = true; Serial.println("Phone connected"); }
  void onDisconnect(BLEServer *s) {  // phone must stay beside the box
    connected = false;
    Serial.println("Phone disconnected");
    if (state != IDLE) resetCountdown("phone left");
    BLEDevice::startAdvertising();
  }
};

class CharCB : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic *c) {
    String v = String(c->getValue().c_str());
    Serial.println("<- " + v);
    if (v.startsWith("STATUS:")) {  // STATUS:<mode>,<minsLeft>,<streak>
      String p = v.substring(7);
      int a = p.indexOf(','), b = p.lastIndexOf(',');
      if (a < 0 || b <= a) return;
      modeText = p.substring(0, a);
      minsLeft = p.substring(a + 1, b).toInt();
      streak = p.substring(b + 1).toInt();
    } else if (v.startsWith("COUNTDOWN:")) {  // app confirms the unlock request
      countEnd = millis() + v.substring(10).toInt() * 1000UL;
      state = COUNTING;
      leds(false, false, true);
      beep(80);
    } else if (v == "RESET") {  // app saw weak signal
      resetCountdown("signal weak");
      beep(300);
    } else if (v.startsWith("CHAL:") && state == READY) {
      send("RESP:" + hmacHex(v.substring(5)));
    } else if (v == "DONE") {  // app unlocked
      state = IDLE;
      leds(false, true, false);
      beep(80); delay(80); beep(80);
    }
  }
};

// ---------- screen ----------
void drawScreen() {
  display.clearDisplay();
  display.setTextColor(SSD1306_WHITE);
  display.setTextSize(1);
  display.setCursor(0, 0);
  display.print("NIYANTRA");
  display.setCursor(80, 0);
  display.print(connected ? "PHONE" : "-----");
  display.setCursor(0, 16);
  if (state == COUNTING) {
    long s = (long)(countEnd - millis()) / 1000;
    if (s < 0) s = 0;
    display.println("Unlock in");
    display.setTextSize(2);
    display.printf("%02ld:%02ld", s / 60, s % 60);
    display.setTextSize(1);
    display.setCursor(0, 54);
    display.print("CANCEL to stay locked");
  } else if (state == READY) {
    display.setTextSize(2);
    display.println("Press");
    display.println("UNLOCK");
  } else {
    display.println(modeText);
    display.setTextSize(2);
    display.printf("%ldh %02ldm\n", minsLeft / 60, minsLeft % 60);
    display.setTextSize(1);
    display.printf("Streak: %ld days", streak);
  }
  display.display();
}

// ---------- buttons ----------
struct Button {
  int pin;
  bool down;
  unsigned long changed;
  bool pressed() {  // debounced, fires once per press even if held
    bool now = digitalRead(pin) == LOW;
    if (now == down || millis() - changed < 50) return false;
    down = now;
    changed = millis();
    return now;
  }
};
Button unlockBtn = {BTN_UNLOCK, false, 0};
Button cancelBtn = {BTN_CANCEL, false, 0};

void setup() {
  Serial.begin(115200);
  pinMode(BTN_UNLOCK, INPUT_PULLUP);
  pinMode(BTN_CANCEL, INPUT_PULLUP);
  pinMode(BTN_PAIR, INPUT_PULLUP);
  pinMode(BUZZER, OUTPUT);
  pinMode(LED_RED, OUTPUT);
  pinMode(LED_GREEN, OUTPUT);
  pinMode(LED_BLUE, OUTPUT);
  leds(true, false, false);

  if (!display.begin(SSD1306_SWITCHCAPVCC, 0x3C)) Serial.println("OLED not found");

  BLEDevice::init("Chaabi Box");
  BLEDevice::setMTU(247);  // PAIR and RESP are longer than the default 20 bytes

  // First boot: make a random secret. Done after BLE starts, because
  // esp_random() is only truly random while the radio is on.
  prefs.begin("chaabi", false);
  secretKey = prefs.getString("key", "");
  if (secretKey.length() != 32) {
    secretKey = "";
    char buf[9];
    for (int i = 0; i < 4; i++) { sprintf(buf, "%08lx", (unsigned long)esp_random()); secretKey += buf; }
    prefs.putString("key", secretKey);
  }

  BLEServer *server = BLEDevice::createServer();
  server->setCallbacks(new ServerCB());
  BLEService *service = server->createService(SERVICE_UUID);
  // No READ property: otherwise a phone could read back the last PAIR message
  ch = service->createCharacteristic(CHAR_UUID,
         BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_NOTIFY);
  ch->addDescriptor(new BLE2902());
  ch->setCallbacks(new CharCB());
  service->start();
  BLEDevice::getAdvertising()->addServiceUUID(SERVICE_UUID);
  BLEDevice::getAdvertising()->setScanResponse(true);
  BLEDevice::startAdvertising();
  Serial.println("Chaabi Box ready");
}

void loop() {
  // PAIR: hold 3 seconds -> send box ID and secret (needs physical access)
  static unsigned long pairDown = 0;
  if (digitalRead(BTN_PAIR) == LOW) {
    if (pairDown == 0) pairDown = millis();
    if (millis() - pairDown > 3000) {
      send(String("PAIR:") + String(BLEDevice::getAddress().toString().c_str()) + "," + secretKey);
      beep(400);
      pairDown = 0;
      while (digitalRead(BTN_PAIR) == LOW) delay(10);
    }
  } else pairDown = 0;

  if (unlockBtn.pressed()) {
    if (state == IDLE) { send("UNLOCK_REQ"); beep(50); }          // app answers COUNTDOWN:300
    else if (state == READY) { send("UNLOCK_READY"); beep(50); }  // app answers CHAL:<nonce>
  }

  if (cancelBtn.pressed() && state != IDLE) { send("CANCEL"); resetCountdown("cancel"); beep(150); }

  if (state == COUNTING && (long)(millis() - countEnd) >= 0) {
    state = READY;
    beep(200); delay(100); beep(200);
  }

  static unsigned long lastDraw = 0;
  if (millis() - lastDraw > 500) { lastDraw = millis(); drawScreen(); }
  delay(10);
}

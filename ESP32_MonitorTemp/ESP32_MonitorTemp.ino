#include <WiFi.h>
#include <HTTPClient.h>

// ===== CAMBIA ESTOS DATOS =====
const char* WIFI_NOMBRE = "TU_WIFI";
const char* WIFI_CLAVE  = "TU_CLAVE_WIFI";
String SERVIDOR = "http://192.168.1.100:5000";  // IP de la PC donde corre app.py
int DISPOSITIVO_ID = 1;                          // id que te dio la app al agregarlo
String DEVICE_KEY = "pon_aqui_tu_clave";         // igual que en el .env del backend
// ==============================

void setup() {
  Serial.begin(115200);
  pinMode(RGB_BUILTIN, OUTPUT);

  WiFi.begin(WIFI_NOMBRE, WIFI_CLAVE);
  Serial.print("Conectando a WiFi");
  while (WiFi.status() != WL_CONNECTED) {
    delay(500);
    Serial.print(".");
  }
  Serial.println();
  Serial.print("Conectado. IP: ");
  Serial.println(WiFi.localIP());
}

void loop() {
  if (WiFi.status() == WL_CONNECTED) {
    // Sensor de temperatura interno de la ESP32-C6
    float temperatura = temperatureRead();

    String json = "{\"dispositivo_id\":" + String(DISPOSITIVO_ID) +
                  ",\"clave\":\"" + DEVICE_KEY +
                  "\",\"temperatura\":" + String(temperatura, 1) + "}";

    HTTPClient http;
    http.begin(SERVIDOR + "/api/esp32/medicion");
    http.addHeader("Content-Type", "application/json");
    int codigo = http.POST(json);

    if (codigo == 200) {
      String respuesta = http.getString();  // "1" = prender LED, "0" = apagar
      Serial.println("Enviado: " + String(temperatura, 1) + " C  | LED: " + respuesta);
      if (respuesta == "1") {
        digitalWrite(RGB_BUILTIN, HIGH);
      } else {
        digitalWrite(RGB_BUILTIN, LOW);
      }
    } else {
      Serial.println("Error al enviar. Codigo: " + String(codigo));
    }
    http.end();
  } else {
    Serial.println("Sin WiFi, reconectando...");
    WiFi.reconnect();
  }

  delay(5000);  // cada 5 segundos
}

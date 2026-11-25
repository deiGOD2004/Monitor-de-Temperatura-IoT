# Simulador: hace lo mismo que la ESP32 (por si no tienes la placa a la mano)
# Uso: python simulador.py   (con app.py corriendo en otra terminal)
import json
import os
import random
import time
import urllib.request

from dotenv import load_dotenv

load_dotenv()
SERVIDOR = "http://127.0.0.1:" + os.getenv("PUERTO", "5000")
DEVICE_KEY = os.getenv("DEVICE_KEY", "clave123")
DISPOSITIVO_ID = 1

temperatura = 25.0
while True:
    temperatura = round(temperatura + random.uniform(-1, 1), 1)
    datos = json.dumps({"dispositivo_id": DISPOSITIVO_ID, "clave": DEVICE_KEY,
                        "temperatura": temperatura}).encode()
    peticion = urllib.request.Request(SERVIDOR + "/api/esp32/medicion", data=datos,
                                      headers={"Content-Type": "application/json"})
    try:
        respuesta = urllib.request.urlopen(peticion).read().decode()
        print("Enviado:", temperatura, "C | LED:", "ENCENDIDO" if respuesta == "1" else "apagado")
    except Exception as e:
        print("Error:", e)
    time.sleep(5)

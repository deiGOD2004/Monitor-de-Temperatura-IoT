# Proyecto final: Monitor de Temperatura IoT (Android + Flask + MySQL/PHP + ESP32-C6)

**Qué hace:** la ESP32-C6 mide la temperatura cada 5 s y la manda por **HTTP** a un backend en **Flask** que la guarda en **SQLite**. Las cuentas de usuario se guardan en **MySQL** con los PHP de la práctica de Login (`registro.php` y `login.php` en **XAMPP**). La app Android (**Java + XML**) tiene Login y Registro, administra dispositivos, muestra la temperatura actual, estadísticas, gráfica e historial, deja configurar un límite, avisa con una alerta cuando se pasa y prende/apaga el LED de la placa.

```
ESP32-C6 --HTTP POST (cada 5 s)--> Backend Flask (API REST) <--HTTP/JSON--> App Android
   ^   recibe "1"/"0" (LED)              |
   |_____________________________________|  guarda en SQLite (monitor.db)
                                         |
App Android --registro.php / login.php--> XAMPP (Apache + MySQL, BD android_login)
Flask --login.php (confirma la cuenta antes de dar el token)--> XAMPP
```

Carpeta del proyecto: `Proyecto_Final_Monitor_Temperatura/`

```
Proyecto_Final_Monitor_Temperatura/
├── MonitorTemp/              (proyecto Android Studio)
├── backend/                  (app.py, schema.sql, simulador.py, requirements.txt, .env.example)
├── android_login/            (PHP del profe: base_datos.sql, conexion.php, registro.php, login.php)
├── ESP32_MonitorTemp/        (sketch de la placa)
├── README.md
└── LEEME.txt
```

## Cómo cumple cada requisito

| ID | Dónde |
|---|---|
| RF01 Registro e inicio de sesión | `RegistroActivity` → `registro.php` y `LoginActivity` → `login.php` (MySQL en XAMPP, contraseña con `password_hash`); luego `/api/login` de Flask da el token |
| RF02 Registrar/consultar/administrar dispositivos | `DispositivosActivity`: agregar, ver lista, mantener presionado para borrar |
| RF03 Datos de sensor | Sensor interno de temperatura de la ESP32-C6 (`temperatureRead()`), o `simulador.py` |
| RF04 Guardar mediciones | Tabla `mediciones` en SQLite |
| RF05 Actual e histórico | `DetalleActivity`: temperatura actual + últimas 20 |
| RF06 Gráficas/estadísticas | `GraficaView` (línea) + mínimo, máximo, promedio |
| RF07 Configurar límite | Campo "Límite de temperatura" + `PUT /limite` |
| RF08 Alerta | El backend guarda una alerta si temp > límite; la app la muestra en rojo + Toast |
| RF09 Acción de control | Botón Encender/Apagar LED → la ESP32 lo recibe en su siguiente envío |
| RF10 Estado de conexión | "En línea" si la placa mandó datos hace menos de 15 s |
| Extra 1 | Recomendación según la temperatura |
| Extra 2 | Compartir reporte (WhatsApp, correo, etc.) |
| Seguridad | Hash de contraseñas en MySQL (`password_hash`/`password_verify`), Flask vuelve a confirmar con `login.php` antes de dar el token, token por usuario, clave del dispositivo en `.env`, validación de datos en app y backend |

---

## Parte 0: XAMPP con MySQL y PHP (igual que la práctica de Login)

1. Abre **XAMPP Control Panel** → **Start** en **Apache** y **MySQL** (si el Firewall pregunta: Permitir).
2. Copia la carpeta `android_login` completa a `C:\xampp\htdocs\`.
3. Abre `http://localhost/phpmyadmin` → pestaña **SQL** → pega `base_datos.sql` → **Continuar**.
   (Si ya la creaste en la práctica de Login, sáltate este paso; se usa la misma base y los mismos usuarios.)
4. Prueba en el navegador: `http://localhost/android_login/login.php` debe mostrar `{"success":false,...}`.

Archivos (son los de la práctica, sin cambios): `android_login/base_datos.sql`, `conexion.php`, `registro.php`, `login.php`.

---

## Parte A: Backend (Python + Flask)

### 1. Preparar

1. Instala **Python 3** (python.org). En el instalador marca **Add Python to PATH**.
2. Abre la carpeta `backend` en el Explorador, escribe `cmd` en la barra de dirección y Enter.
3. Instala lo necesario:
   ```
   pip install -r requirements.txt
   ```
4. Copia `.env.example` y renómbralo a `.env`. Cambia `DEVICE_KEY` por una clave tuya (la misma irá en el sketch). `PHP_LOGIN` se deja igual.
5. Saca la IP de tu PC: en esa misma ventana escribe `ipconfig` y copia la **Dirección IPv4** del adaptador Wi-Fi (ej. `192.168.1.100`).

### 2. Archivos

- `backend/app.py`
- `backend/schema.sql`
- `backend/simulador.py`
- `backend/requirements.txt`
- `backend/.env.example`

### 3. Código

#### `backend/app.py`

```python
# Backend del proyecto: API REST con Flask + SQLite
# Las cuentas de usuario viven en MySQL (XAMPP, login.php y registro.php)
import json
import os
import sqlite3
import urllib.request
import uuid
from datetime import datetime

from dotenv import load_dotenv
from flask import Flask, request, jsonify

load_dotenv()
DEVICE_KEY = os.getenv("DEVICE_KEY", "clave123")
PUERTO = int(os.getenv("PUERTO", "5000"))
PHP_LOGIN = os.getenv("PHP_LOGIN", "http://localhost/android_login/login.php")
BD = "monitor.db"

app = Flask(__name__)


# ---------- Base de datos ----------

def conectar():
    con = sqlite3.connect(BD)
    con.row_factory = sqlite3.Row  # para leer columnas por nombre
    return con


def crear_tablas():
    con = conectar()
    with open("schema.sql", encoding="utf-8") as f:
        con.executescript(f.read())
    con.close()


def ahora():
    return datetime.now().strftime("%Y-%m-%d %H:%M:%S")


def en_linea(ultima_conexion):
    # En linea si mando datos hace menos de 15 segundos
    if ultima_conexion is None:
        return False
    ultima = datetime.strptime(ultima_conexion, "%Y-%m-%d %H:%M:%S")
    return (datetime.now() - ultima).total_seconds() < 15


def usuario_actual():
    # La app manda el token en el encabezado Authorization
    token = request.headers.get("Authorization")
    if not token:
        return None
    con = conectar()
    u = con.execute("SELECT * FROM usuarios WHERE token = ?", (token,)).fetchone()
    con.close()
    return u


def buscar_dispositivo(id_disp, usuario_id):
    con = conectar()
    d = con.execute("SELECT * FROM dispositivos WHERE id = ? AND usuario_id = ?",
                    (id_disp, usuario_id)).fetchone()
    con.close()
    return d


# ---------- Usuarios ----------

# El registro lo hace registro.php (MySQL). Aqui solo se da el token.
@app.route("/api/login", methods=["POST"])
def login():
    datos = request.get_json()
    correo = datos.get("correo", "").strip()
    password = datos.get("password", "")

    # Se le pregunta a login.php (XAMPP) si el correo y la contrasena son correctos
    try:
        cuerpo = json.dumps({"correo": correo, "password": password}).encode("utf-8")
        peticion = urllib.request.Request(PHP_LOGIN, data=cuerpo,
                                          headers={"Content-Type": "application/json"})
        respuesta = json.loads(urllib.request.urlopen(peticion, timeout=5).read().decode("utf-8-sig"))
    except Exception:
        return jsonify({"error": "Flask no pudo conectar con XAMPP (login.php)"}), 500
    if not respuesta.get("success"):
        return jsonify({"error": "Correo o contrasena incorrectos"}), 401

    # Si es la primera vez que entra, se crea en SQLite para ligarle sus dispositivos
    con = conectar()
    u = con.execute("SELECT * FROM usuarios WHERE correo = ?", (correo,)).fetchone()
    if u is None:
        cur = con.execute("INSERT INTO usuarios (nombre, correo, password_hash) VALUES (?, ?, '')",
                          (respuesta.get("nombre", ""), correo))
        usuario_id = cur.lastrowid
    else:
        usuario_id = u["id"]
    token = str(uuid.uuid4())
    con.execute("UPDATE usuarios SET token = ? WHERE id = ?", (token, usuario_id))
    con.commit()
    con.close()
    return jsonify({"token": token, "nombre": respuesta.get("nombre", "")})


# ---------- Dispositivos ----------

@app.route("/api/dispositivos", methods=["GET"])
def listar_dispositivos():
    u = usuario_actual()
    if u is None:
        return jsonify({"error": "No autorizado"}), 401
    con = conectar()
    filas = con.execute("SELECT * FROM dispositivos WHERE usuario_id = ?", (u["id"],)).fetchall()
    con.close()
    lista = []
    for d in filas:
        lista.append({
            "id": d["id"],
            "nombre": d["nombre"],
            "ubicacion": d["ubicacion"],
            "en_linea": en_linea(d["ultima_conexion"])
        })
    return jsonify(lista)


@app.route("/api/dispositivos", methods=["POST"])
def agregar_dispositivo():
    u = usuario_actual()
    if u is None:
        return jsonify({"error": "No autorizado"}), 401
    datos = request.get_json()
    nombre = datos.get("nombre", "").strip()
    ubicacion = datos.get("ubicacion", "").strip()
    if nombre == "":
        return jsonify({"error": "Falta el nombre"}), 400
    con = conectar()
    cur = con.execute("INSERT INTO dispositivos (usuario_id, nombre, ubicacion) VALUES (?, ?, ?)",
                      (u["id"], nombre, ubicacion))
    con.commit()
    nuevo_id = cur.lastrowid
    con.close()
    return jsonify({"id": nuevo_id}), 201


@app.route("/api/dispositivos/<int:id_disp>", methods=["DELETE"])
def borrar_dispositivo(id_disp):
    u = usuario_actual()
    if u is None or buscar_dispositivo(id_disp, u["id"]) is None:
        return jsonify({"error": "No autorizado"}), 401
    con = conectar()
    con.execute("DELETE FROM mediciones WHERE dispositivo_id = ?", (id_disp,))
    con.execute("DELETE FROM alertas WHERE dispositivo_id = ?", (id_disp,))
    con.execute("DELETE FROM dispositivos WHERE id = ?", (id_disp,))
    con.commit()
    con.close()
    return jsonify({"mensaje": "Dispositivo eliminado"})


@app.route("/api/dispositivos/<int:id_disp>", methods=["GET"])
def detalle_dispositivo(id_disp):
    u = usuario_actual()
    if u is None:
        return jsonify({"error": "No autorizado"}), 401
    d = buscar_dispositivo(id_disp, u["id"])
    if d is None:
        return jsonify({"error": "No existe"}), 404

    con = conectar()
    ultima = con.execute("SELECT * FROM mediciones WHERE dispositivo_id = ? ORDER BY id DESC LIMIT 1",
                         (id_disp,)).fetchone()
    stats = con.execute("SELECT MIN(temperatura) AS minimo, MAX(temperatura) AS maximo, "
                        "AVG(temperatura) AS promedio, COUNT(*) AS total "
                        "FROM mediciones WHERE dispositivo_id = ?", (id_disp,)).fetchone()
    alerta = con.execute("SELECT * FROM alertas WHERE dispositivo_id = ? ORDER BY id DESC LIMIT 1",
                         (id_disp,)).fetchone()
    con.close()

    return jsonify({
        "id": d["id"],
        "nombre": d["nombre"],
        "ubicacion": d["ubicacion"],
        "limite": d["limite"],
        "led": d["led"],
        "en_linea": en_linea(d["ultima_conexion"]),
        "ultima_conexion": d["ultima_conexion"] or "",
        "temperatura": ultima["temperatura"] if ultima else None,
        "minimo": stats["minimo"],
        "maximo": stats["maximo"],
        "promedio": round(stats["promedio"], 1) if stats["promedio"] is not None else None,
        "total": stats["total"],
        "alerta": (alerta["fecha"] + " - " + alerta["mensaje"]) if alerta else ""
    })


@app.route("/api/dispositivos/<int:id_disp>/mediciones", methods=["GET"])
def historial(id_disp):
    u = usuario_actual()
    if u is None or buscar_dispositivo(id_disp, u["id"]) is None:
        return jsonify({"error": "No autorizado"}), 401
    con = conectar()
    filas = con.execute("SELECT temperatura, fecha FROM mediciones WHERE dispositivo_id = ? "
                        "ORDER BY id DESC LIMIT 20", (id_disp,)).fetchall()
    con.close()
    lista = []
    for m in filas:
        lista.append({"temperatura": m["temperatura"], "fecha": m["fecha"]})
    lista.reverse()  # de la mas vieja a la mas nueva (para la grafica)
    return jsonify(lista)


@app.route("/api/dispositivos/<int:id_disp>/limite", methods=["PUT"])
def cambiar_limite(id_disp):
    u = usuario_actual()
    if u is None or buscar_dispositivo(id_disp, u["id"]) is None:
        return jsonify({"error": "No autorizado"}), 401
    limite = request.get_json().get("limite")
    if not isinstance(limite, (int, float)) or limite < -40 or limite > 125:
        return jsonify({"error": "Limite invalido"}), 400
    con = conectar()
    con.execute("UPDATE dispositivos SET limite = ? WHERE id = ?", (limite, id_disp))
    con.commit()
    con.close()
    return jsonify({"mensaje": "Limite guardado"})


@app.route("/api/dispositivos/<int:id_disp>/led", methods=["PUT"])
def cambiar_led(id_disp):
    u = usuario_actual()
    if u is None or buscar_dispositivo(id_disp, u["id"]) is None:
        return jsonify({"error": "No autorizado"}), 401
    led = request.get_json().get("led")
    if led not in (0, 1):
        return jsonify({"error": "Valor invalido"}), 400
    con = conectar()
    con.execute("UPDATE dispositivos SET led = ? WHERE id = ?", (led, id_disp))
    con.commit()
    con.close()
    return jsonify({"mensaje": "LED actualizado"})


# ---------- ESP32 ----------

@app.route("/api/esp32/medicion", methods=["POST"])
def recibir_medicion():
    # La ESP32 manda: {"dispositivo_id": 1, "clave": "...", "temperatura": 25.3}
    # y recibe "1" o "0" para saber si debe prender el LED
    datos = request.get_json()
    if datos is None or datos.get("clave") != DEVICE_KEY:
        return "clave incorrecta", 401
    id_disp = datos.get("dispositivo_id")
    temperatura = datos.get("temperatura")
    if not isinstance(temperatura, (int, float)):
        return "dato invalido", 400

    con = conectar()
    d = con.execute("SELECT * FROM dispositivos WHERE id = ?", (id_disp,)).fetchone()
    if d is None:
        con.close()
        return "no existe", 404

    fecha = ahora()
    con.execute("INSERT INTO mediciones (dispositivo_id, temperatura, fecha) VALUES (?, ?, ?)",
                (id_disp, temperatura, fecha))
    con.execute("UPDATE dispositivos SET ultima_conexion = ? WHERE id = ?", (fecha, id_disp))

    # Regla de negocio: si pasa el limite se guarda una alerta
    if temperatura > d["limite"]:
        mensaje = "Temperatura alta: " + str(temperatura) + " C (limite " + str(d["limite"]) + " C)"
        con.execute("INSERT INTO alertas (dispositivo_id, mensaje, fecha) VALUES (?, ?, ?)",
                    (id_disp, mensaje, fecha))
    con.commit()
    con.close()
    return str(d["led"])


if __name__ == "__main__":
    crear_tablas()
    # host 0.0.0.0 para que el celular y la ESP32 lo vean en la red
    app.run(host="0.0.0.0", port=PUERTO)
```

#### `backend/schema.sql`

```sql
-- Base de datos del proyecto (SQLite)
-- Se crea sola al correr app.py. Este archivo es la referencia.

-- La contrasena NO se guarda aqui: vive en MySQL (tabla usuarios de android_login).
-- Esta tabla solo liga el correo con sus dispositivos y su token.
-- password_hash se queda vacio (se deja para no tener que borrar monitor.db).
CREATE TABLE IF NOT EXISTS usuarios (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    nombre TEXT NOT NULL,
    correo TEXT NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    token TEXT
);

CREATE TABLE IF NOT EXISTS dispositivos (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    usuario_id INTEGER NOT NULL,
    nombre TEXT NOT NULL,
    ubicacion TEXT,
    limite REAL DEFAULT 30,
    led INTEGER DEFAULT 0,
    ultima_conexion TEXT,
    FOREIGN KEY (usuario_id) REFERENCES usuarios(id)
);

CREATE TABLE IF NOT EXISTS mediciones (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    dispositivo_id INTEGER NOT NULL,
    temperatura REAL NOT NULL,
    fecha TEXT NOT NULL,
    FOREIGN KEY (dispositivo_id) REFERENCES dispositivos(id)
);

CREATE TABLE IF NOT EXISTS alertas (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    dispositivo_id INTEGER NOT NULL,
    mensaje TEXT NOT NULL,
    fecha TEXT NOT NULL,
    FOREIGN KEY (dispositivo_id) REFERENCES dispositivos(id)
);
```

#### `backend/simulador.py`

Solo si no tienes la placa a la mano: hace lo mismo que la ESP32 con temperaturas al azar.

```python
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
```

#### `backend/requirements.txt`

```text
flask
python-dotenv
```

#### `backend/.env.example`

```text
# Copia este archivo como .env y cambia los valores
# Clave que la ESP32 manda en cada medicion (debe ser igual en el .ino)
DEVICE_KEY=pon_aqui_tu_clave
# Puerto del servidor
PUERTO=5000
# Direccion de login.php en XAMPP (misma PC)
PHP_LOGIN=http://localhost/android_login/login.php
```

### 4. Ejecutar

```
python app.py
```

Debe salir `Running on http://192.168.x.x:5000`. Deja esa ventana abierta. La base `monitor.db` se crea sola.

La primera vez Windows pregunta por el **Firewall**: marca **Redes privadas** y **Permitir acceso**.

### Endpoints de la API

| Método | Ruta | Para qué | Token |
|---|---|---|---|
| POST | `/api/login` | `{correo, password}` → Flask lo confirma con `login.php` (MySQL) → `{token, nombre}` | No |
| GET | `/api/dispositivos` | Lista de mis dispositivos con estado | Sí |
| POST | `/api/dispositivos` | Agregar `{nombre, ubicacion}` → `{id}` | Sí |
| DELETE | `/api/dispositivos/<id>` | Borrar dispositivo y sus datos | Sí |
| GET | `/api/dispositivos/<id>` | Detalle: actual, min, max, promedio, estado, alerta | Sí |
| GET | `/api/dispositivos/<id>/mediciones` | Últimas 20 mediciones | Sí |
| PUT | `/api/dispositivos/<id>/limite` | Cambiar límite `{limite}` | Sí |
| PUT | `/api/dispositivos/<id>/led` | Prender/apagar `{led: 1 o 0}` | Sí |
| POST | `/api/esp32/medicion` | La ESP32 manda `{dispositivo_id, clave, temperatura}` y recibe `1`/`0` | Clave del `.env` |

El token va en el encabezado `Authorization`. El registro ya no es de Flask: lo hace `registro.php`.

### Base de datos

- **usuarios** (SQLite): id, nombre, correo, password_hash (queda vacío), token. La contraseña vive en MySQL.
- **usuarios** (MySQL `android_login`): id, nombre, correo, password, fecha_registro
- **dispositivos**: id, usuario_id, nombre, ubicacion, limite, led, ultima_conexion
- **mediciones**: id, dispositivo_id, temperatura, fecha
- **alertas**: id, dispositivo_id, mensaje, fecha

---

## Parte B: App Android

### 1. Creación del proyecto

1. Abre Android Studio → **New Project**.
2. Plantilla: **Empty Views Activity** → **Next**.
3. Name: `MonitorTemp`
4. Package name: `com.example.monitortemp`
5. Language: **Java**
6. Minimum SDK: **API 24 (Android 7.0)**
7. Build configuration language: deja el que salga (Kotlin DSL).
8. **Finish** y espera a que Gradle termine.
9. Borra `MainActivity.java` y `activity_main.xml` (clic derecho → Delete). Esta app usa `LoginActivity` como primera pantalla.

> Para crear cada clase nueva: clic derecho en `com.example.monitortemp` → **New → Java Class**. Para cada layout: clic derecho en `res/layout` → **New → Layout Resource File**.

### 2. Archivos

- `app/src/main/AndroidManifest.xml` (modificar)
- `app/src/main/java/com/example/monitortemp/Api.java` (nuevo)
- `app/src/main/java/com/example/monitortemp/LoginActivity.java` (nuevo)
- `app/src/main/java/com/example/monitortemp/RegistroActivity.java` (nuevo)
- `app/src/main/java/com/example/monitortemp/DispositivosActivity.java` (nuevo)
- `app/src/main/java/com/example/monitortemp/DetalleActivity.java` (nuevo)
- `app/src/main/java/com/example/monitortemp/GraficaView.java` (nuevo)
- `app/src/main/res/layout/activity_login.xml` (nuevo)
- `app/src/main/res/layout/activity_registro.xml` (nuevo)
- `app/src/main/res/layout/activity_dispositivos.xml` (nuevo)
- `app/src/main/res/layout/activity_detalle.xml` (nuevo)

### 3. Código

#### `app/src/main/AndroidManifest.xml`

Lo importante: el permiso `INTERNET`, `usesCleartextTraffic="true"` (para usar `http://` sin s) y las 3 activities. Si tu tema se llama distinto, deja el tuyo.

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools">

    <uses-permission android:name="android.permission.INTERNET" />

    <application
        android:allowBackup="true"
        android:dataExtractionRules="@xml/data_extraction_rules"
        android:fullBackupContent="@xml/backup_rules"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:supportsRtl="true"
        android:theme="@style/Theme.MonitorTemp"
        android:usesCleartextTraffic="true"
        tools:targetApi="31">
        <activity
            android:name=".LoginActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
        <activity android:name=".RegistroActivity" />
        <activity android:name=".DispositivosActivity" />
        <activity android:name=".DetalleActivity" />
    </application>

</manifest>
```

#### `java/com/example/monitortemp/Api.java`

```java
package com.example.monitortemp;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class Api {

    public static String servidor = "";
    public static String token = "";
    public static String php = "";  // ej. http://192.168.1.100/android_login/ (XAMPP)

    public static String peticion(String metodo, String ruta, String json) throws Exception {
        int codigo;
        String respuesta;
        try {
            URL url = new URL(servidor + ruta);
            HttpURLConnection con = (HttpURLConnection) url.openConnection();
            con.setRequestMethod(metodo);
            con.setConnectTimeout(5000);
            con.setReadTimeout(5000);
            con.setRequestProperty("Content-Type", "application/json");
            con.setRequestProperty("Authorization", token);

            if (json != null) {
                con.setDoOutput(true);
                OutputStream os = con.getOutputStream();
                os.write(json.getBytes("UTF-8"));
                os.close();
            }

            codigo = con.getResponseCode();
            InputStream is;
            if (codigo < 400) {
                is = con.getInputStream();
            } else {
                is = con.getErrorStream();
            }
            BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String linea;
            while ((linea = br.readLine()) != null) {
                sb.append(linea);
            }
            br.close();
            con.disconnect();
            respuesta = sb.toString();
        } catch (IOException e) {
            throw new Exception("No hay conexion");
        }

        if (codigo >= 400) {
            String error = "Error " + codigo;
            try {
                error = new JSONObject(respuesta).getString("error");
            } catch (Exception e) {
                // la respuesta no era JSON, se queda "Error ###"
            }
            throw new Exception(error);
        }
        return respuesta;
    }

    // Manda un JSON por POST a un archivo PHP de XAMPP (login.php o registro.php)
    // Igual que en la practica de Login con MySQL y PHP
    public static String peticionPhp(String archivo, String json) throws Exception {
        try {
            URL url = new URL(php + archivo);
            HttpURLConnection conexion = (HttpURLConnection) url.openConnection();
            conexion.setRequestMethod("POST");
            conexion.setConnectTimeout(5000);
            conexion.setReadTimeout(5000);
            conexion.setRequestProperty("Content-Type", "application/json");
            conexion.setDoOutput(true);

            OutputStream os = conexion.getOutputStream();
            os.write(json.getBytes("UTF-8"));
            os.close();

            BufferedReader lector = new BufferedReader(new InputStreamReader(conexion.getInputStream(), "UTF-8"));
            String respuesta = "";
            String linea;
            while ((linea = lector.readLine()) != null) {
                respuesta += linea;
            }
            lector.close();
            return respuesta;
        } catch (IOException e) {
            throw new Exception("No hay conexion con XAMPP");
        }
    }
}
```

#### `java/com/example/monitortemp/LoginActivity.java`

```java
package com.example.monitortemp;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

public class LoginActivity extends AppCompatActivity {

    EditText etServidor, etCorreo, etPassword;
    TextView tvMensaje;
    SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        etServidor = findViewById(R.id.etServidor);
        etCorreo = findViewById(R.id.etCorreo);
        etPassword = findViewById(R.id.etPassword);
        tvMensaje = findViewById(R.id.tvMensaje);
        Button btnEntrar = findViewById(R.id.btnEntrar);
        Button btnIrRegistro = findViewById(R.id.btnIrRegistro);

        prefs = getSharedPreferences("sesion", MODE_PRIVATE);
        etServidor.setText(prefs.getString("ip", ""));

        // Si ya habia sesion abierta, entra directo
        String token = prefs.getString("token", "");
        if (!token.equals("")) {
            Api.servidor = prefs.getString("servidor", "");
            Api.token = token;
            irADispositivos();
            return;
        }

        btnEntrar.setOnClickListener(v -> entrar());

        // Abre la pantalla de Registro (como en la practica de Login con MySQL)
        btnIrRegistro.setOnClickListener(v -> {
            if (guardarIp()) {
                startActivity(new Intent(LoginActivity.this, RegistroActivity.class));
            }
        });
    }

    // Guarda la IP de la PC y arma las dos direcciones:
    // XAMPP (PHP + MySQL) en el puerto 80 y Flask en el puerto 5000
    private boolean guardarIp() {
        String ip = etServidor.getText().toString().trim();
        if (ip.equals("")) {
            tvMensaje.setText("Escribe la IP del servidor");
            return false;
        }
        Api.php = "http://" + ip + "/android_login/";
        Api.servidor = "http://" + ip + ":5000";
        prefs.edit().putString("ip", ip).apply();
        return true;
    }

    private void entrar() {
        if (!guardarIp()) return;
        String correo = etCorreo.getText().toString().trim();
        String password = etPassword.getText().toString();
        if (!correo.contains("@")) {
            tvMensaje.setText("Correo no valido");
            return;
        }
        if (password.equals("")) {
            tvMensaje.setText("Escribe tu contrasena");
            return;
        }
        tvMensaje.setText("Entrando...");

        new Thread(() -> {
            try {
                JSONObject json = new JSONObject();
                json.put("correo", correo);
                json.put("password", password);

                // 1) Login con MySQL y PHP (login.php de XAMPP)
                String respuestaPhp = Api.peticionPhp("login.php", json.toString());
                JSONObject php = new JSONObject(respuestaPhp);
                if (!php.getBoolean("success")) {
                    runOnUiThread(() -> tvMensaje.setText(php.optString("mensaje")));
                    return;
                }

                // 2) Flask da el token para ver los dispositivos
                String respuesta = Api.peticion("POST", "/api/login", json.toString());
                JSONObject datos = new JSONObject(respuesta);
                Api.token = datos.getString("token");
                prefs.edit()
                        .putString("token", Api.token)
                        .putString("servidor", Api.servidor)
                        .putString("nombre", php.getString("nombre"))
                        .apply();
                runOnUiThread(this::irADispositivos);
            } catch (Exception e) {
                runOnUiThread(() -> tvMensaje.setText(e.getMessage()));
            }
        }).start();
    }

    private void irADispositivos() {
        startActivity(new Intent(this, DispositivosActivity.class));
        finish();
    }
}
```

#### `java/com/example/monitortemp/RegistroActivity.java`

```java
package com.example.monitortemp;

import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

// Pantalla de Registro: guarda el usuario en MySQL con registro.php (XAMPP)
public class RegistroActivity extends AppCompatActivity {

    EditText etNombre, etCorreo, etPassword;
    Button btnRegistrar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_registro);

        etNombre = findViewById(R.id.etNombre);
        etCorreo = findViewById(R.id.etCorreo);
        etPassword = findViewById(R.id.etPassword);
        btnRegistrar = findViewById(R.id.btnRegistrar);

        btnRegistrar.setOnClickListener(v -> registrar());
    }

    private void registrar() {
        String nombre = etNombre.getText().toString().trim();
        String correo = etCorreo.getText().toString().trim();
        String password = etPassword.getText().toString();

        if (nombre.equals("") || !correo.contains("@") || password.length() < 6) {
            Toast.makeText(this, "Llena todo (contrasena de minimo 6)", Toast.LENGTH_SHORT).show();
            return;
        }

        new Thread(() -> {
            try {
                JSONObject datos = new JSONObject();
                datos.put("nombre", nombre);
                datos.put("correo", correo);
                datos.put("password", password);

                String respuesta = Api.peticionPhp("registro.php", datos.toString());
                JSONObject json = new JSONObject(respuesta);
                boolean success = json.getBoolean("success");
                String mensaje = json.getString("mensaje");

                runOnUiThread(() -> {
                    Toast.makeText(RegistroActivity.this, mensaje, Toast.LENGTH_SHORT).show();
                    if (success) {
                        finish(); // regresa al Login
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() ->
                        Toast.makeText(RegistroActivity.this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }
}
```

#### `java/com/example/monitortemp/DispositivosActivity.java`

```java
package com.example.monitortemp;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

public class DispositivosActivity extends AppCompatActivity {

    EditText etNombreDisp, etUbicacion;
    ListView lvDispositivos;
    ArrayList<Integer> ids = new ArrayList<>();
    ArrayList<String> textos = new ArrayList<>();
    ArrayAdapter<String> adaptador;
    SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_dispositivos);

        prefs = getSharedPreferences("sesion", MODE_PRIVATE);
        TextView tvBienvenida = findViewById(R.id.tvBienvenida);
        tvBienvenida.setText("Hola, " + prefs.getString("nombre", ""));

        etNombreDisp = findViewById(R.id.etNombreDisp);
        etUbicacion = findViewById(R.id.etUbicacion);
        lvDispositivos = findViewById(R.id.lvDispositivos);
        Button btnAgregar = findViewById(R.id.btnAgregar);
        Button btnActualizar = findViewById(R.id.btnActualizar);
        Button btnSalir = findViewById(R.id.btnSalir);

        adaptador = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, textos);
        lvDispositivos.setAdapter(adaptador);

        btnAgregar.setOnClickListener(v -> agregar());
        btnActualizar.setOnClickListener(v -> cargar());
        btnSalir.setOnClickListener(v -> salir());

        // Click: abrir el detalle
        lvDispositivos.setOnItemClickListener((parent, view, position, id) -> {
            Intent intent = new Intent(this, DetalleActivity.class);
            intent.putExtra("id", ids.get(position));
            startActivity(intent);
        });

        // Mantener presionado: borrar
        lvDispositivos.setOnItemLongClickListener((parent, view, position, id) -> {
            new AlertDialog.Builder(this)
                    .setTitle("Eliminar dispositivo")
                    .setMessage("Se borraran tambien sus mediciones. Continuar?")
                    .setPositiveButton("Eliminar", (d, w) -> borrar(ids.get(position)))
                    .setNegativeButton("Cancelar", null)
                    .show();
            return true;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        cargar();  // se recarga cada vez que regresas a esta pantalla
    }

    private void cargar() {
        new Thread(() -> {
            try {
                String respuesta = Api.peticion("GET", "/api/dispositivos", null);
                JSONArray lista = new JSONArray(respuesta);
                ArrayList<Integer> nuevosIds = new ArrayList<>();
                ArrayList<String> nuevosTextos = new ArrayList<>();
                for (int i = 0; i < lista.length(); i++) {
                    JSONObject d = lista.getJSONObject(i);
                    String estado = d.getBoolean("en_linea") ? "En linea" : "Desconectado";
                    nuevosIds.add(d.getInt("id"));
                    nuevosTextos.add("ID " + d.getInt("id") + " - " + d.getString("nombre")
                            + " (" + d.getString("ubicacion") + ")\n" + estado);
                }
                runOnUiThread(() -> {
                    ids.clear();
                    ids.addAll(nuevosIds);
                    textos.clear();
                    textos.addAll(nuevosTextos);
                    adaptador.notifyDataSetChanged();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void agregar() {
        String nombre = etNombreDisp.getText().toString().trim();
        String ubicacion = etUbicacion.getText().toString().trim();
        if (nombre.equals("")) {
            Toast.makeText(this, "Escribe el nombre del dispositivo", Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            try {
                JSONObject json = new JSONObject();
                json.put("nombre", nombre);
                json.put("ubicacion", ubicacion);
                String respuesta = Api.peticion("POST", "/api/dispositivos", json.toString());
                int nuevoId = new JSONObject(respuesta).getInt("id");
                runOnUiThread(() -> {
                    Toast.makeText(this, "Agregado con ID " + nuevoId + " (ponlo en la ESP32)",
                            Toast.LENGTH_LONG).show();
                    etNombreDisp.setText("");
                    etUbicacion.setText("");
                    cargar();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void borrar(int idDisp) {
        new Thread(() -> {
            try {
                Api.peticion("DELETE", "/api/dispositivos/" + idDisp, null);
                runOnUiThread(this::cargar);
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void salir() {
        prefs.edit().remove("token").apply();
        Api.token = "";
        startActivity(new Intent(this, LoginActivity.class));
        finish();
    }
}
```

#### `java/com/example/monitortemp/DetalleActivity.java`

```java
package com.example.monitortemp;

import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

public class DetalleActivity extends AppCompatActivity {

    int idDisp;
    int led = 0;
    double limite = 30;
    boolean primeraCarga = true;
    String ultimaAlerta = "";
    String reporte = "";

    TextView tvNombre, tvEstado, tvTemperatura, tvEstadisticas, tvRecomendacion, tvAlerta, tvHistorial;
    EditText etLimite;
    Button btnLed;
    GraficaView grafica;

    // Para actualizar la pantalla cada 3 segundos
    Handler handler = new Handler(Looper.getMainLooper());
    Runnable tarea = new Runnable() {
        @Override
        public void run() {
            cargar();
            handler.postDelayed(this, 3000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detalle);

        idDisp = getIntent().getIntExtra("id", 0);

        tvNombre = findViewById(R.id.tvNombre);
        tvEstado = findViewById(R.id.tvEstado);
        tvTemperatura = findViewById(R.id.tvTemperatura);
        tvEstadisticas = findViewById(R.id.tvEstadisticas);
        tvRecomendacion = findViewById(R.id.tvRecomendacion);
        tvAlerta = findViewById(R.id.tvAlerta);
        tvHistorial = findViewById(R.id.tvHistorial);
        etLimite = findViewById(R.id.etLimite);
        btnLed = findViewById(R.id.btnLed);
        grafica = findViewById(R.id.grafica);
        Button btnGuardarLimite = findViewById(R.id.btnGuardarLimite);
        Button btnCompartir = findViewById(R.id.btnCompartir);

        btnGuardarLimite.setOnClickListener(v -> guardarLimite());
        btnLed.setOnClickListener(v -> cambiarLed());
        btnCompartir.setOnClickListener(v -> compartir());
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(tarea);  // empieza a actualizar
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tarea);  // deja de actualizar al salir
    }

    private void cargar() {
        new Thread(() -> {
            try {
                JSONObject d = new JSONObject(Api.peticion("GET", "/api/dispositivos/" + idDisp, null));
                JSONArray historial = new JSONArray(
                        Api.peticion("GET", "/api/dispositivos/" + idDisp + "/mediciones", null));
                runOnUiThread(() -> mostrar(d, historial));
            } catch (Exception e) {
                runOnUiThread(() -> {
                    tvEstado.setText("Sin conexion con el servidor");
                    tvEstado.setTextColor(Color.GRAY);
                });
            }
        }).start();
    }

    private void mostrar(JSONObject d, JSONArray historial) {
        try {
            limite = d.getDouble("limite");
            led = d.getInt("led");

            tvNombre.setText(d.getString("nombre") + " (" + d.getString("ubicacion") + ")");

            // Estado de conexion
            if (d.getBoolean("en_linea")) {
                tvEstado.setText("En linea");
                tvEstado.setTextColor(Color.rgb(0, 150, 0));
            } else {
                tvEstado.setText("Desconectado - ultimo dato: " + d.getString("ultima_conexion"));
                tvEstado.setTextColor(Color.RED);
            }

            // Temperatura actual y estadisticas
            String recomendacion;
            if (d.isNull("temperatura")) {
                tvTemperatura.setText("-- C");
                tvEstadisticas.setText("Aun no hay mediciones");
                recomendacion = "Sin datos todavia";
            } else {
                double temp = d.getDouble("temperatura");
                tvTemperatura.setText(temp + " C");
                tvEstadisticas.setText("Min: " + d.getDouble("minimo") + " C   Max: " + d.getDouble("maximo")
                        + " C   Promedio: " + d.getDouble("promedio") + " C   (" + d.getInt("total") + " datos)");

                // Funcionalidad extra 1: recomendacion
                if (temp > limite) {
                    recomendacion = "Pasa el limite: ventila el lugar o enciende el ventilador (LED)";
                } else if (temp > limite - 2) {
                    recomendacion = "Cerca del limite, mantente atento";
                } else {
                    recomendacion = "Temperatura normal";
                }
            }
            tvRecomendacion.setText("Recomendacion: " + recomendacion);

            // Alerta
            String alerta = d.getString("alerta");
            if (alerta.equals("")) {
                tvAlerta.setText("Sin alertas");
            } else {
                tvAlerta.setText("ALERTA: " + alerta);
                if (!alerta.equals(ultimaAlerta)) {
                    Toast.makeText(this, "ALERTA: temperatura alta", Toast.LENGTH_LONG).show();
                    ultimaAlerta = alerta;
                }
            }

            // Limite (solo la primera vez para no borrar lo que escribes)
            if (primeraCarga) {
                etLimite.setText(String.valueOf(limite));
                primeraCarga = false;
            }

            // Boton del LED
            if (led == 1) {
                btnLed.setText("Apagar LED");
            } else {
                btnLed.setText("Encender LED");
            }

            // Grafica e historial
            ArrayList<Double> datos = new ArrayList<>();
            StringBuilder texto = new StringBuilder();
            for (int i = historial.length() - 1; i >= 0; i--) {
                JSONObject m = historial.getJSONObject(i);
                texto.append(m.getString("fecha")).append("   ").append(m.getDouble("temperatura")).append(" C\n");
            }
            for (int i = 0; i < historial.length(); i++) {
                datos.add(historial.getJSONObject(i).getDouble("temperatura"));
            }
            grafica.setDatos(datos, limite);
            tvHistorial.setText(texto.toString());

            // Texto para compartir
            reporte = "Reporte de " + tvNombre.getText() + "\n"
                    + "Temperatura actual: " + tvTemperatura.getText() + "\n"
                    + tvEstadisticas.getText() + "\n"
                    + "Limite: " + limite + " C\n\n"
                    + "Ultimas mediciones:\n" + texto;
        } catch (Exception e) {
            tvEstado.setText("Error al leer datos");
        }
    }

    private void guardarLimite() {
        double nuevo;
        try {
            nuevo = Double.parseDouble(etLimite.getText().toString());
        } catch (NumberFormatException e) {
            Toast.makeText(this, "Escribe un numero", Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            try {
                JSONObject json = new JSONObject();
                json.put("limite", nuevo);
                Api.peticion("PUT", "/api/dispositivos/" + idDisp + "/limite", json.toString());
                runOnUiThread(() -> Toast.makeText(this, "Limite guardado", Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // Accion de control: prende o apaga el LED de la ESP32
    private void cambiarLed() {
        int nuevo;
        if (led == 1) {
            nuevo = 0;
        } else {
            nuevo = 1;
        }
        new Thread(() -> {
            try {
                JSONObject json = new JSONObject();
                json.put("led", nuevo);
                Api.peticion("PUT", "/api/dispositivos/" + idDisp + "/led", json.toString());
                runOnUiThread(() -> {
                    Toast.makeText(this, "Orden enviada (la ESP32 la recibe en max. 5 s)",
                            Toast.LENGTH_SHORT).show();
                    cargar();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    // Funcionalidad extra 2: compartir el reporte (WhatsApp, correo, etc.)
    private void compartir() {
        if (reporte.equals("")) {
            Toast.makeText(this, "Aun no hay datos", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, reporte);
        startActivity(Intent.createChooser(intent, "Compartir reporte"));
    }
}
```

#### `java/com/example/monitortemp/GraficaView.java`

```java
package com.example.monitortemp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;

// Vista sencilla que dibuja una grafica de lineas con las temperaturas
public class GraficaView extends View {

    ArrayList<Double> datos = new ArrayList<>();
    double limite = 30;
    Paint linea = new Paint();
    Paint lineaLimite = new Paint();
    Paint texto = new Paint();

    public GraficaView(Context context, AttributeSet attrs) {
        super(context, attrs);
        linea.setColor(Color.BLUE);
        linea.setStrokeWidth(6);
        lineaLimite.setColor(Color.RED);
        lineaLimite.setStrokeWidth(3);
        texto.setColor(Color.DKGRAY);
        texto.setTextSize(32);
    }

    public void setDatos(ArrayList<Double> datos, double limite) {
        this.datos = datos;
        this.limite = limite;
        invalidate();  // vuelve a dibujar
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float ancho = getWidth();
        float alto = getHeight();

        if (datos.size() < 2) {
            canvas.drawText("Esperando datos...", 20, alto / 2, texto);
            return;
        }

        // Rango de la grafica: de la menor a la mayor temperatura (incluyendo el limite)
        double min = limite;
        double max = limite;
        for (double d : datos) {
            if (d < min) min = d;
            if (d > max) max = d;
        }
        min = min - 1;
        max = max + 1;

        // Linea roja del limite
        float yLimite = calcularY(limite, min, max, alto);
        canvas.drawLine(0, yLimite, ancho, yLimite, lineaLimite);
        canvas.drawText("Limite " + limite + " C", 10, yLimite - 10, texto);

        // Linea azul de temperaturas
        float paso = ancho / (datos.size() - 1);
        for (int i = 1; i < datos.size(); i++) {
            float x1 = (i - 1) * paso;
            float y1 = calcularY(datos.get(i - 1), min, max, alto);
            float x2 = i * paso;
            float y2 = calcularY(datos.get(i), min, max, alto);
            canvas.drawLine(x1, y1, x2, y2, linea);
        }
    }

    // Convierte una temperatura a una posicion en pantalla (arriba = mas caliente)
    private float calcularY(double valor, double min, double max, float alto) {
        return (float) (alto - (valor - min) / (max - min) * alto);
    }
}
```

#### `res/layout/activity_login.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<ScrollView xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent">

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="vertical"
        android:padding="24dp">

        <TextView
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="32dp"
            android:layout_marginBottom="24dp"
            android:gravity="center"
            android:text="Monitor de Temperatura"
            android:textSize="26sp"
            android:textStyle="bold" />

        <EditText
            android:id="@+id/etServidor"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:hint="IP del servidor (ej. 192.168.1.100)"
            android:inputType="text" />

        <EditText
            android:id="@+id/etCorreo"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:hint="Correo"
            android:inputType="textEmailAddress" />

        <EditText
            android:id="@+id/etPassword"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:hint="Contrasena"
            android:inputType="textPassword" />

        <Button
            android:id="@+id/btnEntrar"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="16dp"
            android:text="Entrar" />

        <Button
            android:id="@+id/btnIrRegistro"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:text="Crear cuenta" />

        <TextView
            android:id="@+id/tvMensaje"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="16dp"
            android:gravity="center"
            android:textSize="16sp" />
    </LinearLayout>
</ScrollView>
```

#### `res/layout/activity_registro.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical"
    android:gravity="center"
    android:padding="24dp">

    <TextView
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="Registro"
        android:textSize="28sp"
        android:textStyle="bold"
        android:layout_marginBottom="24dp" />

    <EditText
        android:id="@+id/etNombre"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:hint="Nombre"
        android:inputType="textPersonName" />

    <EditText
        android:id="@+id/etCorreo"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:hint="Correo"
        android:inputType="textEmailAddress" />

    <EditText
        android:id="@+id/etPassword"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:hint="Contrasena (min. 6)"
        android:inputType="textPassword" />

    <Button
        android:id="@+id/btnRegistrar"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="16dp"
        android:text="Registrarme" />

</LinearLayout>
```

#### `res/layout/activity_dispositivos.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical"
    android:padding="16dp">

    <TextView
        android:id="@+id/tvBienvenida"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="24dp"
        android:textSize="22sp"
        android:textStyle="bold" />

    <TextView
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="8dp"
        android:text="Agregar dispositivo"
        android:textStyle="bold" />

    <EditText
        android:id="@+id/etNombreDisp"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:hint="Nombre (ej. Sensor sala)" />

    <EditText
        android:id="@+id/etUbicacion"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:hint="Ubicacion (ej. Casa)" />

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="horizontal">

        <Button
            android:id="@+id/btnAgregar"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:text="Agregar" />

        <Button
            android:id="@+id/btnActualizar"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:layout_marginStart="8dp"
            android:text="Actualizar" />

        <Button
            android:id="@+id/btnSalir"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:layout_marginStart="8dp"
            android:text="Salir" />
    </LinearLayout>

    <TextView
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="8dp"
        android:text="Mis dispositivos (toca para ver, manten presionado para borrar)" />

    <ListView
        android:id="@+id/lvDispositivos"
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1" />
</LinearLayout>
```

#### `res/layout/activity_detalle.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<ScrollView xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent">

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="vertical"
        android:padding="16dp">

        <TextView
            android:id="@+id/tvNombre"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="24dp"
            android:text="Cargando..."
            android:textSize="22sp"
            android:textStyle="bold" />

        <TextView
            android:id="@+id/tvEstado"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:textSize="16sp" />

        <TextView
            android:id="@+id/tvTemperatura"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:gravity="center"
            android:text="-- C"
            android:textSize="56sp"
            android:textStyle="bold" />

        <TextView
            android:id="@+id/tvEstadisticas"
            android:layout_width="match_parent"
            android:layout_height="wrap_content" />

        <TextView
            android:id="@+id/tvRecomendacion"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="8dp" />

        <TextView
            android:id="@+id/tvAlerta"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="8dp"
            android:textColor="#D32F2F"
            android:textStyle="bold" />

        <com.example.monitortemp.GraficaView
            android:id="@+id/grafica"
            android:layout_width="match_parent"
            android:layout_height="200dp"
            android:layout_marginTop="12dp"
            android:background="#EEEEEE" />

        <TextView
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="16dp"
            android:text="Limite de temperatura (C)"
            android:textStyle="bold" />

        <LinearLayout
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:orientation="horizontal">

            <EditText
                android:id="@+id/etLimite"
                android:layout_width="0dp"
                android:layout_height="wrap_content"
                android:layout_weight="1"
                android:inputType="numberDecimal" />

            <Button
                android:id="@+id/btnGuardarLimite"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:text="Guardar" />
        </LinearLayout>

        <Button
            android:id="@+id/btnLed"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="8dp"
            android:text="Encender LED" />

        <Button
            android:id="@+id/btnCompartir"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:text="Compartir reporte" />

        <TextView
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="16dp"
            android:text="Historial (ultimas 20)"
            android:textStyle="bold" />

        <TextView
            android:id="@+id/tvHistorial"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:fontFamily="monospace" />
    </LinearLayout>
</ScrollView>
```

---

## Parte C: ESP32-C6 (Arduino IDE)

1. Abre `ESP32_MonitorTemp/ESP32_MonitorTemp.ino`.
2. Cambia los datos de arriba: nombre y clave del Wi-Fi, IP de tu PC, el `DISPOSITIVO_ID` que te dio la app y la misma `DEVICE_KEY` del `.env`.
3. **Tools → Board → esp32 → ESP32C6 Dev Module**, **USB CDC On Boot → Enabled**, elige el puerto y **Upload**.
4. Monitor Serie a 115200: debe salir `Conectado. IP: ...` y luego `Enviado: 31.5 C | LED: 0` cada 5 segundos.

> La PC, el celular y la ESP32 deben estar en la **misma red Wi-Fi**. La ESP32-C6 solo usa Wi-Fi de **2.4 GHz**.

#### `ESP32_MonitorTemp/ESP32_MonitorTemp.ino`

```cpp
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
```

---

## 4. Cómo ejecutar todo y qué se debe ver (flujo de la demostración)

1. PC: XAMPP con Apache y MySQL encendidos (Parte 0) y `python app.py` (Parte A).
2. App en tu Galaxy S25+ (Run ▶ con el cable USB y depuración USB activada) o en el emulador.
3. **Login**: escribe la IP de la PC → **Crear cuenta** → en **Registro** llena nombre, correo y contraseña → **Registrarme** → "Usuario registrado" y regresa al Login → escribe correo y contraseña → **Entrar**. En phpMyAdmin → `android_login` → `usuarios` aparece la cuenta con la contraseña cifrada.
4. **Dispositivos**: escribe "Sensor sala" / "Casa" → **Agregar** → sale "Agregado con ID 1". Aparece en la lista como *Desconectado*.
5. Pon ese ID en el sketch y súbelo a la ESP32 (o corre `python simulador.py` en otra ventana).
6. Pulsa **Actualizar**: ahora dice *En línea*. Tócalo.
7. **Detalle**: la temperatura cambia sola cada 3 s, salen min/max/promedio, la gráfica azul y el historial.
8. **Alerta**: pon un límite menor a la temperatura actual (ej. 20) → **Guardar**. En el siguiente dato sale "ALERTA: ..." en rojo y un aviso.
9. **Control**: **Encender LED** → en máx. 5 s se prende el LED de la placa y el Monitor Serie muestra `LED: 1`.
10. **Compartir reporte** → elige WhatsApp o Gmail.
11. Desconecta la ESP32 → a los 15 s el estado cambia a *Desconectado*.

> En el emulador la IP del servidor puede ser `10.0.2.2` (es la PC desde el emulador).

## 5. Fallos comunes

| Problema | Solución |
|---|---|
| App: "No hay conexion con XAMPP" | Apache apagado en XAMPP o falta copiar `android_login` a `C:\xampp\htdocs\`. |
| App: "Flask no pudo conectar con XAMPP (login.php)" | XAMPP apagado o `PHP_LOGIN` mal en `.env`. |
| Registro: "No se pudo registrar el usuario" | Ese correo ya existe en MySQL; usa otro o entra con él. |
| App: "No hay conexion" | Revisa la IP (`ipconfig`), que `app.py` esté corriendo y que el celular esté en el mismo Wi-Fi. |
| Funciona en la PC pero no desde el celular/ESP32 | Permite Python en el Firewall de Windows (Redes privadas). |
| `pip` no se reconoce | Reinstala Python marcando **Add Python to PATH**, o usa `py -m pip install -r requirements.txt`. |
| ESP32: `Error al enviar. Codigo: -1` | IP o puerto mal en `SERVIDOR`, o el Firewall bloquea. |
| ESP32: `Codigo: 401` | La `DEVICE_KEY` del sketch no es igual a la del `.env`. |
| ESP32: `Codigo: 404` | Ese `DISPOSITIVO_ID` no existe; agrégalo primero en la app. |
| Se queda en "Conectando a WiFi..." | Red de 5 GHz o clave mal; usa una red 2.4 GHz. |
| `CLEARTEXT communication not permitted` | Falta `android:usesCleartextTraffic="true"` en el Manifest. |
| La app abre con otra pantalla | El `<intent-filter>` LAUNCHER debe estar en `LoginActivity`. |
| La temperatura de la ESP32 sale alta (35-45 °C) | Es el sensor interno del chip; se calienta con el uso. Es normal. |

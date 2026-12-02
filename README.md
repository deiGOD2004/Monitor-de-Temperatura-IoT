# Monitor de Temperatura IoT

Proyecto integrador: ESP32-C6 + API REST (Flask) + SQLite + login con MySQL y PHP (XAMPP) + app Android (Java).

La ESP32-C6 lee su sensor de temperatura y lo envía por HTTP cada 5 segundos. El backend guarda las mediciones, genera alertas cuando se pasa el límite y regresa a la placa la orden del LED. La app Android permite registrarse, iniciar sesión, administrar dispositivos, ver datos actuales e históricos con gráfica y estadísticas, configurar el límite, ver alertas, controlar el LED y compartir un reporte.

## Arquitectura

```
ESP32-C6 --HTTP POST JSON--> Flask API REST --> SQLite (monitor.db)
                                  ^
                                  |  HTTP + JSON + token
                             App Android --registro.php / login.php--> XAMPP (PHP + MySQL)
```

Las cuentas de usuario viven en MySQL (`android_login/`). Flask confirma el login con `login.php` antes de entregar el token.

## Requisitos

- Python 3.10 o superior
- Android Studio (AGP 8.7.3, Gradle 8.11.1, compileSdk 35, minSdk 24)
- Arduino IDE con el core esp32 3.x y una placa ESP32-C6 (o `simulador.py`)
- PC, celular y placa en la misma red Wi-Fi 2.4 GHz

## Instalación y ejecución

### XAMPP (cuentas)

Encender Apache y MySQL, copiar `android_login/` a `C:\xampp\htdocs\` y ejecutar `base_datos.sql` en phpMyAdmin.

### Backend

```
cd backend
pip install -r requirements.txt
copy .env.example .env      (y cambia DEVICE_KEY)
python app.py
```

El servidor queda en `http://<IP de la PC>:5000`. La base de datos se crea sola con `schema.sql`.

### App Android

Abrir la carpeta `MonitorTemp` en Android Studio, esperar el Gradle Sync y ejecutar. En la pantalla de login escribir la IP de la PC.

### ESP32-C6

Abrir `ESP32_MonitorTemp/ESP32_MonitorTemp.ino`, poner Wi-Fi, IP del servidor, ID del dispositivo (lo da la app) y la `DEVICE_KEY` del `.env`. Subir con la placa **ESP32C6 Dev Module**.

Sin placa: `python simulador.py` (con `app.py` corriendo).

## API REST

| Método | Ruta | Descripción |
|---|---|---|
| POST | `/api/login` | Confirma correo/contraseña con `login.php` y devuelve token |
| GET | `/api/dispositivos` | Listar dispositivos del usuario |
| POST | `/api/dispositivos` | Agregar dispositivo |
| DELETE | `/api/dispositivos/<id>` | Eliminar dispositivo |
| GET | `/api/dispositivos/<id>` | Detalle, estadísticas, estado y última alerta |
| GET | `/api/dispositivos/<id>/mediciones` | Últimas 20 mediciones |
| PUT | `/api/dispositivos/<id>/limite` | Configurar límite |
| PUT | `/api/dispositivos/<id>/led` | Encender/apagar LED |
| POST | `/api/esp32/medicion` | Recibir medición de la placa (responde `1`/`0` para el LED) |

Las rutas de la app requieren el token en el encabezado `Authorization`. La ruta de la placa requiere la `DEVICE_KEY`.

## Seguridad

- Contraseñas guardadas con hash en MySQL (`password_hash` / `password_verify` en PHP).
- Token por sesión para cada usuario; cada usuario solo ve sus dispositivos.
- Clave del dispositivo en `.env` (no se sube al repositorio; se incluye `.env.example`).
- Validación de datos en la app y en el backend.

## Estructura

```
MonitorTemp/          Proyecto Android Studio
backend/              API Flask, esquema SQL, simulador, .env.example
android_login/        PHP + MySQL para registro y login (XAMPP)
ESP32_MonitorTemp/    Sketch de la ESP32-C6
```

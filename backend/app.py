# Backend del proyecto: API REST con Flask + SQLite
import os
import sqlite3
import uuid
from datetime import datetime

from dotenv import load_dotenv
from flask import Flask, request, jsonify
from werkzeug.security import generate_password_hash, check_password_hash

load_dotenv()
DEVICE_KEY = os.getenv("DEVICE_KEY", "clave123")
PUERTO = int(os.getenv("PUERTO", "5000"))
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

@app.route("/api/registro", methods=["POST"])
def registro():
    datos = request.get_json()
    nombre = datos.get("nombre", "").strip()
    correo = datos.get("correo", "").strip()
    password = datos.get("password", "")
    if nombre == "" or "@" not in correo or len(password) < 6:
        return jsonify({"error": "Datos invalidos"}), 400

    con = conectar()
    existe = con.execute("SELECT id FROM usuarios WHERE correo = ?", (correo,)).fetchone()
    if existe:
        con.close()
        return jsonify({"error": "El correo ya esta registrado"}), 400
    con.execute("INSERT INTO usuarios (nombre, correo, password_hash) VALUES (?, ?, ?)",
                (nombre, correo, generate_password_hash(password)))
    con.commit()
    con.close()
    return jsonify({"mensaje": "Usuario registrado"}), 201


@app.route("/api/login", methods=["POST"])
def login():
    datos = request.get_json()
    correo = datos.get("correo", "").strip()
    password = datos.get("password", "")

    con = conectar()
    u = con.execute("SELECT * FROM usuarios WHERE correo = ?", (correo,)).fetchone()
    if u is None or not check_password_hash(u["password_hash"], password):
        con.close()
        return jsonify({"error": "Correo o contrasena incorrectos"}), 401
    token = str(uuid.uuid4())
    con.execute("UPDATE usuarios SET token = ? WHERE id = ?", (token, u["id"]))
    con.commit()
    con.close()
    return jsonify({"token": token, "nombre": u["nombre"]})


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

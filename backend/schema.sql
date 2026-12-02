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

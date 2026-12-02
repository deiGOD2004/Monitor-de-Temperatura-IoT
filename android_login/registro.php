<?php
header("Content-Type: application/json");

require "conexion.php";

$datos = json_decode(file_get_contents("php://input"), true);

$nombre = $datos["nombre"] ?? "";
$correo = $datos["correo"] ?? "";
$password = $datos["password"] ?? "";

if (!$nombre || !$correo || !$password) {
   echo json_encode([
      "success" => false,
      "mensaje" => "Todos los campos son obligatorios"
   ]);
   exit;
}

$hash = password_hash($password, PASSWORD_DEFAULT);

try {
   $sql = "INSERT INTO usuarios
           (nombre, correo, password)
           VALUES (?, ?, ?)";

   $stmt = $conexion->prepare($sql);
   $stmt->execute([$nombre, $correo, $hash]);

   echo json_encode([
       "success" => true,
       "mensaje" => "Usuario registrado"
   ]);

} catch(PDOException $e) {
   echo json_encode([
       "success" => false,
       "mensaje" => "No se pudo registrar el usuario"
   ]);
}
?>

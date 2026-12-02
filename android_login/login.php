<?php
header("Content-Type: application/json");

require "conexion.php";

$datos = json_decode(file_get_contents("php://input"), true);

$correo = $datos["correo"] ?? "";
$password = $datos["password"] ?? "";

$sql = "SELECT * FROM usuarios WHERE correo = ?";

$stmt = $conexion->prepare($sql);
$stmt->execute([$correo]);

$usuario = $stmt->fetch(PDO::FETCH_ASSOC);

if ($usuario && password_verify($password, $usuario["password"])) {

    echo json_encode([
        "success" => true,
        "mensaje" => "Inicio de sesión correcto",
        "nombre" => $usuario["nombre"]
    ]);

} else {

    echo json_encode([
        "success" => false,
        "mensaje" => "Correo o contraseña incorrectos"
    ]);
}
?>

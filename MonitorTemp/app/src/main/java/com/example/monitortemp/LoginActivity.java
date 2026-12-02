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

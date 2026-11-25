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

    EditText etServidor, etNombre, etCorreo, etPassword;
    TextView tvMensaje;
    SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        etServidor = findViewById(R.id.etServidor);
        etNombre = findViewById(R.id.etNombre);
        etCorreo = findViewById(R.id.etCorreo);
        etPassword = findViewById(R.id.etPassword);
        tvMensaje = findViewById(R.id.tvMensaje);
        Button btnEntrar = findViewById(R.id.btnEntrar);
        Button btnRegistrar = findViewById(R.id.btnRegistrar);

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
        btnRegistrar.setOnClickListener(v -> registrar());
    }

    // Revisa los campos y prepara la direccion del servidor
    private boolean validar(boolean esRegistro) {
        String ip = etServidor.getText().toString().trim();
        String correo = etCorreo.getText().toString().trim();
        String password = etPassword.getText().toString();

        if (ip.equals("")) {
            tvMensaje.setText("Escribe la IP del servidor");
            return false;
        }
        if (esRegistro && etNombre.getText().toString().trim().equals("")) {
            tvMensaje.setText("Escribe tu nombre para registrarte");
            return false;
        }
        if (!correo.contains("@")) {
            tvMensaje.setText("Correo no valido");
            return false;
        }
        if (password.length() < 6) {
            tvMensaje.setText("La contrasena debe tener al menos 6 caracteres");
            return false;
        }
        Api.servidor = "http://" + ip + ":5000";
        prefs.edit().putString("ip", ip).apply();
        return true;
    }

    private void registrar() {
        if (!validar(true)) return;
        tvMensaje.setText("Registrando...");
        new Thread(() -> {
            try {
                JSONObject json = new JSONObject();
                json.put("nombre", etNombre.getText().toString().trim());
                json.put("correo", etCorreo.getText().toString().trim());
                json.put("password", etPassword.getText().toString());
                Api.peticion("POST", "/api/registro", json.toString());
                runOnUiThread(() -> tvMensaje.setText("Registro exitoso, ahora pulsa Entrar"));
            } catch (Exception e) {
                runOnUiThread(() -> tvMensaje.setText(e.getMessage()));
            }
        }).start();
    }

    private void entrar() {
        if (!validar(false)) return;
        tvMensaje.setText("Entrando...");
        new Thread(() -> {
            try {
                JSONObject json = new JSONObject();
                json.put("correo", etCorreo.getText().toString().trim());
                json.put("password", etPassword.getText().toString());
                String respuesta = Api.peticion("POST", "/api/login", json.toString());

                JSONObject datos = new JSONObject(respuesta);
                Api.token = datos.getString("token");
                prefs.edit()
                        .putString("token", Api.token)
                        .putString("servidor", Api.servidor)
                        .putString("nombre", datos.getString("nombre"))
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

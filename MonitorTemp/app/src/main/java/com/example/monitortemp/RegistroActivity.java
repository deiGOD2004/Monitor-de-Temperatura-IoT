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

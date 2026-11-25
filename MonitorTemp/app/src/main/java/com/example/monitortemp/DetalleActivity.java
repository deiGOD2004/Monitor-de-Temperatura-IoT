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

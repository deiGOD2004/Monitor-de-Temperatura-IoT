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

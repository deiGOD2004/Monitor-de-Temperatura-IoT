package com.example.monitortemp;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

// Clase de ayuda para hablar con el backend (API REST)
public class Api {

    public static String servidor = "";  // ej. http://192.168.1.100:5000
    public static String token = "";     // se llena al iniciar sesion

    // metodo: "GET", "POST", "PUT" o "DELETE"
    // ruta: ej. "/api/dispositivos"
    // json: lo que se manda (o null si no se manda nada)
    public static String peticion(String metodo, String ruta, String json) throws Exception {
        int codigo;
        String respuesta;
        try {
            URL url = new URL(servidor + ruta);
            HttpURLConnection con = (HttpURLConnection) url.openConnection();
            con.setRequestMethod(metodo);
            con.setConnectTimeout(5000);
            con.setReadTimeout(5000);
            con.setRequestProperty("Content-Type", "application/json");
            con.setRequestProperty("Authorization", token);

            if (json != null) {
                con.setDoOutput(true);
                OutputStream os = con.getOutputStream();
                os.write(json.getBytes("UTF-8"));
                os.close();
            }

            codigo = con.getResponseCode();
            InputStream is;
            if (codigo < 400) {
                is = con.getInputStream();
            } else {
                is = con.getErrorStream();
            }
            BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String linea;
            while ((linea = br.readLine()) != null) {
                sb.append(linea);
            }
            br.close();
            con.disconnect();
            respuesta = sb.toString();
        } catch (IOException e) {
            throw new Exception("No hay conexion con el servidor");
        }

        if (codigo >= 400) {
            String error = "Error " + codigo;
            try {
                error = new JSONObject(respuesta).getString("error");
            } catch (Exception e) {
                // la respuesta no era JSON, se queda "Error ###"
            }
            throw new Exception(error);
        }
        return respuesta;
    }
}

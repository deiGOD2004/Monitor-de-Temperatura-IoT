package com.example.monitortemp;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class Api {

    public static String servidor = "";
    public static String token = "";
    public static String php = "";  // ej. http://192.168.1.100/android_login/ (XAMPP)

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
            throw new Exception("No hay conexion");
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

    // Manda un JSON por POST a un archivo PHP de XAMPP (login.php o registro.php)
    // Igual que en la practica de Login con MySQL y PHP
    public static String peticionPhp(String archivo, String json) throws Exception {
        try {
            URL url = new URL(php + archivo);
            HttpURLConnection conexion = (HttpURLConnection) url.openConnection();
            conexion.setRequestMethod("POST");
            conexion.setConnectTimeout(5000);
            conexion.setReadTimeout(5000);
            conexion.setRequestProperty("Content-Type", "application/json");
            conexion.setDoOutput(true);

            OutputStream os = conexion.getOutputStream();
            os.write(json.getBytes("UTF-8"));
            os.close();

            BufferedReader lector = new BufferedReader(new InputStreamReader(conexion.getInputStream(), "UTF-8"));
            String respuesta = "";
            String linea;
            while ((linea = lector.readLine()) != null) {
                respuesta += linea;
            }
            lector.close();
            return respuesta;
        } catch (IOException e) {
            throw new Exception("No hay conexion con XAMPP");
        }
    }
}

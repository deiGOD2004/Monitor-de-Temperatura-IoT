package com.example.monitortemp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;

// Vista sencilla que dibuja una grafica de lineas con las temperaturas
public class GraficaView extends View {

    ArrayList<Double> datos = new ArrayList<>();
    double limite = 30;
    Paint linea = new Paint();
    Paint lineaLimite = new Paint();
    Paint texto = new Paint();

    public GraficaView(Context context, AttributeSet attrs) {
        super(context, attrs);
        linea.setColor(Color.BLUE);
        linea.setStrokeWidth(6);
        lineaLimite.setColor(Color.RED);
        lineaLimite.setStrokeWidth(3);
        texto.setColor(Color.DKGRAY);
        texto.setTextSize(32);
    }

    public void setDatos(ArrayList<Double> datos, double limite) {
        this.datos = datos;
        this.limite = limite;
        invalidate();  // vuelve a dibujar
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float ancho = getWidth();
        float alto = getHeight();

        if (datos.size() < 2) {
            canvas.drawText("Esperando datos...", 20, alto / 2, texto);
            return;
        }

        // Rango de la grafica: de la menor a la mayor temperatura (incluyendo el limite)
        double min = limite;
        double max = limite;
        for (double d : datos) {
            if (d < min) min = d;
            if (d > max) max = d;
        }
        min = min - 1;
        max = max + 1;

        // Linea roja del limite
        float yLimite = calcularY(limite, min, max, alto);
        canvas.drawLine(0, yLimite, ancho, yLimite, lineaLimite);
        canvas.drawText("Limite " + limite + " C", 10, yLimite - 10, texto);

        // Linea azul de temperaturas
        float paso = ancho / (datos.size() - 1);
        for (int i = 1; i < datos.size(); i++) {
            float x1 = (i - 1) * paso;
            float y1 = calcularY(datos.get(i - 1), min, max, alto);
            float x2 = i * paso;
            float y2 = calcularY(datos.get(i), min, max, alto);
            canvas.drawLine(x1, y1, x2, y2, linea);
        }
    }

    // Convierte una temperatura a una posicion en pantalla (arriba = mas caliente)
    private float calcularY(double valor, double min, double max, float alto) {
        return (float) (alto - (valor - min) / (max - min) * alto);
    }
}

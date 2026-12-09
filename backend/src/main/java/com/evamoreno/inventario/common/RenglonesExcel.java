package com.evamoreno.inventario.common;

import org.openpdf.text.FontFactory;
import org.openpdf.text.pdf.BaseFont;

/**
 * En cuántos renglones se parte un texto dentro de una celda de Excel, para darle a la fila el alto justo: al abrir el
 * archivo (sobre todo en el celular) Excel no lo ajusta solo y el texto se vería cortado.
 */
public final class RenglonesExcel {

    /** Las celdas usan Arial 10; Arial y Helvetica miden lo mismo. */
    private static final float TAMANO = 10f;
    private static final BaseFont LETRA = FontFactory.getFont(FontFactory.HELVETICA).getCalculatedBaseFont(false);
    private static final float ESPACIO = LETRA.getWidthPoint(" ", TAMANO);
    /** Una unidad de ancho de columna mide 5.25 puntos; se deja un margen. */
    private static final double PUNTOS_POR_UNIDAD = 5;

    private RenglonesExcel() {
    }

    /** @param ancho de la columna, en las unidades de Excel */
    public static int contar(String texto, double ancho) {
        if (texto == null) {
            return 1;
        }
        double disponible = ancho * PUNTOS_POR_UNIDAD;
        double usado = 0;
        int renglones = 1;
        for (String palabra : texto.split(" ")) {
            double largo = LETRA.getWidthPoint(palabra, TAMANO);
            if (usado > 0 && usado + largo > disponible) {
                renglones++;
                usado = 0;
            }
            for (; largo > disponible; largo -= disponible) { // una palabra más larga que la columna
                renglones++;
            }
            usado += largo + ESPACIO;
        }
        return renglones;
    }
}

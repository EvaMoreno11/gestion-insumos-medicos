package com.evamoreno.inventario.common;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.List;

import org.openpdf.text.pdf.PdfPTable;

/**
 * Arma un documento con encabezado, una tabla de productos y un final (el total), y lo acomoda en las hojas: si
 * juntando un poco las filas ocupa una hoja menos, las junta lo menos posible. Así el final tampoco queda solo en la
 * última hoja; si no alcanza con eso, pasan con él las últimas filas.
 */
public final class HojasPdf {

    // Las filas se juntan de a 0.5 puntos, hasta 3 (1 mm)
    private static final float PASO = 0.5f;
    private static final float MAXIMO = 3f;
    // Si ni así entra el final, estas filas pasan con él a la última hoja
    private static final int FILAS_CON_EL_FINAL = 2;

    private final int filas;
    private final Tabla tabla;

    private HojasPdf(int filas, Tabla tabla) {
        this.filas = filas;
        this.tabla = tabla;
    }

    /** Dibuja una parte de las filas: de {@code desde} hasta antes de {@code hasta}. */
    @FunctionalInterface
    public interface Tabla {
        PdfPTable con(int desde, int hasta);
    }

    /**
     * @param juntar          puntos que se le quitan al alto de cada fila
     * @param conUltimasFilas true: las últimas filas pasan a otra hoja, para que el final no quede solo
     */
    private record Acomodo(float juntar, boolean conUltimasFilas) {

        private static final Acomodo NORMAL = new Acomodo(0, false);
    }

    private record Medida(int hojas, boolean finalSolo) {
    }

    /** @param cierre lo que va después de la tabla, siempre entero en una hoja; null si no lleva */
    public static byte[] generar(List<PdfPTable> encabezado, int filas, Tabla tabla, PdfPTable cierre) {
        HojasPdf hojas = new HojasPdf(filas, tabla);
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        hojas.dibujar(salida, encabezado, cierre, cierre == null ? Acomodo.NORMAL : hojas.acomodar(encabezado, cierre));
        return salida.toByteArray();
    }

    private Acomodo acomodar(List<PdfPTable> encabezado, PdfPTable cierre) {
        // Al medir, en lugar del encabezado y del final va un espacio del mismo alto: sus imágenes son lo que más tarda
        List<PdfPTable> arriba = encabezado.isEmpty() ? encabezado : List.of(EstiloPdf.espacio(encabezado));
        PdfPTable abajo = EstiloPdf.espacio(List.of(cierre));
        Medida normal = dibujar(OutputStream.nullOutputStream(), arriba, abajo, Acomodo.NORMAL);
        if (normal.hojas() == 1) {
            return Acomodo.NORMAL;
        }
        for (float puntos = PASO; puntos <= MAXIMO; puntos += PASO) {
            Acomodo acomodo = new Acomodo(puntos, false);
            Medida medida = dibujar(OutputStream.nullOutputStream(), arriba, abajo, acomodo);
            if (medida.hojas() < normal.hojas() && !medida.finalSolo()) {
                return acomodo;
            }
        }
        return new Acomodo(0, normal.finalSolo() && filas > FILAS_CON_EL_FINAL);
    }

    private Medida dibujar(OutputStream salida, List<PdfPTable> encabezado, PdfPTable cierre, Acomodo acomodo) {
        EstiloPdf.Hojas documento = EstiloPdf.documento(salida);
        documento.open();
        encabezado.forEach(documento::add);
        int corte = filas - (acomodo.conUltimasFilas() ? FILAS_CON_EL_FINAL : 0);
        documento.add(tabla(0, corte, acomodo));
        if (corte < filas) {
            documento.newPage();
            documento.add(tabla(corte, filas, acomodo));
        }
        int hojaDeLaTabla = documento.actual();
        if (cierre != null) {
            cierre.setKeepTogether(true);
            documento.add(cierre);
        }
        int hojas = documento.actual();
        documento.close();
        return new Medida(hojas, hojas > hojaDeLaTabla);
    }

    private PdfPTable tabla(int desde, int hasta, Acomodo acomodo) {
        PdfPTable parte = tabla.con(desde, hasta);
        EstiloPdf.juntarFilas(parte, acomodo.juntar());
        return parte;
    }
}

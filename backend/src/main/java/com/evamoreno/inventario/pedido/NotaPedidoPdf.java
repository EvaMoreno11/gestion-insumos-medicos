package com.evamoreno.inventario.pedido;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.openpdf.text.Element;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;

import com.evamoreno.inventario.common.EstiloPdf;
import com.evamoreno.inventario.common.EstiloPdf.Dato;

/**
 * Dibuja la nota de pedido en PDF (A4) con OpenPDF, con el estilo de una factura (ver {@link EstiloPdf}).
 * Si es "Solo tabla", dibuja únicamente la tabla de productos con el total.
 * Con el mismo diseño dibuja la cotización y la hoja para alistar (esta, sin logo, precios ni total).
 */
final class NotaPedidoPdf {

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    // N° | Descripción | Presentación | Laboratorio | Lote | F.V. | Cant. | Precio | Total
    // Total con espacio para montos de hasta 6 cifras ("123,456.78") sin partirse en dos líneas.
    // Lote con espacio para números de hasta ~11 caracteres ("A12345678BX") en una línea, con la misma letra.
    private static final float[] ANCHOS = { 19f, 152f, 64f, 68f, 64f, 42f, 32f, 44f, 54f };
    private static final String[] TITULOS = { "N°", "DESCRIPCIÓN", "PRESENTACIÓN", "LABORATORIO", "LOTE", "F.V.",
            "CANT.", "PRECIO\n(inc. IGV)", "TOTAL\n(inc. IGV)" };
    // Para alistar: las mismas columnas sin Precio ni Total (el mismo ancho total)
    private static final float[] ANCHOS_ALISTAR = { 19f, 208f, 78f, 78f, 72f, 46f, 38f };

    // Para ahorrar una hoja, las filas se juntan de a 0.5 puntos, hasta 3 (1 mm)
    private static final float PASO = 0.5f;
    private static final float MAXIMO = 3f;
    // Si ni así entra el total, estas filas pasan con él a la última hoja
    private static final int FILAS_CON_EL_TOTAL = 2;

    /**
     * Cómo se acomoda la nota en las hojas.
     *
     * @param juntar          puntos que se le quitan al alto de cada fila
     * @param conUltimasFilas true: las últimas filas pasan a otra hoja, para que el total no quede solo
     */
    private record Acomodo(float juntar, boolean conUltimasFilas) {

        private static final Acomodo NORMAL = new Acomodo(0, false);
    }

    private record Medida(int hojas, boolean totalSolo) {
    }

    private NotaPedidoPdf() {
    }

    static byte[] generar(NotaPedido nota) {
        List<PdfPTable> encabezado = nota.soloTabla() ? List.of() : encabezado(nota);
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        dibujar(salida, nota, encabezado, acomodar(nota, encabezado));
        return salida.toByteArray();
    }

    /**
     * Si juntando un poco las filas la nota ocupa una hoja menos, las junta lo menos posible. Así el total tampoco
     * queda solo en la última hoja; si no alcanza con eso, pasan con él las últimas filas.
     */
    private static Acomodo acomodar(NotaPedido nota, List<PdfPTable> encabezado) {
        if (!conPrecios(nota)) {
            return Acomodo.NORMAL;
        }
        Medida normal = medir(nota, encabezado, Acomodo.NORMAL);
        if (normal.hojas() == 1) {
            return Acomodo.NORMAL;
        }
        for (float puntos = PASO; puntos <= MAXIMO; puntos += PASO) {
            Acomodo acomodo = new Acomodo(puntos, false);
            Medida medida = medir(nota, encabezado, acomodo);
            if (medida.hojas() < normal.hojas() && !medida.totalSolo()) {
                return acomodo;
            }
        }
        return new Acomodo(0, normal.totalSolo() && nota.filas().size() > FILAS_CON_EL_TOTAL);
    }

    private static Medida medir(NotaPedido nota, List<PdfPTable> encabezado, Acomodo acomodo) {
        return dibujar(OutputStream.nullOutputStream(), nota,
                encabezado.isEmpty() ? encabezado : List.of(EstiloPdf.espacio(encabezado)), acomodo);
    }

    private static Medida dibujar(OutputStream salida, NotaPedido nota, List<PdfPTable> encabezado, Acomodo acomodo) {
        EstiloPdf.Hojas documento = EstiloPdf.documento(salida);
        documento.open();
        encabezado.forEach(documento::add);
        List<NotaPedido.Fila> filas = nota.filas();
        int corte = filas.size() - (acomodo.conUltimasFilas() ? FILAS_CON_EL_TOTAL : 0);
        documento.add(tabla(filas.subList(0, corte), conPrecios(nota), acomodo.juntar()));
        if (corte < filas.size()) {
            documento.newPage();
            documento.add(tabla(filas.subList(corte, filas.size()), conPrecios(nota), acomodo.juntar()));
        }
        int hojaDeLaTabla = documento.actual();
        if (conPrecios(nota)) {
            documento.add(total(nota));
        }
        int hojas = documento.actual();
        documento.close();
        return new Medida(hojas, hojas > hojaDeLaTabla);
    }

    /** La hoja para alistar no lleva precios ni total. */
    private static boolean conPrecios(NotaPedido nota) {
        return nota.hoja() != NotaPedido.Hoja.ALISTAR;
    }

    // ------------------------------------------------------------------ secciones

    private static List<PdfPTable> encabezado(NotaPedido nota) {
        return List.of(
                EstiloPdf.encabezado(nota.logo(), nota.negocio(), nota.negocioDireccion(), nota.negocioTelefono(),
                        titulo(nota.hoja()), numero(nota)),
                EstiloPdf.datos(
                        List.of(new Dato("Cliente", nota.cliente()),
                                new Dato(nota.etiquetaDocumento(), nota.clienteDocumento()),
                                new Dato("Local", nota.local()),
                                new Dato("Punto de llegada", nota.puntoLlegada()),
                                new Dato("Punto de partida", nota.negocioDireccion())),
                        List.of(new Dato("Fecha", nota.fecha().format(FECHA)),
                                new Dato("Contacto", nota.contacto()))));
    }

    private static String titulo(NotaPedido.Hoja hoja) {
        return switch (hoja) {
            case NOTA -> "NOTA DE PEDIDO";
            case COTIZACION -> "COTIZACIÓN";
            case ALISTAR -> "PARA ALISTAR";
        };
    }

    /** La cotización y la hoja para alistar no tienen número. */
    private static String numero(NotaPedido nota) {
        if (nota.hoja() != NotaPedido.Hoja.NOTA) {
            return null;
        }
        return nota.esBorrador() ? "BORRADOR" : "N° " + nota.numero();
    }

    private static PdfPTable tabla(List<NotaPedido.Fila> filas, boolean conPrecios, float juntar) {
        PdfPTable tabla = conPrecios ? EstiloPdf.tabla(ANCHOS, TITULOS)
                : EstiloPdf.tabla(ANCHOS_ALISTAR, Arrays.copyOf(TITULOS, ANCHOS_ALISTAR.length));
        for (NotaPedido.Fila f : filas) {
            celda(tabla, f.numero() == null ? "" : f.numero().toString(), Element.ALIGN_CENTER);
            celda(tabla, f.descripcion(), Element.ALIGN_LEFT);
            celda(tabla, f.presentacion(), Element.ALIGN_LEFT);
            celda(tabla, f.laboratorio(), Element.ALIGN_LEFT);
            tabla.addCell(EstiloPdf.celda(f.lote(),
                    NotaPedido.FALTA.equals(f.lote()) ? EstiloPdf.CELDA_CHICA_NEGRITA : EstiloPdf.CELDA_CHICA,
                    Element.ALIGN_CENTER));
            celda(tabla, f.vencimiento(), Element.ALIGN_CENTER);
            celda(tabla, String.valueOf(f.cantidad()), Element.ALIGN_CENTER);
            if (conPrecios) {
                celda(tabla, dinero(f.precio()), Element.ALIGN_RIGHT);
                celda(tabla, dinero(f.total()), Element.ALIGN_RIGHT);
            }
        }
        EstiloPdf.juntarFilas(tabla, juntar);
        return tabla;
    }

    /** "TOTAL S/  1,461.50" debajo de la tabla, a la derecha y sin recuadro. */
    private static PdfPTable total(NotaPedido nota) {
        PdfPTable tabla = new PdfPTable(new float[] { 80f, 20f });
        tabla.setWidthPercentage(100);
        for (String texto : List.of("TOTAL S/", dinero(nota.total()))) {
            PdfPCell celda = EstiloPdf.celda(texto, EstiloPdf.TOTAL, Element.ALIGN_RIGHT);
            celda.setNoWrap(true);
            celda.setPaddingTop(7);
            tabla.addCell(celda);
        }
        return tabla;
    }

    // ------------------------------------------------------------------ utilidades

    private static void celda(PdfPTable tabla, String texto, int alineacion) {
        tabla.addCell(EstiloPdf.celda(texto, EstiloPdf.CELDA_CHICA, alineacion));
    }

    private static String dinero(BigDecimal valor) {
        return valor == null ? "" : String.format(Locale.US, "%,.2f", valor);
    }
}

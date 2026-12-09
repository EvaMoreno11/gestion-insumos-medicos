package com.evamoreno.inventario.pedido;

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
import com.evamoreno.inventario.common.HojasPdf;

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

    private NotaPedidoPdf() {
    }

    static byte[] generar(NotaPedido nota) {
        return HojasPdf.generar(nota.soloTabla() ? List.of() : encabezado(nota), nota.filas().size(),
                (desde, hasta) -> tabla(nota.filas().subList(desde, hasta), conPrecios(nota)),
                conPrecios(nota) ? total(nota) : null);
    }

    /** La hoja para alistar no lleva precios ni total. */
    private static boolean conPrecios(NotaPedido nota) {
        return nota.hoja() != NotaPedido.Hoja.ALISTAR;
    }

    // ------------------------------------------------------------------ secciones

    private static List<PdfPTable> encabezado(NotaPedido nota) {
        return List.of(
                EstiloPdf.encabezado(nota.logo(), nota.negocio(),
                        List.of(new Dato("", nota.negocioDireccion()), new Dato("Tel. ", nota.negocioTelefono())),
                        titulo(nota.hoja()) + numero(nota)),
                EstiloPdf.datos(
                        List.of(new Dato("Cliente", nota.cliente()),
                                new Dato(nota.etiquetaDocumento(), nota.clienteDocumento()),
                                new Dato("Local", nota.local()),
                                new Dato("Punto de llegada", nota.puntoLlegada()),
                                new Dato("Punto de partida", nota.negocioDireccion())),
                        List.of(new Dato("Fecha", nota.fecha().format(FECHA)),
                                new Dato("Contacto", nota.contacto())),
                        48));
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
            return "";
        }
        return nota.esBorrador() ? "\nBORRADOR" : "\nN° " + nota.numero();
    }

    private static PdfPTable tabla(List<NotaPedido.Fila> filas, boolean conPrecios) {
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

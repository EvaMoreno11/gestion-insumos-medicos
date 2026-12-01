package com.evamoreno.inventario.pedido;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PageMargin;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFRichTextString;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Dibuja la nota de pedido en Excel (.xlsx) con Apache POI, lista para imprimir en A4.
 * Si es "Solo tabla", la hoja tiene únicamente la tabla de productos con el total.
 * Antes del lote y del vencimiento van las celdas "LOTE:" y "VCTO:": al copiar la fila para facturar en
 * MiFact (descripción, presentación, laboratorio, lote y vencimiento) se copian también esas palabras.
 * Los totales son fórmulas, pero se guardan ya calculados para que también se vean
 * en visores que no recalculan (por ejemplo, la vista previa del iPhone).
 */
final class NotaPedidoExcel {

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final byte[] AZUL = { 0x1F, 0x4E, 0x79 };
    private static final byte[] GRIS_CLARO = { (byte) 0xF2, (byte) 0xF2, (byte) 0xF2 };
    private static final byte[] GRIS_BORDE = { (byte) 0xA6, (byte) 0xA6, (byte) 0xA6 };
    private static final byte[] GRIS_TEXTO = { 0x59, 0x59, 0x59 };
    private static final byte[] BLANCO = { (byte) 0xFF, (byte) 0xFF, (byte) 0xFF };

    // N° | Descripción | Presentación | Laboratorio | "LOTE:" | Lote | "VCTO:" | F.V. | Cant. | Precio | Total
    // Total con espacio para montos de hasta 6 cifras: en Excel un número que no cabe se ve como "#####"
    private static final double[] ANCHOS = { 4.5, 25.5, 13, 13.5, 6.5, 11, 7, 8.5, 6.5, 9, 12 };
    private static final String[] TITULOS = { "N°", "DESCRIPCIÓN", "PRESENTACIÓN", "LABORATORIO", "LOTE", null, "F.V.", null,
            "CANT.", "PRECIO\n(inc. IGV)", "TOTAL\n(inc. IGV)" };
    private static final int ULTIMA_COLUMNA = 10; // Total
    private static final int FILA_TITULOS_NOTA = 8; // fila 9 de Excel, debajo del encabezado
    private static final float ALTO_FILA = 30f;

    private final XSSFWorkbook libro = new XSSFWorkbook();
    private final XSSFSheet hoja;
    /** Fila donde empieza la tabla: debajo del encabezado, o la primera si es "Solo tabla". */
    private final int filaTitulos;

    private NotaPedidoExcel(boolean soloTabla) {
        hoja = libro.createSheet(soloTabla ? "Pedido" : "Nota de pedido");
        filaTitulos = soloTabla ? 0 : FILA_TITULOS_NOTA;
    }

    static byte[] generar(NotaPedido nota) {
        NotaPedidoExcel excel = new NotaPedidoExcel(nota.soloTabla());
        try (excel.libro) {
            excel.dibujar(nota);
            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            excel.libro.write(salida);
            return salida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void dibujar(NotaPedido nota) {
        hoja.setDisplayGridlines(false);
        for (int i = 0; i < ANCHOS.length; i++) {
            hoja.setColumnWidth(i, (int) Math.round(ANCHOS[i] * 256));
        }
        if (!nota.soloTabla()) {
            encabezado(nota);
            datosDelCliente(nota);
        }
        int ultima = tabla(nota);
        configurarImpresion(ultima);
        libro.getCreationHelper().createFormulaEvaluator().evaluateAll(); // deja los totales ya calculados
    }

    // ------------------------------------------------------------------ secciones

    private void encabezado(NotaPedido nota) {
        XSSFRow fila1 = fila(0, 24);
        XSSFRow fila2 = fila(1, 22);
        hoja.addMergedRegion(new CellRangeAddress(0, 0, 0, 4));
        hoja.addMergedRegion(new CellRangeAddress(1, 1, 0, 4));
        hoja.addMergedRegion(new CellRangeAddress(0, 0, 8, ULTIMA_COLUMNA));
        hoja.addMergedRegion(new CellRangeAddress(1, 1, 8, ULTIMA_COLUMNA));

        celda(fila1, 0, nota.negocio(), estilo(fuente(15, true, AZUL), HorizontalAlignment.LEFT, null, false));
        celda(fila2, 0, nota.negocioContacto(), estilo(fuente(10, false, GRIS_TEXTO), HorizontalAlignment.LEFT, null, false));

        XSSFCellStyle titulo = estilo(fuente(12, true, BLANCO), HorizontalAlignment.CENTER, AZUL, true);
        XSSFCellStyle numero = estilo(fuente(12, true, null), HorizontalAlignment.CENTER, null, true);
        for (int c = 8; c <= ULTIMA_COLUMNA; c++) {
            celda(fila1, c, c == 8 ? "NOTA DE PEDIDO" : null, titulo);
            celda(fila2, c, c == 8 ? (nota.esBorrador() ? "BORRADOR" : "N° " + nota.numero()) : null, numero);
        }
    }

    private void datosDelCliente(NotaPedido nota) {
        String[][] izquierda = {
                { "Cliente:", nota.cliente() },
                { "Local:", nota.local() },
                { "Punto de llegada:", nota.puntoLlegada() },
                { "Punto de partida:", nota.negocioDireccion() },
        };
        String[][] derecha = {
                { "Fecha:", nota.fecha().format(FECHA) },
                { nota.etiquetaDocumento(), nota.clienteDocumento() },
                { "Contacto:", nota.contacto() },
        };
        // No se muestran renglones vacíos (p. ej. "Local" si el cliente tiene uno solo). Son 4 renglones como
        // máximo (filas 4 a 7 de Excel), así la tabla siempre empieza en la misma fila.
        List<String[]> deLaIzquierda = conValor(izquierda);
        List<String[]> deLaDerecha = conValor(derecha);
        XSSFCellStyle estilo = estilo(fuente(10.5, false, null), HorizontalAlignment.LEFT, null, false);
        for (int i = 0; i < Math.max(deLaIzquierda.size(), deLaDerecha.size()); i++) {
            int r = 3 + i;
            XSSFRow fila = fila(r, 19);
            if (i < deLaIzquierda.size()) {
                hoja.addMergedRegion(new CellRangeAddress(r, r, 0, 3));
                etiquetaYValor(fila, 0, deLaIzquierda.get(i)[0], deLaIzquierda.get(i)[1], estilo);
            }
            if (i < deLaDerecha.size()) {
                hoja.addMergedRegion(new CellRangeAddress(r, r, 4, ULTIMA_COLUMNA));
                etiquetaYValor(fila, 4, deLaDerecha.get(i)[0], deLaDerecha.get(i)[1], estilo);
            }
        }
    }

    private static List<String[]> conValor(String[][] pares) {
        return Arrays.stream(pares).filter(par -> par[1] != null && !par[1].isBlank()).toList();
    }

    /** @return índice de la última fila usada */
    private int tabla(NotaPedido nota) {
        XSSFRow titulos = fila(filaTitulos, 30);
        XSSFCellStyle estiloTitulo = estilo(fuente(8.5, true, BLANCO), HorizontalAlignment.CENTER, AZUL, true);
        estiloTitulo.setWrapText(true);
        for (int c = 0; c < TITULOS.length; c++) {
            celda(titulos, c, TITULOS[c], estiloTitulo);
        }
        hoja.addMergedRegion(new CellRangeAddress(filaTitulos, filaTitulos, 4, 5));
        hoja.addMergedRegion(new CellRangeAddress(filaTitulos, filaTitulos, 6, 7));

        XSSFFont normal = fuente(10, false, null);
        XSSFCellStyle centro = estilo(normal, HorizontalAlignment.CENTER, null, true);
        XSSFCellStyle texto = estilo(normal, HorizontalAlignment.LEFT, null, true);
        texto.setWrapText(true);
        XSSFCellStyle dinero = estilo(normal, HorizontalAlignment.RIGHT, null, true);
        dinero.setDataFormat(libro.createDataFormat().getFormat("#,##0.00"));

        int r = filaTitulos;
        for (NotaPedido.Fila f : nota.filas()) {
            XSSFRow fila = fila(++r, ALTO_FILA);
            XSSFCell numero = fila.createCell(0);
            numero.setCellStyle(centro);
            if (f.numero() != null) {
                numero.setCellValue(f.numero());
            }
            celda(fila, 1, f.descripcion(), texto);
            celda(fila, 2, f.presentacion(), texto);
            celda(fila, 3, f.laboratorio(), texto);
            // Sin lote o sin vencimiento, la palabra tampoco va (no queda un "LOTE:" suelto)
            celda(fila, 4, tiene(f.lote()) ? "LOTE:" : null, centro);
            celda(fila, 5, f.lote(), centro);
            celda(fila, 6, tiene(f.vencimiento()) ? "VCTO:" : null, centro);
            celda(fila, 7, f.vencimiento(), centro);
            XSSFCell cantidad = fila.createCell(8);
            cantidad.setCellStyle(centro);
            cantidad.setCellValue(f.cantidad());
            XSSFCell precio = fila.createCell(9);
            precio.setCellStyle(dinero);
            XSSFCell total = fila.createCell(ULTIMA_COLUMNA);
            total.setCellStyle(dinero);
            if (f.precio() != null) {
                precio.setCellValue(f.precio().doubleValue());
                total.setCellFormula("ROUND(I" + (r + 1) + "*J" + (r + 1) + ",2)");
            }
        }

        int primera = filaTitulos + 2; // en numeración de Excel
        int ultimaDeDatos = r + 1;
        XSSFRow filaTotal = fila(++r, ALTO_FILA);
        // "TOTAL S/" en F.V. + Cant. y el monto en Precio + Total: así un total grande se ve completo
        hoja.addMergedRegion(new CellRangeAddress(r, r, 7, 8));
        hoja.addMergedRegion(new CellRangeAddress(r, r, 9, ULTIMA_COLUMNA));
        XSSFCellStyle etiqueta = estilo(fuente(12, true, null), HorizontalAlignment.RIGHT, GRIS_CLARO, true);
        XSSFCellStyle valor = estilo(fuente(12, true, null), HorizontalAlignment.RIGHT, GRIS_CLARO, true);
        valor.setDataFormat(libro.createDataFormat().getFormat("#,##0.00"));
        for (int c = 7; c <= 8; c++) {
            celda(filaTotal, c, c == 7 ? "TOTAL S/" : null, etiqueta);
        }
        celda(filaTotal, ULTIMA_COLUMNA, null, valor); // parte de la celda unida: lleva el mismo fondo y borde
        XSSFCell total = filaTotal.createCell(9);
        total.setCellStyle(valor);
        if (nota.filas().isEmpty()) {
            total.setCellValue(0);
        } else {
            total.setCellFormula("SUM(K" + primera + ":K" + ultimaDeDatos + ")");
        }
        return r;
    }

    private void configurarImpresion(int ultimaFila) {
        PrintSetup impresion = hoja.getPrintSetup();
        impresion.setPaperSize(PrintSetup.A4_PAPERSIZE);
        impresion.setLandscape(false);
        impresion.setFitWidth((short) 1);
        impresion.setFitHeight((short) 0);
        hoja.setFitToPage(true);
        hoja.setAutobreaks(true);
        hoja.setHorizontallyCenter(true);
        hoja.setRepeatingRows(new CellRangeAddress(filaTitulos, filaTitulos, 0, ULTIMA_COLUMNA)); // títulos en cada hoja
        libro.setPrintArea(0, 0, ULTIMA_COLUMNA, 0, ultimaFila);
        hoja.setMargin(PageMargin.LEFT, 0.35);
        hoja.setMargin(PageMargin.RIGHT, 0.35);
        hoja.setMargin(PageMargin.TOP, 0.5);
        hoja.setMargin(PageMargin.BOTTOM, 0.6);
        hoja.getFooter().setCenter("&8Página &P de &N");
    }

    // ------------------------------------------------------------------ utilidades

    private static boolean tiene(String valor) {
        return valor != null && !valor.isBlank();
    }

    private XSSFRow fila(int indice, float alto) {
        XSSFRow fila = hoja.createRow(indice);
        fila.setHeightInPoints(alto);
        return fila;
    }

    private static void celda(XSSFRow fila, int columna, String valor, XSSFCellStyle estilo) {
        XSSFCell celda = fila.createCell(columna);
        celda.setCellStyle(estilo);
        if (valor != null && !valor.isBlank()) {
            celda.setCellValue(valor);
        }
    }

    /** "Cliente:  Botica Demo" con la etiqueta en negrita, en una sola celda. */
    private void etiquetaYValor(XSSFRow fila, int columna, String etiqueta, String valor, XSSFCellStyle estilo) {
        XSSFRichTextString texto = new XSSFRichTextString();
        texto.append(etiqueta + "  ", fuente(10.5, true, null));
        texto.append(valor, fuente(10.5, false, null));
        XSSFCell celda = fila.createCell(columna);
        celda.setCellStyle(estilo);
        celda.setCellValue(texto);
    }

    private XSSFFont fuente(double tamano, boolean negrita, byte[] color) {
        XSSFFont fuente = libro.createFont();
        fuente.setFontName("Arial");
        fuente.setFontHeight(tamano);
        fuente.setBold(negrita);
        if (color != null) {
            fuente.setColor(new XSSFColor(color, null));
        }
        return fuente;
    }

    private XSSFCellStyle estilo(XSSFFont fuente, HorizontalAlignment alineacion, byte[] fondo, boolean bordes) {
        XSSFCellStyle estilo = libro.createCellStyle();
        estilo.setFont(fuente);
        estilo.setAlignment(alineacion);
        estilo.setVerticalAlignment(VerticalAlignment.CENTER);
        if (fondo != null) {
            estilo.setFillForegroundColor(new XSSFColor(fondo, null));
            estilo.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        }
        if (bordes) {
            XSSFColor gris = new XSSFColor(GRIS_BORDE, null);
            estilo.setBorderTop(BorderStyle.THIN);
            estilo.setBorderBottom(BorderStyle.THIN);
            estilo.setBorderLeft(BorderStyle.THIN);
            estilo.setBorderRight(BorderStyle.THIN);
            estilo.setTopBorderColor(gris);
            estilo.setBottomBorderColor(gris);
            estilo.setLeftBorderColor(gris);
            estilo.setRightBorderColor(gris);
        }
        return estilo;
    }
}

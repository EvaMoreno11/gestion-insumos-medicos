package com.evamoreno.inventario.pedido;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PageMargin;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.RegionUtil;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFRichTextString;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import com.evamoreno.inventario.common.RenglonesExcel;

/**
 * Dibuja la nota de pedido en Excel (.xlsx) con Apache POI, lista para imprimir en A4. Va en blanco y negro y con
 * líneas finas, como el PDF (pero sin logo y con las esquinas rectas).
 * Si es "Solo tabla", la hoja tiene únicamente la tabla de productos con el total.
 * Antes del lote y del vencimiento van las celdas "LOTE:" y "VCTO:": al copiar la fila para facturar en
 * MiFact (descripción, presentación, laboratorio, lote y vencimiento) se copian también esas palabras.
 * Los totales son fórmulas, pero se guardan ya calculados para que también se vean
 * en visores que no recalculan (por ejemplo, la vista previa del iPhone).
 */
final class NotaPedidoExcel {

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final byte[] NEGRO = { 0, 0, 0 };
    private static final byte[] RAYA = { (byte) 0xCC, (byte) 0xCC, (byte) 0xCC };

    // N° | Descripción | Presentación | Laboratorio | "LOTE:" | Lote | "VCTO:" | F.V. | Cant. | Precio | Total
    // Total con espacio para montos de hasta 6 cifras: en Excel un número que no cabe se ve como "#####"
    private static final double[] ANCHOS = { 4.5, 25.5, 13, 13.5, 6.5, 11, 7, 8.5, 6.5, 9, 12 };
    private static final String[] TITULOS = { "N°", "DESCRIPCIÓN", "PRESENTACIÓN", "LABORATORIO", "LOTE", null, "F.V.", null,
            "CANT.", "PRECIO\n(inc. IGV)", "TOTAL\n(inc. IGV)" };
    private static final int ULTIMA_COLUMNA = 10; // Total
    private static final int FILA_TITULOS_NOTA = 8; // fila 9 de Excel, debajo del encabezado

    private final XSSFWorkbook libro = new XSSFWorkbook();
    private final XSSFSheet hoja;
    /** Fila donde empieza la tabla: debajo del encabezado, o la primera si es "Solo tabla". */
    private final int filaTitulos;
    /** Estilos de la tabla, para no crear uno por celda. */
    private final Map<String, XSSFCellStyle> estilos = new HashMap<>();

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

        celda(fila1, 0, nota.negocio(), estilo(fuente(15, true), HorizontalAlignment.LEFT));
        celda(fila2, 0, nota.negocioContacto(), estilo(fuente(10, false), HorizontalAlignment.LEFT));
        XSSFCellStyle titulo = estilo(fuente(12, true), HorizontalAlignment.CENTER);
        celda(fila1, 8, "NOTA DE PEDIDO", titulo);
        celda(fila2, 8, nota.esBorrador() ? "BORRADOR" : "N° " + nota.numero(), titulo);
        recuadro(new CellRangeAddress(0, 1, 8, ULTIMA_COLUMNA));
    }

    private void datosDelCliente(NotaPedido nota) {
        String[][] izquierda = {
                { "Cliente", nota.cliente() },
                { "Local", nota.local() },
                { "Punto de llegada", nota.puntoLlegada() },
                { "Punto de partida", nota.negocioDireccion() },
        };
        String[][] derecha = {
                { "Fecha", nota.fecha().format(FECHA) },
                { nota.etiquetaDocumento(), nota.clienteDocumento() },
                { "Contacto", nota.contacto() },
        };
        // No se muestran renglones vacíos (p. ej. "Local" si el cliente tiene uno solo). Son 4 renglones como
        // máximo (filas 4 a 7 de Excel), así la tabla siempre empieza en la misma fila.
        List<String[]> deLaIzquierda = conValor(izquierda);
        List<String[]> deLaDerecha = conValor(derecha);
        XSSFCellStyle estilo = estilo(fuente(10.5, false), HorizontalAlignment.LEFT);
        estilo.setShrinkToFit(true); // una dirección larga se achica en vez de cortarse
        int renglones = Math.max(deLaIzquierda.size(), deLaDerecha.size());
        for (int i = 0; i < renglones; i++) {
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
        recuadro(new CellRangeAddress(3, 2 + renglones, 0, ULTIMA_COLUMNA));
    }

    private static List<String[]> conValor(String[][] pares) {
        return Arrays.stream(pares).filter(par -> par[1] != null && !par[1].isBlank()).toList();
    }

    /** @return índice de la última fila usada */
    private int tabla(NotaPedido nota) {
        XSSFRow titulos = fila(filaTitulos, 30);
        for (int c = 0; c < TITULOS.length; c++) {
            celda(titulos, c, TITULOS[c], deLaTabla(c, true, true));
        }
        hoja.addMergedRegion(new CellRangeAddress(filaTitulos, filaTitulos, 4, 5));
        hoja.addMergedRegion(new CellRangeAddress(filaTitulos, filaTitulos, 6, 7));

        int r = filaTitulos;
        int ultima = filaTitulos + nota.filas().size();
        for (NotaPedido.Fila f : nota.filas()) {
            XSSFRow fila = fila(++r, alto(f));
            for (int c = 0; c <= ULTIMA_COLUMNA; c++) {
                fila.createCell(c).setCellStyle(deLaTabla(c, false, r == ultima));
            }
            if (f.numero() != null) {
                fila.getCell(0).setCellValue(f.numero());
            }
            valor(fila, 1, f.descripcion());
            valor(fila, 2, f.presentacion());
            valor(fila, 3, f.laboratorio());
            // Sin lote o sin vencimiento, la palabra tampoco va (no queda un "LOTE:" suelto)
            valor(fila, 4, tiene(f.lote()) ? "LOTE:" : null);
            valor(fila, 5, f.lote());
            valor(fila, 6, tiene(f.vencimiento()) ? "VCTO:" : null);
            valor(fila, 7, f.vencimiento());
            fila.getCell(8).setCellValue(f.cantidad());
            if (f.precio() != null) {
                fila.getCell(9).setCellValue(f.precio().doubleValue());
                fila.getCell(ULTIMA_COLUMNA).setCellFormula("ROUND(I" + (r + 1) + "*J" + (r + 1) + ",2)");
            }
        }

        int primera = filaTitulos + 2; // en numeración de Excel
        int ultimaDeDatos = r + 1;
        XSSFRow filaTotal = fila(++r, 26);
        // "TOTAL S/" en F.V. + Cant. y el monto en Precio + Total: así un total grande se ve completo
        hoja.addMergedRegion(new CellRangeAddress(r, r, 7, 8));
        hoja.addMergedRegion(new CellRangeAddress(r, r, 9, ULTIMA_COLUMNA));
        XSSFCellStyle monto = estilo(fuente(12, true), HorizontalAlignment.RIGHT);
        monto.setDataFormat(libro.createDataFormat().getFormat("#,##0.00"));
        celda(filaTotal, 7, "TOTAL S/", monto);
        celda(filaTotal, 9, null, monto);
        XSSFCell total = filaTotal.getCell(9);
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

    private static float alto(NotaPedido.Fila f) {
        int renglones = Math.max(RenglonesExcel.contar(f.descripcion(), ANCHOS[1]), Math.max(
                RenglonesExcel.contar(f.presentacion(), ANCHOS[2]), RenglonesExcel.contar(f.laboratorio(), ANCHOS[3])));
        return 5.5f + 13 * renglones;
    }

    private static void celda(XSSFRow fila, int columna, String valor, XSSFCellStyle estilo) {
        fila.createCell(columna).setCellStyle(estilo);
        valor(fila, columna, valor);
    }

    private static void valor(XSSFRow fila, int columna, String valor) {
        if (tiene(valor)) {
            fila.getCell(columna).setCellValue(valor);
        }
    }

    /** "Cliente:  Botica Demo" con la etiqueta en negrita, en una sola celda. */
    private void etiquetaYValor(XSSFRow fila, int columna, String etiqueta, String valor, XSSFCellStyle estilo) {
        XSSFRichTextString texto = new XSSFRichTextString();
        texto.append(etiqueta + ":  ", fuente(10.5, true));
        texto.append(valor, fuente(10.5, false));
        XSSFCell celda = fila.createCell(columna);
        celda.setCellStyle(estilo);
        celda.setCellValue(texto);
    }

    /** Línea negra fina alrededor de un grupo de celdas. */
    private void recuadro(CellRangeAddress celdas) {
        RegionUtil.setBorderTop(BorderStyle.THIN, celdas, hoja);
        RegionUtil.setBorderBottom(BorderStyle.THIN, celdas, hoja);
        RegionUtil.setBorderLeft(BorderStyle.THIN, celdas, hoja);
        RegionUtil.setBorderRight(BorderStyle.THIN, celdas, hoja);
    }

    private XSSFFont fuente(double tamano, boolean negrita) {
        XSSFFont fuente = libro.createFont();
        fuente.setFontName("Arial");
        fuente.setFontHeight(tamano);
        fuente.setBold(negrita);
        return fuente;
    }

    private XSSFCellStyle estilo(XSSFFont fuente, HorizontalAlignment alineacion) {
        XSSFCellStyle estilo = libro.createCellStyle();
        estilo.setFont(fuente);
        estilo.setAlignment(alineacion);
        estilo.setVerticalAlignment(VerticalAlignment.CENTER);
        return estilo;
    }

    /**
     * Estilo de una celda de la tabla: líneas negras entre columnas, arriba y abajo de los títulos y al final, y una
     * raya gris entre las filas. "LOTE:" y su número (y "VCTO:" y su fecha) van juntos, sin línea entre los dos.
     */
    private XSSFCellStyle deLaTabla(int columna, boolean titulo, boolean lineaAbajo) {
        return estilos.computeIfAbsent(columna + "|" + titulo + "|" + lineaAbajo, clave -> {
            HorizontalAlignment alineacion = titulo || columna == 0 || columna >= 4 && columna <= 8
                    ? HorizontalAlignment.CENTER
                    : columna <= 3 ? HorizontalAlignment.LEFT : HorizontalAlignment.RIGHT;
            XSSFCellStyle estilo = estilo(titulo ? fuente(8.5, true) : fuente(10, false), alineacion);
            estilo.setWrapText(titulo || columna >= 1 && columna <= 3);
            if (!titulo && columna >= 9) {
                estilo.setDataFormat(libro.createDataFormat().getFormat("#,##0.00"));
            }
            XSSFColor negro = new XSSFColor(NEGRO, null);
            if (columna != 5 && columna != 7) {
                estilo.setBorderLeft(BorderStyle.THIN);
                estilo.setLeftBorderColor(negro);
            }
            if (columna != 4 && columna != 6) {
                estilo.setBorderRight(BorderStyle.THIN);
                estilo.setRightBorderColor(negro);
            }
            if (titulo) {
                estilo.setBorderTop(BorderStyle.THIN);
                estilo.setTopBorderColor(negro);
            }
            estilo.setBorderBottom(BorderStyle.THIN);
            estilo.setBottomBorderColor(lineaAbajo ? negro : new XSSFColor(RAYA, null));
            return estilo;
        });
    }
}

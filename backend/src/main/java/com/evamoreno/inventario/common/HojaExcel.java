package com.evamoreno.inventario.common;

import java.math.BigDecimal;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Una hoja de Excel con tabla: en blanco y negro con líneas finas (como los PDF), filtros, primera fila fija y lista
 * para imprimir en A4.
 */
public final class HojaExcel {

    private static final byte[] NEGRO = { 0, 0, 0 };
    private static final byte[] RAYA = { (byte) 0xCC, (byte) 0xCC, (byte) 0xCC };

    public final XSSFSheet hoja;
    public final XSSFCellStyle texto;
    public final XSSFCellStyle numero;
    public final XSSFCellStyle dinero;
    public final XSSFCellStyle titulo;
    public final XSSFCellStyle grupo;
    public final XSSFCellStyle negrita;
    private final XSSFWorkbook libro;
    private int filaActual;

    public HojaExcel(XSSFWorkbook libro, String nombre) {
        this.libro = libro;
        this.hoja = libro.createSheet(nombre);
        hoja.setDisplayGridlines(false);
        XSSFFont normal = fuente(10, false);
        texto = estilo(normal, HorizontalAlignment.LEFT, RAYA);
        texto.setWrapText(true);
        numero = estilo(normal, HorizontalAlignment.CENTER, RAYA);
        dinero = estilo(normal, HorizontalAlignment.RIGHT, RAYA);
        dinero.setDataFormat(libro.createDataFormat().getFormat("#,##0.00"));
        titulo = estilo(fuente(9, true), HorizontalAlignment.CENTER, NEGRO);
        titulo.setWrapText(true);
        grupo = estilo(fuente(10.5, true), HorizontalAlignment.LEFT, NEGRO);
        negrita = libro.createCellStyle();
        negrita.setFont(fuente(10.5, true));
    }

    /** Encabezado libre (sin bordes) arriba de la tabla. */
    public void lineaSuelta(String valor, double tamano, boolean enNegrita) {
        XSSFRow fila = hoja.createRow(filaActual++);
        XSSFCellStyle estilo = libro.createCellStyle();
        estilo.setFont(fuente(tamano, enNegrita));
        XSSFCell celda = fila.createCell(0);
        celda.setCellStyle(estilo);
        celda.setCellValue(valor == null ? "" : valor);
    }

    public void saltarFila() {
        filaActual++;
    }

    /** Fila de títulos de la tabla; la deja fija al bajar y le pone filtros. */
    public void titulos(String[] titulos, double[] anchos) {
        for (int i = 0; i < anchos.length; i++) {
            hoja.setColumnWidth(i, (int) Math.round(anchos[i] * 256));
        }
        int indice = filaActual++;
        XSSFRow fila = hoja.createRow(indice);
        fila.setHeightInPoints(30);
        for (int c = 0; c < titulos.length; c++) {
            XSSFCell celda = fila.createCell(c);
            celda.setCellStyle(titulo);
            celda.setCellValue(titulos[c]);
        }
        hoja.createFreezePane(0, indice + 1);
        hoja.setRepeatingRows(new CellRangeAddress(indice, indice, 0, titulos.length - 1));
    }

    public XSSFRow fila() {
        XSSFRow fila = hoja.createRow(filaActual++);
        fila.setHeightInPoints(20);
        return fila;
    }

    /** Fila que agrupa (p. ej. el nombre de la categoría), unida a lo ancho de la tabla. */
    public void filaDeGrupo(String valor, int columnas) {
        XSSFRow fila = hoja.createRow(filaActual);
        fila.setHeightInPoints(22);
        for (int c = 0; c < columnas; c++) {
            XSSFCell celda = fila.createCell(c);
            celda.setCellStyle(grupo);
            if (c == 0) {
                celda.setCellValue(valor);
            }
        }
        hoja.addMergedRegion(new CellRangeAddress(filaActual, filaActual, 0, columnas - 1));
        filaActual++;
    }

    public static void celda(XSSFRow fila, int columna, String valor, XSSFCellStyle estilo) {
        XSSFCell celda = fila.createCell(columna);
        celda.setCellStyle(estilo);
        if (valor != null && !valor.isBlank()) {
            celda.setCellValue(valor);
            if (estilo.getWrapText()) { // la fila crece si el texto ocupa más de un renglón
                int renglones = RenglonesExcel.contar(valor, fila.getSheet().getColumnWidth(columna) / 256.0);
                fila.setHeightInPoints(Math.max(fila.getHeightInPoints(), 7 + 13 * renglones));
            }
        }
    }

    public static void celda(XSSFRow fila, int columna, Number valor, XSSFCellStyle estilo) {
        XSSFCell celda = fila.createCell(columna);
        celda.setCellStyle(estilo);
        if (valor instanceof BigDecimal decimal) {
            celda.setCellValue(decimal.doubleValue());
        } else if (valor != null) {
            celda.setCellValue(valor.doubleValue());
        }
    }

    /** Filtros en la fila de títulos y configuración de impresión (A4, una página de ancho). */
    public void terminar(int filaTitulos, int columnas, boolean horizontal) {
        if (filaActual > filaTitulos + 1) {
            hoja.setAutoFilter(new CellRangeAddress(filaTitulos, filaActual - 1, 0, columnas - 1));
        }
        PrintSetup impresion = hoja.getPrintSetup();
        impresion.setPaperSize(PrintSetup.A4_PAPERSIZE);
        impresion.setLandscape(horizontal);
        impresion.setFitWidth((short) 1);
        impresion.setFitHeight((short) 0);
        hoja.setFitToPage(true);
        hoja.setAutobreaks(true);
        hoja.getFooter().setCenter("&8Página &P de &N");
    }

    public int filaActual() {
        return filaActual;
    }

    private XSSFFont fuente(double tamano, boolean enNegrita) {
        XSSFFont fuente = libro.createFont();
        fuente.setFontName("Arial");
        fuente.setFontHeight(tamano);
        fuente.setBold(enNegrita);
        return fuente;
    }

    /** Líneas negras entre columnas; arriba y abajo, del color indicado (negro en los títulos, gris entre filas). */
    private XSSFCellStyle estilo(XSSFFont fuente, HorizontalAlignment alineacion, byte[] horizontal) {
        XSSFCellStyle estilo = libro.createCellStyle();
        estilo.setFont(fuente);
        estilo.setAlignment(alineacion);
        estilo.setVerticalAlignment(VerticalAlignment.CENTER);
        estilo.setBorderTop(BorderStyle.THIN);
        estilo.setBorderBottom(BorderStyle.THIN);
        estilo.setBorderLeft(BorderStyle.THIN);
        estilo.setBorderRight(BorderStyle.THIN);
        estilo.setTopBorderColor(new XSSFColor(horizontal, null));
        estilo.setBottomBorderColor(new XSSFColor(horizontal, null));
        estilo.setLeftBorderColor(new XSSFColor(NEGRO, null));
        estilo.setRightBorderColor(new XSSFColor(NEGRO, null));
        return estilo;
    }
}

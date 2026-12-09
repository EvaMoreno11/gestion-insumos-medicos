package com.evamoreno.inventario.common;

import java.awt.Color;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.List;

import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.FontFactory;
import org.openpdf.text.HeaderFooter;
import org.openpdf.text.Image;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPCellEvent;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfPTableEvent;
import org.openpdf.text.pdf.PdfWriter;

/**
 * Estilo de los documentos en PDF (factura, nota de pedido, cotización, hoja para alistar y catálogo): blanco y negro, sin fondos pintados, con recuadros redondeados de línea fina y, entre las filas de la
 * tabla, una raya gris muy fina.
 */
public final class EstiloPdf {

    public static final Font CELDA = fuente(9, Font.NORMAL);
    public static final Font CELDA_NEGRITA = fuente(9, Font.BOLD);
    /** Para la tabla de la nota, que tiene 9 columnas. */
    public static final Font CELDA_CHICA = fuente(8.5f, Font.NORMAL);
    public static final Font CELDA_CHICA_NEGRITA = fuente(8.5f, Font.BOLD);
    public static final Font TOTAL = fuente(12, Font.BOLD);
    private static final Font PIE = fuente(8.5f, Font.NORMAL);
    private static final Font NEGOCIO = fuente(13.5f, Font.BOLD);
    private static final Font TITULO = fuente(12, Font.BOLD);
    private static final Font TITULO_TABLA = fuente(7.3f, Font.BOLD);

    private static final Color RAYA = new Color(0xCC, 0xCC, 0xCC);
    private static final float LINEA = 0.8f;
    private static final float LINEA_RAYA = 0.5f;
    private static final float RADIO = 8f;
    private static final float MARGEN = 28f; // a la izquierda y a la derecha de la hoja

    // Espacio entre el texto de una fila y sus líneas
    private static final float ARRIBA = 2.6f;
    private static final float ABAJO = 4.6f;

    // Tamaño máximo del logo en la hoja: unos 4.7 x 2 cm
    private static final float LOGO_ANCHO = 134f;
    private static final float LOGO_ALTO = 56f;

    private EstiloPdf() {
    }

    /** Una línea del recuadro de datos: "Cliente : Botica Demo". Sin valor, no sale. */
    public record Dato(String etiqueta, String valor) {

        private boolean existe() {
            return valor != null && !valor.isBlank();
        }
    }

    /** Documento A4 con el número de página al pie. Hay que abrirlo y cerrarlo. */
    public static final class Hojas extends Document {

        private final PdfWriter escritor;

        private Hojas(OutputStream salida) {
            super(PageSize.A4, MARGEN, MARGEN, 32, 40);
            escritor = PdfWriter.getInstance(this, salida);
            HeaderFooter pie = new HeaderFooter(new Phrase("Página ", PIE), true);
            pie.setAlignment(Element.ALIGN_CENTER);
            pie.setBorder(Rectangle.NO_BORDER);
            setFooter(pie);
        }

        /** Número de la hoja en la que se está dibujando. */
        public int actual() {
            return escritor.getPageNumber();
        }
    }

    public static Hojas documento(OutputStream salida) {
        return new Hojas(salida);
    }

    /** Espacio en blanco que ocupa lo mismo que esas tablas: para medir sin dibujarlas (el logo es lo que más tarda). */
    public static PdfPTable espacio(List<PdfPTable> tablas) {
        float alto = 0;
        for (PdfPTable tabla : tablas) {
            tabla.setTotalWidth(PageSize.A4.getWidth() - 2 * MARGEN);
            alto += tabla.getTotalHeight() + tabla.spacingAfter();
        }
        PdfPCell celda = new PdfPCell();
        celda.setBorder(Rectangle.NO_BORDER);
        celda.setFixedHeight(alto);
        PdfPTable espacio = new PdfPTable(1);
        espacio.setWidthPercentage(100);
        espacio.addCell(celda);
        return espacio;
    }

    /**
     * Logo a la izquierda, datos del negocio al centro y, a la derecha, el recuadro con el nombre del documento.
     *
     * @param logo      PNG; null = sin logo (los datos del negocio empiezan a la izquierda)
     * @param renglones lo que va debajo del nombre del negocio; los que no tienen valor no salen
     * @param recuadro  un renglón por línea de texto
     */
    public static PdfPTable encabezado(byte[] logo, String negocio, List<Dato> renglones, String recuadro) {
        PdfPTable tabla = new PdfPTable(logo == null ? new float[] { 369, 170 } : new float[] { 146, 223, 170 });
        tabla.setWidthPercentage(100);
        if (logo != null) {
            PdfPCell imagen = new PdfPCell(imagen(logo, LOGO_ANCHO, LOGO_ALTO), false);
            imagen.setBorder(Rectangle.NO_BORDER);
            imagen.setPadding(0);
            imagen.setVerticalAlignment(Element.ALIGN_MIDDLE);
            tabla.addCell(imagen);
        }

        PdfPCell datos = new PdfPCell();
        datos.setBorder(Rectangle.NO_BORDER);
        datos.setPadding(0);
        datos.setPaddingRight(10);
        datos.setVerticalAlignment(Element.ALIGN_MIDDLE);
        datos.addElement(new Paragraph(15, negocio, NEGOCIO));
        for (Dato d : renglones) {
            if (d.existe()) {
                datos.addElement(new Paragraph(12.5f, d.etiqueta() + d.valor(), CELDA));
            }
        }
        tabla.addCell(datos);

        PdfPCell texto = new PdfPCell(new Phrase(recuadro, TITULO));
        texto.setLeading(17, 0);
        texto.setHorizontalAlignment(Element.ALIGN_CENTER);
        texto.setBorder(Rectangle.NO_BORDER);
        texto.setPadding(8);
        texto.setPaddingTop(4);
        texto.setPaddingBottom(11);
        texto.setCellEvent(RECUADRO);
        PdfPTable caja = new PdfPTable(1);
        caja.addCell(texto);
        PdfPCell derecha = new PdfPCell(caja);
        derecha.setBorder(Rectangle.NO_BORDER);
        derecha.setPadding(0);
        derecha.setVerticalAlignment(Element.ALIGN_MIDDLE);
        tabla.addCell(derecha);

        tabla.setSpacingAfter(9);
        return tabla;
    }

    /**
     * Recuadro con los datos del cliente en dos columnas, con los dos puntos alineados.
     *
     * @param etiquetas ancho de las etiquetas de la derecha
     */
    public static PdfPTable datos(List<Dato> izquierda, List<Dato> derecha, float etiquetas) {
        List<Dato> deLaIzquierda = izquierda.stream().filter(Dato::existe).toList();
        List<Dato> deLaDerecha = derecha.stream().filter(Dato::existe).toList();
        PdfPTable renglones = new PdfPTable(new float[] { 80, 303 - etiquetas, etiquetas, 142 });
        for (int i = 0; i < Math.max(deLaIzquierda.size(), deLaDerecha.size()); i++) {
            agregar(renglones, i < deLaIzquierda.size() ? deLaIzquierda.get(i) : null);
            agregar(renglones, i < deLaDerecha.size() ? deLaDerecha.get(i) : null);
        }
        PdfPTable tabla = new PdfPTable(1);
        tabla.setWidthPercentage(100);
        tabla.addCell(recuadro(renglones));
        tabla.setSpacingAfter(9);
        return tabla;
    }

    /** Celda con un recuadro redondeado alrededor de ese contenido. */
    public static PdfPCell recuadro(PdfPTable contenido) {
        PdfPCell recuadro = new PdfPCell(contenido);
        recuadro.setBorder(Rectangle.NO_BORDER);
        recuadro.setPadding(7);
        recuadro.setPaddingTop(4);
        recuadro.setCellEvent(RECUADRO);
        return recuadro;
    }

    private static void agregar(PdfPTable renglones, Dato dato) {
        for (Phrase texto : dato == null ? List.of(new Phrase(), new Phrase())
                : List.of(new Phrase(dato.etiqueta(), CELDA_NEGRITA), new Phrase(": " + dato.valor(), CELDA))) {
            PdfPCell celda = new PdfPCell(texto);
            celda.setBorder(Rectangle.NO_BORDER);
            celda.setPadding(1);
            celda.setPaddingBottom(2.4f);
            celda.setPaddingRight(4);
            celda.setLeading(0f, 1.15f);
            celda.setFollowingIndent(5); // si ocupa dos renglones, el segundo empieza después de los dos puntos
            renglones.addCell(celda);
        }
    }

    /** Tabla con los títulos, si lleva (se repiten en cada página). Las celdas se agregan con {@link #celda}. */
    public static PdfPTable tabla(float[] anchos, String... titulos) {
        PdfPTable tabla = new PdfPTable(anchos);
        tabla.setWidthPercentage(100);
        tabla.setHeaderRows(titulos.length == 0 ? 0 : 1);
        tabla.setTableEvent(LINEAS);
        for (String titulo : titulos) {
            PdfPCell celda = celda(titulo, TITULO_TABLA, Element.ALIGN_CENTER);
            celda.setPadding(2);
            celda.setPaddingTop(5);
            celda.setPaddingBottom(6.5f);
            tabla.addCell(celda);
        }
        return tabla;
    }

    /** Celda de la tabla, sin bordes propios: las líneas las dibuja la tabla. */
    public static PdfPCell celda(String texto, Font fuente, int alineacion) {
        PdfPCell celda = new PdfPCell(new Phrase(texto == null ? "" : texto, fuente));
        celda.setHorizontalAlignment(alineacion);
        celda.setVerticalAlignment(Element.ALIGN_MIDDLE);
        celda.setBorder(Rectangle.NO_BORDER);
        celda.setPadding(3.5f);
        celda.setPaddingTop(ARRIBA);
        celda.setPaddingBottom(ABAJO);
        celda.setLeading(0f, 1.15f); // interlineado cuando el texto ocupa dos renglones
        return celda;
    }

    /** Junta las filas de la tabla: cada una mide esos puntos menos, con la misma letra. Los títulos no cambian. */
    public static void juntarFilas(PdfPTable tabla, float puntos) {
        for (int f = tabla.getHeaderRows(); f < tabla.size(); f++) {
            for (PdfPCell celda : tabla.getRow(f).getCells()) {
                if (celda != null) { // es null donde otra celda ocupa varias columnas
                    celda.setPaddingTop(ARRIBA - puntos * 0.4f);
                    celda.setPaddingBottom(ABAJO - puntos * 0.6f);
                }
            }
        }
    }

    /** Imagen del tamaño más grande que entra en ese espacio. */
    public static Image imagen(byte[] png, float ancho, float alto) {
        try {
            Image imagen = Image.getInstance(png);
            imagen.scaleToFit(ancho, alto);
            return imagen;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Font fuente(float tamano, int estilo) {
        return FontFactory.getFont(FontFactory.HELVETICA, tamano, estilo, Color.BLACK);
    }

    // ------------------------------------------------------------------ líneas

    private static final PdfPCellEvent RECUADRO = (celda, lugar, capas) -> {
        PdfContentByte capa = capas[PdfPTable.LINECANVAS];
        capa.saveState();
        capa.setLineWidth(LINEA);
        capa.setColorStroke(Color.BLACK);
        capa.roundRectangle(lugar.getLeft(), lugar.getBottom(), lugar.getWidth(), lugar.getHeight(), RADIO);
        capa.stroke();
        capa.restoreState();
    };

    /**
     * Las líneas de la tabla, en cada página: el recuadro redondeado, la línea bajo los títulos, las que separan las
     * columnas y una raya gris entre filas. Una fila que ocupa todo el ancho (la categoría, en el catálogo) va entre
     * dos líneas negras.
     */
    private static final PdfPTableEvent LINEAS = (tabla, columnas, alturas, filasDeTitulos, primeraFila, capas) -> {
        int filas = alturas.length - 1;
        float izquierda = columnas[0][0];
        float derecha = columnas[0][columnas[0].length - 1];
        PdfContentByte capa = capas[PdfPTable.LINECANVAS];
        capa.saveState();
        capa.setLineWidth(LINEA_RAYA);
        capa.setColorStroke(RAYA);
        for (int f = filasDeTitulos + 1; f < filas; f++) {
            horizontal(capa, izquierda, derecha, alturas[f]);
        }
        capa.stroke();

        capa.setLineWidth(LINEA);
        capa.setColorStroke(Color.BLACK);
        for (int f = 0; f < filas; f++) {
            boolean deTodoElAncho = columnas[f].length == 2;
            if (f > 0 && (deTodoElAncho || f == filasDeTitulos)) {
                horizontal(capa, izquierda, derecha, alturas[f]);
            }
            if (deTodoElAncho && f + 1 < filas) {
                horizontal(capa, izquierda, derecha, alturas[f + 1]);
            }
            for (int c = 1; c < columnas[f].length - 1; c++) {
                capa.moveTo(columnas[f][c], alturas[f]);
                capa.lineTo(columnas[f][c], alturas[f + 1]);
            }
        }
        capa.roundRectangle(izquierda, alturas[filas], derecha - izquierda, alturas[0] - alturas[filas], RADIO);
        capa.stroke();
        capa.restoreState();
    };

    private static void horizontal(PdfContentByte capa, float izquierda, float derecha, float altura) {
        capa.moveTo(izquierda, altura);
        capa.lineTo(derecha, altura);
    }
}

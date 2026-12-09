package com.evamoreno.inventario.catalogo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.Paragraph;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;

import com.evamoreno.inventario.catalogo.Exportaciones.Catalogo;
import com.evamoreno.inventario.catalogo.Exportaciones.Grupo;
import com.evamoreno.inventario.catalogo.Exportaciones.Inventario;
import com.evamoreno.inventario.catalogo.Exportaciones.Item;
import com.evamoreno.inventario.common.EstiloPdf;
import com.evamoreno.inventario.common.EstiloPdf.Dato;
import com.evamoreno.inventario.common.HojaExcel;

/** Dibuja el inventario completo (Excel) y el catálogo para clientes (Excel y PDF). */
final class ArchivosExportados {

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final String SIN_PRECIO = "Consultar";

    private ArchivosExportados() {
    }

    // ================================================================== inventario (Excel)

    static byte[] inventarioExcel(Inventario inventario) {
        try (XSSFWorkbook libro = new XSSFWorkbook()) {
            HojaExcel productos = new HojaExcel(libro, "Inventario");
            productos.lineaSuelta("Inventario al " + inventario.fecha().format(FECHA), 13, true);
            productos.lineaSuelta("Uso interno: incluye costos. Stock disponible = unidades en lotes no vencidos.", 9,
                    false);
            productos.saltarFila();
            int titulos = productos.filaActual();
            productos.titulos(new String[] { "CÓDIGO", "CATEGORÍA", "NOMBRE DEL PRODUCTO", "MARCA", "PRESENTACIÓN",
                    "UNIDAD", "STOCK DISPONIBLE", "STOCK MÍNIMO", "COSTO", "VALOR" },
                    new double[] { 11, 16, 38, 16, 16, 9, 11, 10, 10, 12 });
            for (Exportaciones.Producto p : inventario.productos()) {
                XSSFRow fila = productos.fila();
                HojaExcel.celda(fila, 0, p.codigo(), productos.texto);
                HojaExcel.celda(fila, 1, p.categoria(), productos.texto);
                HojaExcel.celda(fila, 2, p.nombre(), productos.texto);
                HojaExcel.celda(fila, 3, p.marca(), productos.texto);
                HojaExcel.celda(fila, 4, p.presentacion(), productos.texto);
                HojaExcel.celda(fila, 5, p.unidad(), productos.texto);
                HojaExcel.celda(fila, 6, p.stockDisponible(), productos.numero);
                HojaExcel.celda(fila, 7, p.stockMinimo() == 0 ? null : p.stockMinimo(), productos.numero);
                HojaExcel.celda(fila, 8, p.costo(), productos.dinero);
                HojaExcel.celda(fila, 9, p.valor(), productos.dinero);
            }
            productos.terminar(titulos, 10, true);

            HojaExcel lotes = new HojaExcel(libro, "Lotes");
            lotes.lineaSuelta("Lotes con unidades al " + inventario.fecha().format(FECHA), 13, true);
            lotes.saltarFila();
            int titulosLotes = lotes.filaActual();
            lotes.titulos(new String[] { "CÓDIGO", "PRODUCTO", "MARCA", "PRESENTACIÓN", "N° DE LOTE", "VENCE",
                    "CANTIDAD", "COSTO", "ESTADO" },
                    new double[] { 11, 38, 16, 16, 14, 9, 10, 10, 10 });
            for (Exportaciones.Lote l : inventario.lotes()) {
                XSSFRow fila = lotes.fila();
                HojaExcel.celda(fila, 0, l.codigo(), lotes.texto);
                HojaExcel.celda(fila, 1, l.producto(), lotes.texto);
                HojaExcel.celda(fila, 2, l.marca(), lotes.texto);
                HojaExcel.celda(fila, 3, l.presentacion(), lotes.texto);
                HojaExcel.celda(fila, 4, l.numeroLote() == null ? "Sin número" : l.numeroLote(), lotes.numero);
                HojaExcel.celda(fila, 5, l.vencimiento(), lotes.numero);
                HojaExcel.celda(fila, 6, l.cantidad(), lotes.numero);
                HojaExcel.celda(fila, 7, l.costoPromedio(), lotes.dinero);
                HojaExcel.celda(fila, 8, l.vencido() ? "Vencido" : "Vigente", lotes.numero);
            }
            lotes.terminar(titulosLotes, 9, true);
            return escribir(libro);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ================================================================== catálogo (Excel)

    static byte[] catalogoExcel(Catalogo catalogo) {
        try (XSSFWorkbook libro = new XSSFWorkbook()) {
            HojaExcel hoja = new HojaExcel(libro, catalogo.conPrecios() ? "Lista de precios" : "Catálogo");
            hoja.lineaSuelta(catalogo.negocio(), 15, true);
            hoja.lineaSuelta(catalogo.negocioContacto(), 10, false);
            hoja.saltarFila();
            hoja.lineaSuelta(catalogo.conPrecios() ? "LISTA DE PRECIOS" : "CATÁLOGO DE PRODUCTOS", 12, true);
            hoja.lineaSuelta(subtitulo(catalogo), 10, false);
            hoja.saltarFila();
            int titulos = hoja.filaActual();
            int columnas = catalogo.conPrecios() ? 4 : 3;
            hoja.titulos(titulos(catalogo),
                    catalogo.conPrecios() ? new double[] { 46, 18, 18, 14 } : new double[] { 50, 20, 20 });
            for (Grupo g : catalogo.grupos()) {
                hoja.filaDeGrupo(g.categoria().toUpperCase(Locale.ROOT), columnas);
                for (Item item : g.items()) {
                    XSSFRow fila = hoja.fila();
                    HojaExcel.celda(fila, 0, item.nombre(), hoja.texto);
                    HojaExcel.celda(fila, 1, item.presentacion(), hoja.texto);
                    HojaExcel.celda(fila, 2, item.marca(), hoja.texto);
                    if (catalogo.conPrecios()) {
                        if (item.precio() == null) {
                            HojaExcel.celda(fila, 3, SIN_PRECIO, hoja.numero);
                        } else {
                            HojaExcel.celda(fila, 3, item.precio(), hoja.dinero);
                        }
                    }
                }
            }
            hoja.terminar(titulos, columnas, false);
            return escribir(libro);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ================================================================== catálogo (PDF)

    static byte[] catalogoPdf(Catalogo catalogo) {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        Document documento = EstiloPdf.documento(salida);
        documento.open();
        documento.add(EstiloPdf.encabezado(catalogo.logo(), catalogo.negocio(),
                List.of(new Dato("", catalogo.negocioDireccion()), new Dato("Tel. ", catalogo.negocioTelefono())),
                catalogo.conPrecios() ? "LISTA DE PRECIOS" : "CATÁLOGO"));
        Paragraph subtitulo = new Paragraph(subtitulo(catalogo), EstiloPdf.CELDA);
        subtitulo.setSpacingAfter(7);
        documento.add(subtitulo);

        float[] anchos = catalogo.conPrecios() ? new float[] { 50, 18, 18, 14 } : new float[] { 56, 22, 22 };
        PdfPTable tabla = EstiloPdf.tabla(anchos, titulos(catalogo));
        for (Grupo g : catalogo.grupos()) {
            aTodoElAncho(tabla, g.categoria().toUpperCase(Locale.ROOT), EstiloPdf.CELDA_NEGRITA, Element.ALIGN_LEFT);
            for (Item item : g.items()) {
                tabla.addCell(EstiloPdf.celda(item.nombre(), EstiloPdf.CELDA, Element.ALIGN_LEFT));
                tabla.addCell(EstiloPdf.celda(item.presentacion(), EstiloPdf.CELDA, Element.ALIGN_LEFT));
                tabla.addCell(EstiloPdf.celda(item.marca(), EstiloPdf.CELDA, Element.ALIGN_LEFT));
                if (catalogo.conPrecios()) {
                    tabla.addCell(EstiloPdf.celda(item.precio() == null ? SIN_PRECIO : dinero(item.precio()),
                            EstiloPdf.CELDA, Element.ALIGN_RIGHT));
                }
            }
        }
        if (catalogo.grupos().isEmpty()) {
            aTodoElAncho(tabla, "No hay productos para mostrar.", EstiloPdf.CELDA, Element.ALIGN_CENTER);
        }
        documento.add(tabla);
        documento.close();
        return salida.toByteArray();
    }

    private static void aTodoElAncho(PdfPTable tabla, String texto, Font fuente, int alineacion) {
        PdfPCell celda = EstiloPdf.celda(texto, fuente, alineacion);
        celda.setColspan(tabla.getNumberOfColumns());
        tabla.addCell(celda);
    }

    // ================================================================== utilidades

    private static String[] titulos(Catalogo catalogo) {
        return catalogo.conPrecios()
                ? new String[] { "DESCRIPCIÓN", "PRESENTACIÓN", "LABORATORIO", "PRECIO (inc. IGV)" }
                : new String[] { "DESCRIPCIÓN", "PRESENTACIÓN", "LABORATORIO" };
    }

    private static String subtitulo(Catalogo catalogo) {
        String fecha = "Actualizado al " + catalogo.fecha().format(FECHA);
        return catalogo.conPrecios()
                ? "Cliente: " + catalogo.cliente() + " · " + fecha + " · Precios incluyen IGV"
                : fecha;
    }

    private static byte[] escribir(XSSFWorkbook libro) throws IOException {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        libro.write(salida);
        return salida.toByteArray();
    }

    private static String dinero(BigDecimal valor) {
        return "S/ " + String.format(Locale.US, "%,.2f", valor);
    }
}

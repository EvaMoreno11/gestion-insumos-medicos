package com.evamoreno.inventario.facturacion;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.imageio.ImageIO;

import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;

import com.evamoreno.inventario.common.EstiloPdf;
import com.evamoreno.inventario.common.EstiloPdf.Dato;
import com.evamoreno.inventario.common.HojasPdf;
import com.evamoreno.inventario.facturacion.DatosComprobante.Linea;
import com.evamoreno.inventario.facturacion.DatosComprobante.Referencia;
import com.evamoreno.inventario.facturacion.FacturacionDto.Configuracion;
import com.evamoreno.inventario.facturacion.FacturacionDto.Cuenta;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

/**
 * Dibuja la factura, boleta o nota de crédito en PDF (A4), con el mismo estilo que la nota de pedido. La nota de
 * crédito dice qué comprobante anula y por qué, y no lleva cuotas ni cuentas bancarias. La vista previa es igual, pero
 * sin número, QR ni firma, y dice arriba que todavía no se envió.
 */
final class FacturaPdf {

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    // N° | Descripción | Unidad | Cant. | Precio sin IGV | Precio | Total
    private static final float[] ANCHOS = { 22f, 270f, 52f, 34f, 50f, 50f, 61f };
    private static final String[] TITULOS = { "N°", "DESCRIPCIÓN", "UNIDAD", "CANT.", "PRECIO\n(sin IGV)",
            "PRECIO\n(inc. IGV)", "TOTAL\n(inc. IGV)" };
    static final String VISTA_PREVIA = "VISTA PREVIA - TODAVÍA NO SE ENVIÓ A SUNAT";
    private static final float QR = 85f; // 3 cm
    private static final float BANCO_ANCHO = 72f;
    private static final float BANCO_ALTO = 18f;

    /** @param logo el del banco en PNG; null = sale el nombre del banco */
    record CuentaImpresa(Cuenta cuenta, byte[] logo) {
    }

    private FacturaPdf() {
    }

    /**
     * @param logo     el del negocio en PNG; null = sin logo
     * @param consulta la página donde el cliente consulta su comprobante; null = no sale
     */
    static byte[] generar(Comprobantes.Guardado comprobante, Configuracion conf, String telefono, byte[] logo,
            List<CuentaImpresa> cuentas, String consulta) {
        return generar(comprobante, conf, telefono, logo, cuentas, consulta, false);
    }

    /** Cómo saldrá una factura o boleta que todavía no se emite: sin número, QR ni firma. */
    static byte[] vistaPrevia(Comprobantes.Guardado comprobante, Configuracion conf, String telefono, byte[] logo,
            List<CuentaImpresa> cuentas) {
        return generar(comprobante, conf, telefono, logo, cuentas, null, true);
    }

    private static byte[] generar(Comprobantes.Guardado comprobante, Configuracion conf, String telefono, byte[] logo,
            List<CuentaImpresa> cuentas, String consulta, boolean previa) {
        DatosComprobante d = comprobante.datos();
        return HojasPdf.generar(encabezado(comprobante, conf, telefono, logo, previa), d.lineas().size(),
                (desde, hasta) -> tabla(d.lineas(), desde, hasta),
                cierre(d, previa ? null : comprobante.hash(), d.referencia() == null ? cuentas : List.of(), consulta));
    }

    // ------------------------------------------------------------------ encabezado

    private static List<PdfPTable> encabezado(Comprobantes.Guardado comprobante, Configuracion conf, String telefono,
            byte[] logo, boolean previa) {
        DatosComprobante d = comprobante.datos();
        String documento = d.receptor().documento();
        PdfPTable negocio = EstiloPdf.encabezado(logo, d.emisor().nombreComercial(),
                List.of(new Dato("De: ", d.emisor().razonSocial()), new Dato("", conf.descripcion()),
                        new Dato("", d.emisor().direccion()), new Dato("Tel. ", telefono), new Dato("", conf.correo())),
                "RUC " + d.emisor().ruc() + "\n" + d.tipo().titulo() + "\n"
                        + (previa ? d.serie() + " - N.º al emitir" : d.codigo()));
        Referencia anula = d.referencia();
        Dato documentoDelCliente = new Dato(
                DocumentoIdentidad.RUC.equals(DocumentoIdentidad.tipo(documento)) ? "RUC" : "DNI", documento);
        PdfPTable cliente = anula == null
                ? EstiloPdf.datos(
                        List.of(new Dato("Cliente", d.receptor().nombre()), documentoDelCliente,
                                new Dato("Local", d.receptor().local()),
                                new Dato("Dirección", d.receptor().direccion())),
                        List.of(new Dato("Emisión", d.fecha().format(FECHA)),
                                new Dato("Forma de pago", d.tipo() == TipoComprobante.BOLETA ? null
                                        : d.vence() == null ? "Contado" : "Crédito"),
                                new Dato("Vencimiento", d.vence() == null ? null : d.vence().format(FECHA)),
                                new Dato("Nota de pedido", comprobante.nota())),
                        78)
                : EstiloPdf.datos(
                        List.of(new Dato("Cliente", d.receptor().nombre()), documentoDelCliente,
                                new Dato("Local", d.receptor().local()),
                                new Dato("Dirección", d.receptor().direccion()),
                                new Dato("Motivo", "Anulación de la operación: " + anula.motivo())),
                        List.of(new Dato("Emisión", d.fecha().format(FECHA)),
                                new Dato("Anula a", (anula.tipo() == TipoComprobante.FACTURA ? "Factura " : "Boleta ")
                                        + anula.codigo()),
                                new Dato("Emitida el", anula.fecha().format(FECHA)),
                                new Dato("Nota de pedido", comprobante.nota())),
                        78);
        List<PdfPTable> partes = new ArrayList<>();
        if (previa) {
            partes.add(aviso(VISTA_PREVIA));
        }
        if (comprobante.ambiente() != Ambiente.PRODUCCION) {
            partes.add(aviso("PRUEBA - SIN VALOR LEGAL"));
        }
        partes.add(negocio);
        partes.add(cliente);
        return partes;
    }

    /** Arriba de todo, para que nadie la confunda con una de verdad. */
    private static PdfPTable aviso(String texto) {
        PdfPTable tabla = new PdfPTable(1);
        tabla.setWidthPercentage(100);
        tabla.addCell(EstiloPdf.celda(texto, EstiloPdf.TOTAL, Element.ALIGN_CENTER));
        tabla.setSpacingAfter(6);
        return tabla;
    }

    // ------------------------------------------------------------------ productos

    private static PdfPTable tabla(List<Linea> lineas, int desde, int hasta) {
        PdfPTable tabla = EstiloPdf.tabla(ANCHOS, TITULOS);
        for (int i = desde; i < hasta; i++) {
            Linea l = lineas.get(i);
            celda(tabla, String.valueOf(i + 1), Element.ALIGN_CENTER);
            celda(tabla, l.descripcion(), Element.ALIGN_LEFT);
            celda(tabla, l.unidad(), Element.ALIGN_CENTER);
            celda(tabla, String.valueOf(l.cantidad()), Element.ALIGN_CENTER);
            celda(tabla, dinero(DesgloseIgv.valorUnitario(l.precio())), Element.ALIGN_RIGHT);
            celda(tabla, dinero(l.precio()), Element.ALIGN_RIGHT);
            celda(tabla, dinero(l.total()), Element.ALIGN_RIGHT);
        }
        return tabla;
    }

    private static void celda(PdfPTable tabla, String texto, int alineacion) {
        tabla.addCell(EstiloPdf.celda(texto, EstiloPdf.CELDA_CHICA, alineacion));
    }

    // ------------------------------------------------------------------ final

    /**
     * El total en letras, el QR con los totales y, abajo, la cuota y las cuentas bancarias.
     *
     * @param hash null en la vista previa: todavía no está firmada
     */
    private static PdfPTable cierre(DatosComprobante d, String hash, List<CuentaImpresa> cuentas, String consulta) {
        PdfPTable cierre = new PdfPTable(1);
        cierre.setWidthPercentage(100);
        PdfPCell letras = EstiloPdf.celda("SON: " + MontoEnLetras.soles(d.total()), EstiloPdf.CELDA_NEGRITA,
                Element.ALIGN_LEFT);
        letras.setPaddingTop(8);
        letras.setPaddingBottom(9);
        cierre.addCell(letras);

        PdfPTable qrYTotales = new PdfPTable(new float[] { QR + 10, 539 - QR - 10 - 187, 187 });
        PdfPCell qr = hash == null ? new PdfPCell() : new PdfPCell(EstiloPdf.imagen(qr(d, hash), QR, QR), false);
        qr.setBorder(Rectangle.NO_BORDER);
        qr.setPadding(0);
        qrYTotales.addCell(qr);
        qrYTotales.addCell(EstiloPdf.celda(hash == null
                ? "Vista previa: el número, el código QR y la firma salen al emitir."
                : "Representación impresa de la " + d.tipo().titulo().toLowerCase() + "."
                        + (consulta == null ? "" : "\nConsúltala en: " + consulta) + "\nCódigo de la firma: " + hash,
                EstiloPdf.CELDA_CHICA, Element.ALIGN_LEFT));
        qrYTotales.addCell(suelta(totales(d)));
        cierre.addCell(sinBorde(qrYTotales, 0));

        if (d.vence() != null || !cuentas.isEmpty()) {
            cierre.addCell(sinBorde(cuotaYCuentas(d, cuentas), 10));
        }
        return cierre;
    }

    private static PdfPTable totales(DatosComprobante d) {
        PdfPTable renglones = new PdfPTable(new float[] { 45, 55 });
        for (Map.Entry<String, BigDecimal> r : List.of(Map.entry("Op. gravada", d.gravada()),
                Map.entry("IGV (18 %)", d.igv()), Map.entry("TOTAL", d.total()))) {
            Font fuente = r.getKey().equals("TOTAL") ? EstiloPdf.TOTAL : EstiloPdf.CELDA;
            renglones.addCell(EstiloPdf.celda(r.getKey(), fuente, Element.ALIGN_LEFT));
            renglones.addCell(EstiloPdf.celda("S/ " + dinero(r.getValue()), fuente, Element.ALIGN_RIGHT));
        }
        PdfPTable tabla = new PdfPTable(1);
        tabla.addCell(EstiloPdf.recuadro(renglones));
        return tabla;
    }

    private static PdfPTable cuotaYCuentas(DatosComprobante d, List<CuentaImpresa> cuentas) {
        PdfPTable fila = new PdfPTable(new float[] { 140, 11, 388 });
        if (d.vence() == null) {
            PdfPCell todo = suelta(cuentas(cuentas));
            todo.setColspan(3);
            fila.addCell(todo);
            return fila;
        }
        PdfPTable cuota = new PdfPTable(1);
        cuota.addCell(EstiloPdf.celda("Cuotas", EstiloPdf.CELDA_NEGRITA, Element.ALIGN_LEFT));
        cuota.addCell(EstiloPdf.celda("Cuota 1: S/ " + dinero(d.total()) + "\nVence el " + d.vence().format(FECHA),
                EstiloPdf.CELDA, Element.ALIGN_LEFT));
        PdfPTable recuadro = new PdfPTable(1);
        recuadro.addCell(EstiloPdf.recuadro(cuota));
        fila.addCell(suelta(recuadro));
        fila.addCell(suelta(new PdfPTable(1)));
        fila.addCell(suelta(cuentas.isEmpty() ? new PdfPTable(1) : cuentas(cuentas)));
        return fila;
    }

    /** Una fila por cuenta: el logo del banco y, al lado, "(SOLES) 000-0000000-0-01  CCI: 002-000-...". */
    private static PdfPTable cuentas(List<CuentaImpresa> cuentas) {
        PdfPTable tabla = EstiloPdf.tabla(new float[] { 90, 298 });
        for (CuentaImpresa c : cuentas) {
            PdfPCell banco = c.logo() == null
                    ? EstiloPdf.celda(c.cuenta().banco(), EstiloPdf.CELDA_NEGRITA, Element.ALIGN_CENTER)
                    : new PdfPCell(EstiloPdf.imagen(c.logo(), BANCO_ANCHO, BANCO_ALTO), false);
            banco.setBorder(Rectangle.NO_BORDER);
            banco.setHorizontalAlignment(Element.ALIGN_CENTER);
            banco.setVerticalAlignment(Element.ALIGN_MIDDLE);
            banco.setPadding(4);
            banco.setMinimumHeight(BANCO_ALTO + 8);
            tabla.addCell(banco);
            PdfPCell numeros = EstiloPdf.celda("(SOLES) " + c.cuenta().numero()
                    + (c.cuenta().cci() == null ? "" : "   CCI: " + c.cuenta().cci()), EstiloPdf.CELDA, Element.ALIGN_LEFT);
            numeros.setPaddingLeft(8);
            tabla.addCell(numeros);
        }
        return tabla;
    }

    private static PdfPCell suelta(PdfPTable contenido) {
        return sinBorde(contenido, 0);
    }

    private static PdfPCell sinBorde(PdfPTable contenido, float arriba) {
        PdfPCell celda = new PdfPCell(contenido);
        celda.setBorder(Rectangle.NO_BORDER);
        celda.setPadding(0);
        celda.setPaddingTop(arriba);
        return celda;
    }

    /** Lo que va en el QR, en el orden que pide SUNAT: RUC|tipo|serie|número|IGV|total|fecha|tipo doc.|doc.|firma| */
    static String textoQr(DatosComprobante d, String hash) {
        String documento = d.receptor().documento();
        return String.join("|", d.emisor().ruc(), d.tipo().codigo(), d.serie(), "%06d".formatted(d.numero()),
                d.igv().toPlainString(), d.total().toPlainString(), d.fecha().toString(),
                DocumentoIdentidad.tipo(documento), documento == null ? "-" : documento, hash) + "|";
    }

    /** El QR que exige SUNAT, con los datos para comprobar la factura (PNG). */
    static byte[] qr(DatosComprobante d, String hash) {
        try {
            BitMatrix puntos = new QRCodeWriter().encode(textoQr(d, hash), BarcodeFormat.QR_CODE, 300, 300,
                    Map.of(EncodeHintType.MARGIN, 0));
            BufferedImage imagen = new BufferedImage(puntos.getWidth(), puntos.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
            for (int x = 0; x < puntos.getWidth(); x++) {
                for (int y = 0; y < puntos.getHeight(); y++) {
                    imagen.setRGB(x, y, puntos.get(x, y) ? 0x000000 : 0xFFFFFF);
                }
            }
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(imagen, "png", png);
            return png.toByteArray();
        } catch (WriterException e) {
            throw new IllegalStateException("No se pudo hacer el código QR", e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String dinero(BigDecimal valor) {
        return String.format(Locale.US, "%,.2f", valor);
    }
}

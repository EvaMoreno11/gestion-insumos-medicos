package com.evamoreno.inventario.facturacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import javax.imageio.ImageIO;
import javax.xml.crypto.dsig.XMLSignature;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMValidateContext;

import java.io.ByteArrayInputStream;
import java.security.cert.CertificateFactory;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Base64;
import java.time.Clock;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import com.evamoreno.inventario.facturacion.DatosComprobante.Emisor;
import com.evamoreno.inventario.facturacion.DatosComprobante.Linea;
import com.evamoreno.inventario.facturacion.DatosComprobante.Receptor;
import com.evamoreno.inventario.facturacion.DatosComprobante.Referencia;
import com.evamoreno.inventario.facturacion.FacturacionDto.Certificado;

/** Lo que SUNAT revisa de un comprobante: los montos, el IGV, los documentos, las unidades y la firma. */
class ReglasDeSunatTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "0.50 | CERO CON 50/100 SOLES",
            "1.00 | UNO CON 00/100 SOLES",
            "21.00 | VEINTIUNO CON 00/100 SOLES",
            "100.00 | CIEN CON 00/100 SOLES",
            "398.00 | TRESCIENTOS NOVENTA Y OCHO CON 00/100 SOLES",
            "1213.04 | UN MIL DOSCIENTOS TRECE CON 04/100 SOLES",
            "21500.10 | VEINTIÚN MIL QUINIENTOS CON 10/100 SOLES",
            "1000000.00 | UN MILLÓN CON 00/100 SOLES" })
    void escribeElMontoEnLetras(String monto, String letras) {
        assertThat(MontoEnLetras.soles(new BigDecimal(monto))).isEqualTo(letras);
    }

    @Test
    void elIgvCuadraAlCentimoConCualquierPrecio() {
        Random azar = new Random(7);
        for (int vez = 0; vez < 2000; vez++) {
            List<BigDecimal> totales = IntStream.range(0, 1 + azar.nextInt(60))
                    .mapToObj(i -> BigDecimal.valueOf(1 + azar.nextInt(50_000), 2)).toList();
            BigDecimal total = totales.stream().reduce(BigDecimal.ZERO, BigDecimal::add);

            DesgloseIgv igv = DesgloseIgv.de(totales);

            assertThat(igv.gravada().add(igv.igv())).isEqualByComparingTo(total);
            assertThat(igv.gravada()).isEqualByComparingTo(total.divide(new BigDecimal("1.18"), 2, RoundingMode.HALF_UP));
            assertThat(igv.valores().stream().reduce(BigDecimal.ZERO, BigDecimal::add))
                    .isEqualByComparingTo(igv.gravada());
            for (int i = 0; i < totales.size(); i++) { // ninguna línea se aleja más de un céntimo de su valor exacto
                BigDecimal exacto = totales.get(i).divide(new BigDecimal("1.18"), 10, RoundingMode.HALF_UP);
                assertThat(igv.valores().get(i).subtract(exacto).abs()).isLessThan(new BigDecimal("0.01"));
            }
        }
    }

    @Test
    void reconoceUnRucMalEscrito() {
        assertThat(List.of("20000000001", "10123456781", "20123456786")).allMatch(DocumentoIdentidad::esRuc);
        assertThat(List.of("20000000002", "20123456789", "2000000000", "30000000001", "2000000000A", ""))
                .noneMatch(DocumentoIdentidad::esRuc);
        assertThat(DocumentoIdentidad.esRuc(null)).isFalse();
        assertThat(DocumentoIdentidad.esDni("12345678")).isTrue();
        assertThat(DocumentoIdentidad.esDni("1234567")).isFalse();
    }

    @ParameterizedTest
    @CsvSource({ "Unidad, NIU", "Caja, BX", "CAJA, BX", "Paquete, PK", "Bolsa, BG", "Docena, DZN", "Pares, PR", "Ciento, CEN",
            "Kit, KT", "Tira, NIU", "Display, NIU", "Blíster, NIU", "Frasco, NIU", "cualquier cosa, NIU" })
    void unaUnidadQueSunatNoTieneVaComoUnidad(String unidad, String codigo) {
        assertThat(Unidades.codigo(unidad)).isEqualTo(codigo);
    }

    @Test
    void laUnidadDeUnItemAManoSaleDeSuPresentacion() {
        assertThat(Unidades.dePresentacion("Caja x 100")).isEqualTo("Caja");
        assertThat(Unidades.dePresentacion("x 100 und")).isEqualTo("Unidad");
        assertThat(Unidades.dePresentacion(" ")).isEqualTo("Unidad");
        assertThat(Unidades.dePresentacion(null)).isEqualTo("Unidad");
    }

    // ------------------------------------------------------------------ firma

    @Test
    void laFirmaEsValidaYDejaDeSerloSiAlguienCambiaElMonto() throws Exception {
        Document xml = comprobante();
        String hash = certificado().firmar(xml);
        Document enviado = Xml.leer(Xml.escribir(xml));

        assertThat(hash).isNotBlank();
        assertThat(firmaValida(enviado)).isTrue();
        enviado.getElementsByTagNameNS("*", "PayableAmount").item(0).setTextContent("1.00");
        assertThat(firmaValida(enviado)).isFalse();
    }

    @Test
    void elXmlNoLlevaSaltosDeLineaNiSeRompeConSimbolos() throws Exception {
        assertThat(Xml.texto(Xml.leer(Xml.escribir(comprobante())), "Description"))
                .isEqualTo("AGUJA 21G x 1 1/2\" & <ÑANDÚ> LOTE: A-1 VCTO: 06/2029");
    }

    @Test
    void elQrSeLeeConLosDatosQuePideSunat() throws Exception {
        Document xml = comprobante();
        String hash = certificado().firmar(xml);
        DatosComprobante boleta = new DatosComprobante(TipoComprobante.BOLETA, "B002", 3, LocalDate.of(2026, 6, 15),
                LocalTime.NOON, null, new Emisor("20000000001", "EMPRESA DEMO S.A.C.", "Insumos Demo", null),
                new Receptor(null, "CLIENTES VARIOS", null), List.of(), new BigDecimal("72.03"), new BigDecimal("12.97"),
                new BigDecimal("85.00"));

        BufferedImage imagen = ImageIO.read(new ByteArrayInputStream(FacturaPdf.qr(boleta, hash)));
        int[] pixeles = imagen.getRGB(0, 0, imagen.getWidth(), imagen.getHeight(), null, 0, imagen.getWidth());
        String leido = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(
                new RGBLuminanceSource(imagen.getWidth(), imagen.getHeight(), pixeles)))).getText();

        assertThat(leido).isEqualTo("20000000001|03|B002|000003|12.97|85.00|2026-06-15|0|-|" + hash + "|");
    }

    @Test
    void laNotaDeCreditoApuntaALaFacturaQueAnulaYVaFirmada() throws Exception {
        DatosComprobante nota = notaDeCredito(new Referencia(TipoComprobante.FACTURA, "F002-000012",
                LocalDate.of(2026, 6, 15), "El cliente devolvió el pedido"));
        Document xml = ComprobanteXml.generar(nota);
        String hash = certificado().firmar(xml);
        Document enviado = Xml.leer(Xml.escribir(xml));

        assertThat(enviado.getDocumentElement().getLocalName()).isEqualTo("CreditNote");
        assertThat(enviado.getDocumentElement().getNamespaceURI())
                .isEqualTo("urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2");
        assertThat(Xml.texto(enviado, "ReferenceID")).isEqualTo("F002-000012");
        assertThat(Xml.texto(enviado, "ResponseCode")).isEqualTo("01");
        assertThat(Xml.texto(enviado, "DocumentTypeCode")).isEqualTo("01");
        assertThat(enviado.getElementsByTagNameNS("*", "InvoiceTypeCode").getLength()).isZero();
        assertThat(enviado.getElementsByTagNameNS("*", "PaymentTerms").getLength()).isZero();
        assertThat(enviado.getElementsByTagNameNS("*", "CreditedQuantity").getLength()).isEqualTo(1);
        assertThat(firmaValida(enviado)).isTrue();
        assertThat(FacturaPdf.textoQr(nota, hash)).startsWith("20000000001|07|FC02|000001|18.00|118.00|2026-06-16|6|");
    }

    @Test
    void soloLaNotaDeCreditoLlevaElComprobanteQueAnula() {
        Referencia referencia = new Referencia(TipoComprobante.BOLETA, "B002-000003", LocalDate.of(2026, 6, 15), "x");
        DatosComprobante sinReferencia = notaDeCredito(null);
        DatosComprobante facturaConReferencia = new DatosComprobante(TipoComprobante.FACTURA, "F002", 1,
                sinReferencia.fecha(), sinReferencia.hora(), null, sinReferencia.emisor(), sinReferencia.receptor(),
                sinReferencia.lineas(), sinReferencia.gravada(), sinReferencia.igv(), sinReferencia.total(), referencia);
        assertThatThrownBy(() -> ComprobanteXml.generar(sinReferencia)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ComprobanteXml.generar(facturaConReferencia))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static DatosComprobante notaDeCredito(Referencia referencia) {
        return new DatosComprobante(TipoComprobante.NOTA_CREDITO, "FC02", 1, LocalDate.of(2026, 6, 16),
                LocalTime.of(9, 30), null, new Emisor("20000000001", "EMPRESA DEMO S.A.C.", "Insumos Demo", null),
                new Receptor("20123456786", "BOTICA EL EJEMPLO S.A.C.", "Av. Central 789"),
                List.of(new Linea("GASA ESTÉRIL\nLOTE: G-1 VCTO: 02/2029", "Paquete", 1, new BigDecimal("118.00"),
                        new BigDecimal("100.00"), new BigDecimal("118.00"))),
                new BigDecimal("100.00"), new BigDecimal("18.00"), new BigDecimal("118.00"), referencia);
    }

    @ParameterizedTest
    @ValueSource(strings = { "otra", "" })
    void avisaSiLaContrasenaDelCertificadoNoEs(String contrasena) throws IOException {
        byte[] p12 = p12();
        assertThatThrownBy(() -> FirmaDigital.de(p12, contrasena)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("contraseña");
    }

    @Test
    void enProduccionAvisaHastaCuandoValeElCertificadoOQueFalta() throws IOException {
        Clock lima = Clock.system(ZoneId.of("America/Lima"));
        String certificado = Base64.getEncoder().encodeToString(p12());
        assertThat(new ConexionSunat("PRODUCCION", certificado, "prueba123", "USUARIO1", "clave", "", "", lima)
                .certificado()).isEqualTo(new Certificado(LocalDate.of(2046, 12, 3), null));
        assertThat(new ConexionSunat("PRODUCCION", certificado, "otra", "USUARIO1", "clave", "", "", lima)
                .certificado().problema()).contains("contraseña");
        assertThat(new ConexionSunat("PRODUCCION", "", "", "USUARIO1", "clave", "", "", lima).certificado())
                .isEqualTo(new Certificado(null, "Falta el certificado digital en la configuración del servidor"));
        assertThat(new ConexionSunat("APAGADO", "", "", "", "", "", "", lima).certificado()).isNull();
    }

    private static Document comprobante() {
        return ComprobanteXml.generar(new DatosComprobante(TipoComprobante.FACTURA, "F002", 12,
                LocalDate.of(2026, 6, 15), LocalTime.of(12, 0), null,
                new Emisor("20000000001", "EMPRESA DEMO S.A.C.", "Insumos Demo", null),
                new Receptor("20000000001", "BOTICA EL EJEMPLO S.A.C.", null),
                List.of(new Linea("AGUJA 21G x 1 1/2\" & <ÑANDÚ>\nLOTE: A-1 VCTO: 06/2029", "Caja", 1,
                        new BigDecimal("118.00"), new BigDecimal("100.00"), new BigDecimal("118.00"))),
                new BigDecimal("100.00"), new BigDecimal("18.00"), new BigDecimal("118.00")));
    }

    private static boolean firmaValida(Document xml) throws Exception {
        var certificado = CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(
                Base64.getMimeDecoder().decode(Xml.texto(xml, "X509Certificate"))));
        XMLSignatureFactory fabrica = XMLSignatureFactory.getInstance("DOM");
        DOMValidateContext contexto = new DOMValidateContext(certificado.getPublicKey(),
                xml.getElementsByTagNameNS(XMLSignature.XMLNS, "Signature").item(0));
        return fabrica.unmarshalXMLSignature(contexto).validate(contexto);
    }

    private static FirmaDigital certificado() throws IOException {
        return FirmaDigital.de(p12(), "prueba123");
    }

    private static byte[] p12() throws IOException {
        try (var archivo = ReglasDeSunatTest.class.getResourceAsStream("/sunat/certificado-de-prueba.p12")) {
            return archivo.readAllBytes();
        }
    }
}

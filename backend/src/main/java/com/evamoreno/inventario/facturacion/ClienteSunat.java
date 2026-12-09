package com.evamoreno.inventario.facturacion;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

/** Habla con el servicio web de SUNAT: envía un comprobante y, si SUNAT ya lo tenía, pide su constancia. */
final class ClienteSunat {

    private static final Logger LOG = LoggerFactory.getLogger(ClienteSunat.class);

    /** SUNAT ya tiene un comprobante con ese número: pasa si lo recibió pero la respuesta se perdió en el camino. */
    private static final int YA_REGISTRADO = 1033;
    /** Antes de 1000 son fallas del servicio o de la clave SOL: se reintenta. Desde ahí, el comprobante está mal. */
    private static final int PRIMER_ERROR_DEL_COMPROBANTE = 1000;
    private static final int TAMANO_MAXIMO = 2_000_000;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final URI envio;
    private final URI consulta;
    private final String usuario;
    private final String clave;
    private final Duration espera;

    /**
     * @param consulta dirección para pedir la constancia de un comprobante ya enviado; null en el ambiente de pruebas,
     *                 que no la tiene
     * @param usuario  usuario SOL secundario, sin el RUC
     */
    ClienteSunat(String envio, String consulta, String usuario, String clave, Duration espera) {
        this.envio = URI.create(envio);
        this.consulta = consulta == null || consulta.isBlank() ? null : URI.create(consulta);
        this.usuario = usuario;
        this.clave = clave;
        this.espera = espera;
    }

    /** Qué pasó con un comprobante. */
    sealed interface Respuesta {

        /** @param observaciones avisos de SUNAT que no impiden que sea válido */
        record Aceptado(byte[] constancia, String mensaje, List<String> observaciones) implements Respuesta {
        }

        /**
         * No es válido y hay que emitir otro, con otro número.
         *
         * @param constancia null si SUNAT respondió con un error, sin constancia
         */
        record Rechazado(byte[] constancia, int codigo, String mensaje) implements Respuesta {
        }

        /** No llegó o no se sabe: hay que volver a enviarlo. */
        record SinRespuesta(String motivo) implements Respuesta {
        }
    }

    /**
     * @param reenvio ya se intentó antes: quizá SUNAT lo recibió y la respuesta se perdió en el camino. En ese caso, si
     *                SUNAT dice que ya lo tiene, vale la constancia que dio entonces. En el primer envío, en cambio,
     *                significa que ese número ya se usó en otro comprobante.
     */
    Respuesta enviar(String ruc, TipoComprobante tipo, String serie, int numero, byte[] xml, boolean reenvio) {
        String archivo = ruc + "-" + tipo.codigo() + "-" + DatosComprobante.codigo(serie, numero);
        try {
            try {
                Document respuesta = pedir(envio, ruc, "<ser:sendBill><fileName>" + archivo
                        + ".zip</fileName><contentFile>" + Base64.getEncoder().encodeToString(zip(archivo + ".xml", xml))
                        + "</contentFile></ser:sendBill>");
                return leerConstancia(Xml.texto(respuesta, "applicationResponse"));
            } catch (ErrorDeSunat e) {
                LOG.warn("SUNAT respondió con un error al enviar {}: {}", archivo, e.getMessage());
                return segunElError(e, ruc, tipo, serie, numero, reenvio);
            }
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn("SUNAT no respondió al enviar {}: {}", archivo, e.toString());
            return new Respuesta.SinRespuesta("SUNAT no respondió");
        }
    }

    private Respuesta segunElError(ErrorDeSunat e, String ruc, TipoComprobante tipo, String serie, int numero,
            boolean reenvio) throws IOException {
        if (e.codigo < PRIMER_ERROR_DEL_COMPROBANTE) {
            return new Respuesta.SinRespuesta(e.getMessage());
        }
        if (reenvio && consulta != null) {
            String constancia = Xml.texto(pedir(consulta, ruc, "<ser:getStatusCdr><rucComprobante>" + ruc
                    + "</rucComprobante><tipoComprobante>" + tipo.codigo() + "</tipoComprobante><serieComprobante>" + serie
                    + "</serieComprobante><numeroComprobante>" + numero + "</numeroComprobante></ser:getStatusCdr>"),
                    "content");
            if (constancia != null && !constancia.isEmpty()) {
                return leerConstancia(constancia);
            }
        }
        if (e.codigo == YA_REGISTRADO) {
            return reenvio ? new Respuesta.SinRespuesta(e.getMessage())
                    : new Respuesta.Rechazado(null, e.codigo, "Ese número ya se usó en SUNAT");
        }
        return new Respuesta.Rechazado(null, e.codigo, e.getMessage());
    }

    // ------------------------------------------------------------------ servicio web

    private Document pedir(URI direccion, String ruc, String pedido) throws IOException {
        String sobre = "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\""
                + " xmlns:ser=\"http://service.sunat.gob.pe\""
                + " xmlns:wsse=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd\">"
                + "<soapenv:Header><wsse:Security><wsse:UsernameToken><wsse:Username>" + escapar(ruc + usuario)
                + "</wsse:Username><wsse:Password>" + escapar(clave)
                + "</wsse:Password></wsse:UsernameToken></wsse:Security></soapenv:Header><soapenv:Body>" + pedido
                + "</soapenv:Body></soapenv:Envelope>";
        HttpResponse<byte[]> respuesta;
        try {
            respuesta = http.send(HttpRequest.newBuilder(direccion).timeout(espera)
                    .header("Content-Type", "text/xml; charset=utf-8")
                    .header("SOAPAction", "\"\"")
                    .POST(HttpRequest.BodyPublishers.ofString(sobre, StandardCharsets.UTF_8)).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Se interrumpió el envío", e);
        }
        Document documento;
        try {
            documento = Xml.leer(respuesta.body()); // cuando está caído manda una página web: no es XML
        } catch (IOException e) {
            throw new IOException("HTTP " + respuesta.statusCode() + " sin XML: "
                    + new String(respuesta.body(), 0, Math.min(respuesta.body().length, 200), StandardCharsets.UTF_8), e);
        }
        if (documento.getElementsByTagNameNS("*", "Fault").getLength() > 0) {
            throw ErrorDeSunat.de(Xml.texto(documento, "faultcode"), Xml.texto(documento, "faultstring"),
                    Xml.texto(documento, "message"));
        }
        if (respuesta.statusCode() != 200) {
            throw new IOException("HTTP " + respuesta.statusCode());
        }
        return documento;
    }

    /** SUNAT respondió con un error en vez de la constancia: el comprobante no quedó registrado con ese envío. */
    private static final class ErrorDeSunat extends IOException {

        private static final long serialVersionUID = 1L;

        private final int codigo;

        private ErrorDeSunat(int codigo, String mensaje) {
            super(mensaje);
            this.codigo = codigo;
        }

        /**
         * El código puede venir en faultcode ("soap-env:Client.1033") o ser el faultstring ("1033"), con la
         * explicación en message.
         */
        static ErrorDeSunat de(String faultcode, String faultstring, String message) {
            boolean codigoEnElTexto = faultstring != null && faultstring.matches("\\d{1,5}");
            String digitos = codigoEnElTexto ? faultstring
                    : faultcode != null && faultcode.matches(".*\\D\\d{1,5}") ? faultcode.replaceAll(".*\\D", "") : "0";
            String texto = codigoEnElTexto ? message : faultstring;
            return new ErrorDeSunat(Integer.parseInt(digitos),
                    "SUNAT: " + (texto == null || texto.isEmpty() ? "error" : texto)
                            + (digitos.equals("0") ? "" : " (" + digitos + ")"));
        }
    }

    private static String escapar(String texto) {
        return texto.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // ------------------------------------------------------------------ constancia (CDR)

    private static Respuesta leerConstancia(String base64) throws IOException {
        if (base64 == null || base64.isEmpty()) {
            return new Respuesta.SinRespuesta("SUNAT respondió sin la constancia");
        }
        byte[] constancia = unzip(Base64.getMimeDecoder().decode(base64));
        Document documento = Xml.leer(constancia);
        String codigo = Xml.texto(documento, "ResponseCode");
        String mensaje = Xml.texto(documento, "Description");
        if (codigo == null || !codigo.matches("\\d{1,5}")) {
            return new Respuesta.SinRespuesta("La constancia de SUNAT no se entiende");
        }
        int numero = Integer.parseInt(codigo);
        // 0 = aceptado; desde 4000 son observaciones: también es válido
        return numero == 0 || numero >= 4000 ? new Respuesta.Aceptado(constancia, mensaje, notas(documento))
                : new Respuesta.Rechazado(constancia, numero, mensaje);
    }

    private static List<String> notas(Document documento) {
        NodeList notas = documento.getElementsByTagNameNS("*", "Note");
        List<String> textos = new ArrayList<>();
        for (int i = 0; i < notas.getLength(); i++) {
            textos.add(notas.item(i).getTextContent().strip());
        }
        return textos;
    }

    static byte[] zip(String nombre, byte[] contenido) throws IOException {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(salida)) {
            zip.putNextEntry(new ZipEntry(nombre));
            zip.write(contenido);
            zip.closeEntry();
        }
        return salida.toByteArray();
    }

    /** El XML que viene dentro (a veces hay también una carpeta vacía). */
    static byte[] unzip(byte[] archivo) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archivo))) {
            for (ZipEntry entrada = zip.getNextEntry(); entrada != null; entrada = zip.getNextEntry()) {
                if (!entrada.isDirectory() && entrada.getName().toLowerCase().endsWith(".xml")) {
                    byte[] contenido = zip.readNBytes(TAMANO_MAXIMO);
                    if (contenido.length == TAMANO_MAXIMO) {
                        throw new IOException("La constancia es demasiado grande");
                    }
                    return contenido;
                }
            }
        }
        throw new IOException("El archivo de SUNAT no trae la constancia");
    }
}

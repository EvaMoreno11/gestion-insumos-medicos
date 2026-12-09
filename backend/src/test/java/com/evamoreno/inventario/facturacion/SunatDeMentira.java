package com.evamoreno.inventario.facturacion;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;

import org.w3c.dom.Document;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** Un servicio web como el de SUNAT, en esta computadora, que responde lo que cada prueba le pida. */
final class SunatDeMentira implements AutoCloseable {

    /** Lo que responde: el código HTTP y el contenido. Con código 0 corta la conexión sin responder. */
    record Contestacion(int http, String contenido) {
    }

    private final HttpServer servidor;
    /** El XML de cada comprobante recibido, en orden. */
    final List<Document> recibidos = Collections.synchronizedList(new ArrayList<>());
    /** Usuario de cada petición, en orden. */
    final List<String> usuarios = Collections.synchronizedList(new ArrayList<>());
    volatile Contestacion alEnviar = aceptado();
    volatile Contestacion alConsultar = sinConstancia();
    volatile int consultas;

    SunatDeMentira() {
        try {
            servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        servidor.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        servidor.createContext("/envio", pedido -> {
            Document sobre = Xml.leer(pedido.getRequestBody().readAllBytes());
            usuarios.add(Xml.texto(sobre, "Username"));
            recibidos.add(Xml.leer(ClienteSunat.unzip(Base64.getDecoder().decode(Xml.texto(sobre, "contentFile")))));
            contestar(pedido, alEnviar);
        });
        servidor.createContext("/consulta", pedido -> {
            pedido.getRequestBody().readAllBytes();
            consultas++;
            contestar(pedido, alConsultar);
        });
        servidor.start();
    }

    void reiniciar() {
        recibidos.clear();
        usuarios.clear();
        consultas = 0;
        alEnviar = aceptado();
        alConsultar = sinConstancia();
    }

    String urlEnvio() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort() + "/envio";
    }

    String urlConsulta() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort() + "/consulta";
    }

    private static void contestar(HttpExchange pedido, Contestacion c) throws IOException {
        if (c.http() != 0) {
            byte[] contenido = c.contenido().getBytes(StandardCharsets.UTF_8);
            pedido.sendResponseHeaders(c.http(), contenido.length);
            pedido.getResponseBody().write(contenido);
        }
        pedido.close();
    }

    @Override
    public void close() {
        servidor.stop(0);
    }

    // ------------------------------------------------------------------ contestaciones

    static Contestacion aceptado(String... observaciones) {
        return constancia("applicationResponse", observaciones.length == 0 ? "0" : "4000", "Ha sido aceptada",
                observaciones);
    }

    static Contestacion rechazado(int codigo, String mensaje) {
        return constancia("applicationResponse", String.valueOf(codigo), mensaje);
    }

    /** Respuesta a la consulta cuando SUNAT ya tenía el comprobante y lo había aceptado. */
    static Contestacion yaAceptado() {
        return constancia("content", "0", "Ha sido aceptada");
    }

    static Contestacion sinConstancia() {
        return sobre(200, "<statusCode>0127</statusCode><statusMessage>El ticket no existe</statusMessage>");
    }

    static Contestacion error(String faultcode, String faultstring) {
        return sobre(500, "<soap:Fault xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\"><faultcode>" + faultcode
                + "</faultcode><faultstring>" + faultstring + "</faultstring></soap:Fault>");
    }

    /** Lo que manda cuando está en mantenimiento: una página web. */
    static Contestacion caido() {
        return new Contestacion(503, "<html><body>Servicio no disponible<br></body></html>");
    }

    static Contestacion corta() {
        return new Contestacion(0, "");
    }

    private static Contestacion constancia(String etiqueta, String codigo, String mensaje, String... notas) {
        StringBuilder xml = new StringBuilder("<ApplicationResponse>");
        for (String nota : notas) {
            xml.append("<Note>").append(nota).append("</Note>");
        }
        xml.append("<ResponseCode>").append(codigo).append("</ResponseCode><Description>").append(mensaje)
                .append("</Description></ApplicationResponse>");
        try {
            return sobre(200, "<" + etiqueta + ">" + Base64.getEncoder().encodeToString(
                    ClienteSunat.zip("R-constancia.xml", xml.toString().getBytes(StandardCharsets.UTF_8)))
                    + "</" + etiqueta + ">");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Contestacion sobre(int http, String contenido) {
        return new Contestacion(http, "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body>"
                + contenido + "</s:Body></s:Envelope>");
    }
}

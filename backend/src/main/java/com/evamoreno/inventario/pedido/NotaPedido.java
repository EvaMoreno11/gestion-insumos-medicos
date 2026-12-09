package com.evamoreno.inventario.pedido;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Contenido de una nota de pedido, listo para dibujarse en Excel o en PDF.
 * No incluye costo, porcentaje ni categoría del cliente: son datos internos.
 * Con el mismo formato salen las hojas de un pedido pendiente: la cotización y la hoja para alistar.
 *
 * @param numero    número de la nota (0001-007323); null si el pedido aún es un borrador o es "Solo tabla"
 * @param clienteDocumento RUC o DNI del cliente (sirve para facturar); null si no lo tiene
 * @param contacto  persona y teléfono de contacto del local, ya unidos
 * @param soloTabla true: se dibuja solo la tabla con el total (sin negocio, cliente, fecha ni número);
 *                  en ese caso los datos del encabezado van vacíos
 * @param hoja      qué documento es (nota, cotización o para alistar)
 * @param logo      logo del negocio en PNG, para el PDF; null si no hay o si el documento va sin él
 */
public record NotaPedido(String negocio, String negocioDireccion, String negocioTelefono, String numero,
        String cliente, String clienteDocumento, String local, String puntoLlegada, String contacto, LocalDate fecha,
        List<Fila> filas,
        BigDecimal total, String nombreArchivo, boolean borrador, boolean soloTabla, Hoja hoja, byte[] logo) {

    /** En la hoja para alistar, lo que va en la columna Lote de las unidades que todavía no hay. */
    static final String FALTA = "FALTA";

    /** Qué documento es: cambia el título y, en la hoja para alistar, quita los precios. */
    public enum Hoja {
        /** La nota de pedido de siempre (con número cuando se despacha). */
        NOTA,
        /** Para el cliente, antes de despachar: una fila por producto, con precios. */
        COTIZACION,
        /** Para alistar, antes de despachar: una fila por lote y lo que falta; sin precios. */
        ALISTAR
    }

    /** Documento sin encabezado: solo la tabla de productos con el total. */
    static NotaPedido soloTabla(List<Fila> filas, BigDecimal total, String nombreArchivo, boolean borrador,
            Hoja hoja) {
        return new NotaPedido(null, null, null, null, null, null, null, null, null, null, filas, total,
                nombreArchivo, borrador, true, hoja, null);
    }

    /**
     * Una fila de la tabla. Cuando un ítem sale de varios lotes hay una fila por lote:
     * solo la primera lleva número de ítem.
     *
     * @param vencimiento mes y año (03/2027) o null
     */
    public record Fila(Integer numero, String descripcion, String presentacion, String laboratorio, String lote,
            String vencimiento, int cantidad, BigDecimal precio, BigDecimal total) {
    }

    /** "RUC" si tiene 11 dígitos, "DNI" si tiene 8; si no, "RUC/DNI". */
    public String etiquetaDocumento() {
        String digitos = clienteDocumento == null ? "" : clienteDocumento.replaceAll("\\D", "");
        return digitos.length() == 11 ? "RUC" : digitos.length() == 8 ? "DNI" : "RUC/DNI";
    }

    public boolean esBorrador() {
        return borrador;
    }

    /** "Av. Principal 123 · Tel. 987 654 321" (solo lo que exista). */
    public String negocioContacto() {
        String telefono = negocioTelefono == null ? null : "Tel. " + negocioTelefono;
        return unir(negocioDireccion, telefono);
    }

    static String unir(String a, String b) {
        if (a == null || a.isBlank()) {
            return b == null ? "" : b;
        }
        return b == null || b.isBlank() ? a : a + " · " + b;
    }
}

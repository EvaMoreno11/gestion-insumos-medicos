package com.evamoreno.inventario.facturacion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Todo lo que lleva una factura o boleta, tal como se envía a SUNAT y se imprime.
 *
 * @param vence null = al contado; si no, al crédito en una sola cuota
 */
record DatosComprobante(TipoComprobante tipo, String serie, int numero, LocalDate fecha, LocalTime hora,
        LocalDate vence, Emisor emisor, Receptor receptor, List<Linea> lineas, BigDecimal gravada, BigDecimal igv,
        BigDecimal total) {

    record Emisor(String ruc, String razonSocial, String nombreComercial, String direccion) {
    }

    /** @param documento RUC o DNI; null = boleta a un cliente sin documento */
    record Receptor(String documento, String nombre, String direccion) {
    }

    /**
     * @param descripcion el producto y, en otro renglón, su lote
     * @param unidad como la llama el negocio: "Caja", "Display"...
     * @param precio de una unidad, con IGV
     * @param valor  de toda la línea, sin IGV
     * @param total  de toda la línea, con IGV
     */
    record Linea(String descripcion, String unidad, int cantidad, BigDecimal precio, BigDecimal valor,
            BigDecimal total) {

        BigDecimal igv() {
            return total.subtract(valor);
        }
    }

    /** "F002-000012", igual en el XML, en el PDF y en la app. */
    String codigo() {
        return codigo(serie, numero);
    }

    static String codigo(String serie, int numero) {
        return "%s-%06d".formatted(serie, numero);
    }

    /** Nombre del archivo que exige SUNAT: RUC-tipo-serie-número. */
    String nombreArchivo() {
        return emisor.ruc() + "-" + tipo.codigo() + "-" + codigo();
    }
}

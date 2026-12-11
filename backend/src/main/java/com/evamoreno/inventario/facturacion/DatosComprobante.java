package com.evamoreno.inventario.facturacion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Todo lo que lleva una factura, boleta o nota de crédito, tal como se envía a SUNAT y se imprime.
 *
 * @param vence      null = al contado; si no, al crédito en una sola cuota
 * @param referencia solo en una nota de crédito: la factura o boleta que anula
 */
record DatosComprobante(TipoComprobante tipo, String serie, int numero, LocalDate fecha, LocalTime hora,
        LocalDate vence, Emisor emisor, Receptor receptor, List<Linea> lineas, BigDecimal gravada, BigDecimal igv,
        BigDecimal total, Referencia referencia) {

    /** Una factura o boleta, que no modifica a otra. */
    DatosComprobante(TipoComprobante tipo, String serie, int numero, LocalDate fecha, LocalTime hora, LocalDate vence,
            Emisor emisor, Receptor receptor, List<Linea> lineas, BigDecimal gravada, BigDecimal igv, BigDecimal total) {
        this(tipo, serie, numero, fecha, hora, vence, emisor, receptor, lineas, gravada, igv, total, null);
    }

    record Emisor(String ruc, String razonSocial, String nombreComercial, String direccion) {
    }

    /**
     * @param documento RUC o DNI; null = boleta a un cliente sin documento
     * @param local     a cuál de sus locales se entregó, si tiene más de uno; solo sale en el PDF (no va a SUNAT)
     */
    record Receptor(String documento, String nombre, String direccion, String local) {

        Receptor(String documento, String nombre, String direccion) {
            this(documento, nombre, direccion, null);
        }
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

    /**
     * La factura o boleta que anula una nota de crédito.
     *
     * @param codigo "F002-000012"
     * @param motivo lo que escribió el usuario
     */
    record Referencia(TipoComprobante tipo, String codigo, LocalDate fecha, String motivo) {

        /** Catálogo 09 de SUNAT: la nota de crédito anula toda la operación. */
        static final String ANULACION = "01";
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

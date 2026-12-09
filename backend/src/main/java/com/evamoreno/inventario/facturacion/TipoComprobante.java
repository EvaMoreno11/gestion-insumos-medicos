package com.evamoreno.inventario.facturacion;

/** Comprobantes que emite la app, con su código en SUNAT (catálogo 01). */
public enum TipoComprobante {

    FACTURA("01", "FACTURA ELECTRÓNICA"),
    BOLETA("03", "BOLETA DE VENTA ELECTRÓNICA"),
    /** Anula una factura o boleta. */
    NOTA_CREDITO("07", "NOTA DE CRÉDITO ELECTRÓNICA");

    private final String codigo;
    private final String titulo;

    TipoComprobante(String codigo, String titulo) {
        this.codigo = codigo;
        this.titulo = titulo;
    }

    public String codigo() {
        return codigo;
    }

    public String titulo() {
        return titulo;
    }
}

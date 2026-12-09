package com.evamoreno.inventario.facturacion;

/** A dónde van los comprobantes. Se elige con la variable de entorno SUNAT_AMBIENTE. */
public enum Ambiente {

    /** No se factura: la app no muestra nada de facturación. */
    APAGADO,
    /** Al ambiente de pruebas de SUNAT: sin valor legal. */
    PRUEBAS,
    /** Comprobantes reales. */
    PRODUCCION
}

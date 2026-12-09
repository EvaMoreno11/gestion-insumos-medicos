package com.evamoreno.inventario.facturacion;

public enum EstadoComprobante {

    /** Emitido y firmado, pero SUNAT todavía no respondió: la app lo vuelve a enviar sola. */
    POR_ENVIAR,
    /** SUNAT lo aceptó y dio su constancia. */
    ACEPTADO,
    /** SUNAT no lo aceptó: no vale y hay que emitir otro. */
    RECHAZADO
}

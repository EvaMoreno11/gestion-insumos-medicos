package com.evamoreno.inventario.common;

/** Demasiados intentos sin resultado en poco tiempo: hay que esperar (se responde 429). */
public class DemasiadosIntentosException extends RuntimeException {

    public DemasiadosIntentosException(String mensaje) {
        super(mensaje);
    }
}

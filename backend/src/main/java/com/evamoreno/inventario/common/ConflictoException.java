package com.evamoreno.inventario.common;

import java.util.Map;

/** Se lanza cuando la operación choca con datos existentes, p. ej. un duplicado (se responde 409). */
public class ConflictoException extends RuntimeException {

    private final transient Map<String, Object> datos;

    public ConflictoException(String mensaje) {
        this(mensaje, Map.of());
    }

    /** @param datos con qué chocó: van en la respuesta, para que la app pueda ofrecer cómo resolverlo */
    public ConflictoException(String mensaje, Map<String, Object> datos) {
        super(mensaje);
        this.datos = datos;
    }

    public Map<String, Object> getDatos() {
        return datos;
    }
}

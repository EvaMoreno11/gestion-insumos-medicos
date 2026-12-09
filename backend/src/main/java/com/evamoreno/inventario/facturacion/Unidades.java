package com.evamoreno.inventario.facturacion;

import java.util.Map;

import com.evamoreno.inventario.common.TextoBusqueda;

/**
 * Código de SUNAT (catálogo 03) para la unidad de un producto. SUNAT rechaza un comprobante con un código que no está
 * en su lista, así que lo que no tiene código propio ("Display", "Tira", "Blíster"...) va como unidad, que sirve para
 * cualquier producto. En el PDF siempre sale la palabra que usa el negocio.
 */
final class Unidades {

    static final String UNIDAD = "NIU";

    private static final Map<String, String> CODIGOS = Map.ofEntries(
            Map.entry("unidad", UNIDAD), Map.entry("unidades", UNIDAD),
            Map.entry("caja", "BX"), Map.entry("cajas", "BX"),
            Map.entry("paquete", "PK"), Map.entry("paquetes", "PK"),
            Map.entry("bolsa", "BG"), Map.entry("bolsas", "BG"),
            Map.entry("docena", "DZN"), Map.entry("docenas", "DZN"),
            Map.entry("par", "PR"), Map.entry("pares", "PR"),
            Map.entry("ciento", "CEN"), Map.entry("cientos", "CEN"),
            Map.entry("kit", "KT"), Map.entry("kits", "KT"),
            Map.entry("juego", "SET"), Map.entry("juegos", "SET"), Map.entry("set", "SET"));

    private Unidades() {
    }

    /** @param unidad "Caja", "Display"... */
    static String codigo(String unidad) {
        return CODIGOS.getOrDefault(TextoBusqueda.normalizar(unidad), UNIDAD);
    }

    /**
     * La unidad de un ítem escrito a mano sale de su presentación ("Caja x 100" → "Caja"), si empieza con una que se
     * conoce; si no, "Unidad".
     */
    static String dePresentacion(String presentacion) {
        String primera = presentacion == null ? "" : presentacion.strip().split("\\s+")[0];
        return CODIGOS.containsKey(TextoBusqueda.normalizar(primera)) ? primera : "Unidad";
    }
}

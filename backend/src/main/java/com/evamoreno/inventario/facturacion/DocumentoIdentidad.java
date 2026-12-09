package com.evamoreno.inventario.facturacion;

/** RUC o DNI de un cliente, como los pide SUNAT (catálogo 06). */
final class DocumentoIdentidad {

    static final String RUC = "6";
    static final String DNI = "1";
    /** Boleta a un cliente sin documento. */
    static final String SIN_DOCUMENTO = "0";

    private static final int[] PESOS = { 5, 4, 3, 2, 7, 6, 5, 4, 3, 2 };

    private DocumentoIdentidad() {
    }

    static String tipo(String numero) {
        return numero == null ? SIN_DOCUMENTO : numero.length() == 11 ? RUC : DNI;
    }

    /** El último dígito del RUC se calcula con los otros diez: así se detecta uno mal escrito. */
    static boolean esRuc(String numero) {
        if (numero == null || !numero.matches("(10|15|16|17|20)\\d{9}")) {
            return false;
        }
        int suma = 0;
        for (int i = 0; i < PESOS.length; i++) {
            suma += PESOS[i] * (numero.charAt(i) - '0');
        }
        return (11 - suma % 11) % 10 == numero.charAt(10) - '0';
    }

    static boolean esDni(String numero) {
        return numero != null && numero.matches("\\d{8}");
    }
}

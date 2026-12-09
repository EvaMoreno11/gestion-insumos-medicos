package com.evamoreno.inventario.facturacion;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** El total en letras, como va en una factura: "UN MIL DOSCIENTOS TRECE CON 04/100 SOLES". */
final class MontoEnLetras {

    private static final String[] HASTA_29 = { "", "UN", "DOS", "TRES", "CUATRO", "CINCO", "SEIS", "SIETE", "OCHO",
            "NUEVE", "DIEZ", "ONCE", "DOCE", "TRECE", "CATORCE", "QUINCE", "DIECISÉIS", "DIECISIETE", "DIECIOCHO",
            "DIECINUEVE", "VEINTE", "VEINTIÚN", "VEINTIDÓS", "VEINTITRÉS", "VEINTICUATRO", "VEINTICINCO",
            "VEINTISÉIS", "VEINTISIETE", "VEINTIOCHO", "VEINTINUEVE" };
    private static final String[] DECENAS = { "", "", "", "TREINTA", "CUARENTA", "CINCUENTA", "SESENTA", "SETENTA",
            "OCHENTA", "NOVENTA" };
    private static final String[] CENTENAS = { "", "CIENTO", "DOSCIENTOS", "TRESCIENTOS", "CUATROCIENTOS",
            "QUINIENTOS", "SEISCIENTOS", "SETECIENTOS", "OCHOCIENTOS", "NOVECIENTOS" };

    private MontoEnLetras() {
    }

    static String soles(BigDecimal monto) {
        BigDecimal redondeado = monto.setScale(2, RoundingMode.HALF_UP);
        long entero = redondeado.longValue();
        int centimos = redondeado.remainder(BigDecimal.ONE).movePointRight(2).intValueExact();
        // "31" va con "uno" cuando está solo, sin otra palabra después: TREINTA Y UNO CON 00/100
        String letras = entero == 0 ? "CERO" : enteros(entero);
        if (letras.endsWith("VEINTIÚN")) {
            letras = letras.substring(0, letras.length() - 2) + "UNO";
        } else if (letras.equals("UN") || letras.endsWith(" UN")) {
            letras += "O";
        }
        return "%s CON %02d/100 SOLES".formatted(letras, centimos);
    }

    private static String enteros(long n) {
        if (n >= 1_000_000) {
            long millones = n / 1_000_000;
            return unir(enteros(millones) + (millones == 1 ? " MILLÓN" : " MILLONES"), enteros(n % 1_000_000));
        }
        if (n >= 1000) {
            return unir(hasta999((int) (n / 1000)) + " MIL", enteros(n % 1000));
        }
        return hasta999((int) n);
    }

    private static String hasta999(int n) {
        if (n == 100) {
            return "CIEN";
        }
        int resto = n % 100;
        String decenas = resto < 30 ? HASTA_29[resto]
                : DECENAS[resto / 10] + (resto % 10 == 0 ? "" : " Y " + HASTA_29[resto % 10]);
        return unir(CENTENAS[n / 100], decenas);
    }

    private static String unir(String a, String b) {
        return a.isEmpty() || b.isEmpty() ? a + b : a + " " + b;
    }
}

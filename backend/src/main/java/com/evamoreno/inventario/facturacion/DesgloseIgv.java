package com.evamoreno.inventario.facturacion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Separa el IGV de una venta cuyos precios ya lo incluyen. El valor de venta sale del total (total / 1.18), para que
 * el IGV sea exacto al céntimo, y se reparte entre las líneas de modo que sumen justo eso: al redondear línea por
 * línea podrían faltar o sobrar céntimos.
 *
 * @param gravada valor de venta total, sin IGV
 * @param igv     gravada + igv = total
 * @param valores valor de venta de cada línea, sin IGV, en el mismo orden
 */
record DesgloseIgv(BigDecimal gravada, BigDecimal igv, List<BigDecimal> valores) {

    static final BigDecimal PORCENTAJE = new BigDecimal("18");
    private static final BigDecimal DIVISOR = new BigDecimal("1.18");
    private static final BigDecimal CENTIMO = new BigDecimal("0.01");

    /** @param totales total de cada línea, con IGV */
    static DesgloseIgv de(List<BigDecimal> totales) {
        BigDecimal total = suma(totales);
        BigDecimal gravada = sinIgv(total, 2, RoundingMode.HALF_UP);

        // Cada línea hacia abajo, y los céntimos que faltan van a las que más perdieron al redondear
        List<BigDecimal> valores = new ArrayList<>(totales.stream().map(t -> sinIgv(t, 2, RoundingMode.DOWN)).toList());
        int faltan = gravada.subtract(suma(valores)).movePointRight(2).intValueExact();
        IntStream.range(0, totales.size()).boxed()
                .sorted(Comparator.comparing(
                        (Integer i) -> sinIgv(totales.get(i), 10, RoundingMode.HALF_UP).subtract(valores.get(i)))
                        .reversed())
                .limit(faltan).toList()
                .forEach(i -> valores.set(i, valores.get(i).add(CENTIMO)));
        return new DesgloseIgv(gravada, total.subtract(gravada), List.copyOf(valores));
    }

    /** Precio de una unidad sin IGV, con los decimales que admite SUNAT. */
    static BigDecimal valorUnitario(BigDecimal precio) {
        return sinIgv(precio, 10, RoundingMode.HALF_UP);
    }

    private static BigDecimal sinIgv(BigDecimal monto, int decimales, RoundingMode redondeo) {
        return monto.divide(DIVISOR, decimales, redondeo);
    }

    private static BigDecimal suma(List<BigDecimal> montos) {
        return montos.stream().reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.UNNECESSARY);
    }
}

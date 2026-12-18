package com.evamoreno.inventario.stock;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Vuelve a recorrer el historial de un lote, del primer movimiento al último, para corregir una entrada que no es la
 * última. Los movimientos llegan en el orden en que se registraron.
 */
final class RecuentoDeLote {

    private RecuentoDeLote() {
    }

    /**
     * Unidades de la entrada que ya salieron del lote: lo que falta para que, quitándola entera, el lote nunca quede
     * en negativo desde ese momento. Si entraron 10 y después llegó a haber 4, ya salieron 6.
     */
    static int yaSalieron(Movimiento entrada, List<Movimiento> historial) {
        int hay = 0;
        int minimo = Integer.MAX_VALUE;
        boolean desdeLaEntrada = false;
        for (Movimiento m : historial) {
            hay += m.unidadesConSigno();
            desdeLaEntrada |= m == entrada;
            if (desdeLaEntrada) {
                minimo = Math.min(minimo, hay);
            }
        }
        return Math.max(0, entrada.getCantidad() - minimo);
    }

    /**
     * Rehace el costo promedio del lote y cuánto quedaba después de cada movimiento. El costo anotado en las salidas
     * NO cambia: es la ganancia de ventas pasadas. Solo lo que se venda desde ahora sale con el promedio nuevo.
     */
    static void rehacer(Lote lote, List<Movimiento> historial) {
        int hay = 0;
        BigDecimal promedio = null;
        // Lo que volvió de un pedido entra al promedio con el costo corregido con que habría salido, no con el anotado
        Map<String, BigDecimal> costoCorregido = new HashMap<>();
        for (Movimiento m : historial) {
            switch (m.getTipo()) {
                case ENTRADA -> promedio = Lote.promediar(promedio, hay, m.getCantidad(), m.getCostoUnitario());
                case DEVOLUCION -> promedio = Lote.promediar(promedio, hay, m.getCantidad(),
                        costoCorregido.getOrDefault(itemYCosto(m), m.getCostoUnitario()));
                case SALIDA -> costoCorregido.put(itemYCosto(m), promedio);
                case AJUSTE -> {
                    // cambia cuántas hay, no cuánto costaron
                }
            }
            hay += m.unidadesConSigno();
            m.fijarStockResultante(hay);
        }
        lote.fijarCostoPromedio(promedio);
    }

    private static String itemYCosto(Movimiento m) {
        BigDecimal costo = m.getCostoUnitario();
        return m.getPedidoItemId() + "|" + (costo == null ? "" : costo.stripTrailingZeros().toPlainString());
    }
}

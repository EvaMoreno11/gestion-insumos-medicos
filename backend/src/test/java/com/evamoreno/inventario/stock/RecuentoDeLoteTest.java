package com.evamoreno.inventario.stock;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Recuento del historial de un lote después de corregir una entrada. */
class RecuentoDeLoteTest {

    private final Lote lote = new Lote(null, "L-1", null);

    private Movimiento entrada(int cantidad, String costo) {
        lote.sumar(cantidad, new BigDecimal(costo));
        return Movimiento.entrada(lote, cantidad, new BigDecimal(costo), null, false);
    }

    private Movimiento salida(int cantidad, Long item) {
        lote.restar(cantidad);
        return new Movimiento(lote, TipoMovimiento.SALIDA, cantidad, null, item);
    }

    private Movimiento devolucion(int cantidad, String costo, Long item) {
        lote.sumar(cantidad, new BigDecimal(costo));
        return Movimiento.devolucion(lote, cantidad, new BigDecimal(costo), null, item);
    }

    @Test
    void cuentaCuantasDeLaEntradaYaSalieron() {
        Movimiento primera = entrada(10, "5");
        Movimiento salida = salida(7, 1L);
        Movimiento segunda = entrada(20, "6"); // llegó después: no tapa lo que ya había salido de la primera
        List<Movimiento> historial = List.of(primera, salida, segunda);

        assertThat(RecuentoDeLote.yaSalieron(primera, historial)).isEqualTo(7);
        assertThat(RecuentoDeLote.yaSalieron(segunda, historial)).isZero();
    }

    @Test
    void sinCambiosDejaTodoComoEstaba() {
        List<Movimiento> historial = List.of(entrada(10, "5"), salida(5, 1L), entrada(5, "6"), devolucion(2, "5", 1L));
        BigDecimal promedio = lote.getCostoPromedio();

        RecuentoDeLote.rehacer(lote, historial);

        assertThat(lote.getCostoPromedio()).isEqualByComparingTo(promedio);
        assertThat(historial).extracting(Movimiento::getStockResultante).containsExactly(10, 5, 10, 12);
    }

    @Test
    void conElCostoCorregidoCambiaElPromedioPeroNoElCostoDeLoVendido() {
        Movimiento mal = entrada(10, "50"); // era 5
        Movimiento vendida = salida(4, 1L);
        Movimiento vuelta = devolucion(1, "50", 1L);
        mal.corregir(10, new BigDecimal("5"));

        RecuentoDeLote.rehacer(lote, List.of(mal, vendida, vuelta));

        assertThat(lote.getCostoPromedio()).isEqualByComparingTo("5"); // también la unidad que volvió
        assertThat(vendida.getCostoUnitario()).isEqualByComparingTo("50");
        assertThat(vuelta.getCostoUnitario()).isEqualByComparingTo("50");
    }
}

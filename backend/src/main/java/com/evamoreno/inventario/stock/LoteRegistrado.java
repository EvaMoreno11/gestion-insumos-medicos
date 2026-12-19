package com.evamoreno.inventario.stock;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Lo que se sabe de un lote que ya existe, para decidir cuál vencimiento es el correcto cuando llega una entrada con
 * el mismo número y otra fecha. Va en la respuesta 409 como "loteRegistrado".
 *
 * @param ultimaEntrada cuándo entró por última vez (null si su entrada se eliminó y solo le quedan ajustes)
 * @param entraron      unidades de esa última entrada
 * @param entradas      cuántas entradas tiene el lote (contando la carga inicial)
 * @param quedan        unidades que tiene ahora
 */
public record LoteRegistrado(
        LocalDate fechaVencimiento,
        Instant ultimaEntrada,
        int entraron,
        int entradas,
        int quedan) {

    /** @param historial todos los movimientos del lote, en el orden en que se registraron */
    static LoteRegistrado de(Lote lote, List<Movimiento> historial) {
        List<Movimiento> entradas = historial.stream().filter(m -> m.getTipo() == TipoMovimiento.ENTRADA).toList();
        if (entradas.isEmpty()) {
            return new LoteRegistrado(lote.getFechaVencimiento(), null, 0, 0, lote.getCantidadActual());
        }
        Movimiento ultima = entradas.getLast();
        return new LoteRegistrado(lote.getFechaVencimiento(), ultima.getFecha(), ultima.getCantidad(),
                entradas.size(), lote.getCantidadActual());
    }
}

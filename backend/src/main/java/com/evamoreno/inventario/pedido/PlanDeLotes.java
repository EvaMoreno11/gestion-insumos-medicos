package com.evamoreno.inventario.pedido;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.evamoreno.inventario.stock.Lote;
import com.evamoreno.inventario.stock.PlanFefo;

/**
 * De qué lotes sale cada ítem de los pedidos pendientes, en el orden de la fila: como {@link RepartoDeStock}, pero
 * lote por lote. El primer pedido de la fila elige sus lotes con la regla de siempre ({@link PlanFefo}: primero el
 * que vence antes y, si vencen el mismo mes, de un solo lote cuando alcanza) y los siguientes eligen entre lo que
 * queda.
 *
 * <pre>
 * Lotes de guantes: A (vence 03/2027, 14 u.)  B (vence 09/2028, 50 u.)
 * Pedido 1 pide 20  →  14 del A + 6 del B
 * Pedido 2 pide 40  →  40 del B
 * </pre>
 *
 * Así cada pedido sabe qué cajas alistar antes de despachar, dos pedidos nunca cuentan las mismas unidades y, al
 * despachar (aunque sea fuera de turno), salen exactamente esos lotes. Es un cálculo puro: no toca el stock.
 */
final class PlanDeLotes {

    private PlanDeLotes() {
    }

    /**
     * @param demandasEnOrden ítems pendientes, en el orden de la fila
     * @param lotesPorProducto lotes que se pueden despachar de cada producto, en orden FEFO
     * @return los lotes de cada ítem (por id de ítem); vacío si no le toca nada
     */
    static Map<Long, List<PlanFefo.Asignacion>> calcular(List<RepartoDeStock.Demanda> demandasEnOrden,
            Map<Long, List<Lote>> lotesPorProducto) {
        Map<Long, Integer> queda = new HashMap<>(); // por id de lote
        lotesPorProducto.values().forEach(lotes -> lotes.forEach(l -> queda.put(l.getId(), l.getCantidadActual())));
        Map<Long, List<PlanFefo.Asignacion>> plan = new HashMap<>();
        for (RepartoDeStock.Demanda demanda : demandasEnOrden) {
            if (demanda.cantidad() <= 0) {
                plan.put(demanda.itemId(), List.of());
                continue;
            }
            List<Lote> lotes = lotesPorProducto.getOrDefault(demanda.productoId(), List.of());
            PlanFefo fefo = PlanFefo.calcular(lotes, l -> queda.get(l.getId()), demanda.cantidad());
            for (PlanFefo.Asignacion asignacion : fefo.asignaciones()) {
                queda.merge(asignacion.lote().getId(), -asignacion.cantidad(), Integer::sum);
            }
            plan.put(demanda.itemId(), fefo.asignaciones());
        }
        return plan;
    }

    /** Unidades que tiene aseguradas cada ítem (la suma de sus lotes). */
    static Map<Long, Integer> unidades(Map<Long, List<PlanFefo.Asignacion>> plan) {
        Map<Long, Integer> unidades = new HashMap<>();
        plan.forEach((itemId, lotes) -> unidades.put(itemId,
                lotes.stream().mapToInt(PlanFefo.Asignacion::cantidad).sum()));
        return unidades;
    }
}

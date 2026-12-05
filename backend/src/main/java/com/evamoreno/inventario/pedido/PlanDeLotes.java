package com.evamoreno.inventario.pedido;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
 *
 * <p><b>Lotes elegidos a mano</b> ("Cambiar lotes"): esos ítems se quedan primero con los lotes que eligieron y los
 * demás se reparten lo que queda, en el orden de la fila. La fila sigue decidiendo <em>cuántas</em> unidades le
 * tocan a cada uno; la elección solo cambia <em>de qué lotes</em>. Por eso una elección vale solo si suma justo lo
 * que le toca en la fila y esos lotes tienen las unidades; si no (cambió la cantidad, se despachó otro pedido, un
 * lote venció…), ese ítem vuelve a lo automático.
 */
final class PlanDeLotes {

    /**
     * @param lotes de qué lotes sale cada ítem (por id de ítem), en orden de vencimiento; vacío si no le toca nada
     * @param aMano ítems cuyos lotes se eligieron a mano (y la elección todavía sirve)
     */
    record Resultado(Map<Long, List<PlanFefo.Asignacion>> lotes, Set<Long> aMano) {

        static final Resultado VACIO = new Resultado(Map.of(), Set.of());

        List<PlanFefo.Asignacion> de(Long itemId) {
            return lotes.getOrDefault(itemId, List.of());
        }

        /** Unidades que tiene aseguradas cada ítem (la suma de sus lotes). */
        Map<Long, Integer> unidades() {
            Map<Long, Integer> unidades = new HashMap<>();
            lotes.forEach((itemId, deLotes) -> unidades.put(itemId,
                    deLotes.stream().mapToInt(PlanFefo.Asignacion::cantidad).sum()));
            return unidades;
        }
    }

    private PlanDeLotes() {
    }

    /**
     * @param demandasEnOrden ítems pendientes, en el orden de la fila
     * @param lotesPorProducto lotes que se pueden despachar de cada producto, en orden FEFO
     * @param elegidos        lotes elegidos a mano, por id de ítem (los que no están son automáticos)
     */
    static Resultado calcular(List<RepartoDeStock.Demanda> demandasEnOrden, Map<Long, List<Lote>> lotesPorProducto,
            Map<Long, List<LoteElegido>> elegidos) {
        Map<Long, Integer> queda = new HashMap<>(); // por id de lote
        Map<Long, Lote> porId = new HashMap<>();
        Map<Long, Integer> orden = new HashMap<>(); // lugar de cada lote en el orden FEFO de su producto
        Map<Long, Integer> totalPorProducto = new HashMap<>();
        lotesPorProducto.forEach((productoId, lotes) -> {
            for (int i = 0; i < lotes.size(); i++) {
                Lote lote = lotes.get(i);
                queda.put(lote.getId(), lote.getCantidadActual());
                porId.put(lote.getId(), lote);
                orden.put(lote.getId(), i);
                totalPorProducto.merge(productoId, lote.getCantidadActual(), Integer::sum);
            }
        });

        // 1. Cuántas unidades le tocan a cada ítem en la fila (como RepartoDeStock)
        Map<Long, Integer> toca = new HashMap<>();
        for (RepartoDeStock.Demanda demanda : demandasEnOrden) {
            int hay = totalPorProducto.getOrDefault(demanda.productoId(), 0);
            int tomar = Math.max(0, Math.min(demanda.cantidad(), hay));
            toca.put(demanda.itemId(), tomar);
            totalPorProducto.put(demanda.productoId(), hay - tomar);
        }

        // 2. Los elegidos a mano se quedan con sus lotes (en el orden de la fila, por si dos eligieron el mismo)
        Map<Long, List<PlanFefo.Asignacion>> plan = new LinkedHashMap<>();
        Set<Long> aMano = new HashSet<>();
        for (RepartoDeStock.Demanda demanda : demandasEnOrden) {
            List<LoteElegido> eleccion = elegidos.getOrDefault(demanda.itemId(), List.of());
            if (eleccion.isEmpty()) {
                continue;
            }
            List<PlanFefo.Asignacion> asignaciones = siSirve(eleccion, demanda, toca.get(demanda.itemId()), porId,
                    queda);
            if (asignaciones != null) {
                asignaciones.sort(Comparator.comparing(a -> orden.get(a.lote().getId())));
                asignaciones.forEach(a -> queda.merge(a.lote().getId(), -a.cantidad(), Integer::sum));
                plan.put(demanda.itemId(), List.copyOf(asignaciones));
                aMano.add(demanda.itemId());
            }
        }

        // 3. Los demás, en el orden de la fila, con lo que queda: primero el que vence antes
        for (RepartoDeStock.Demanda demanda : demandasEnOrden) {
            if (aMano.contains(demanda.itemId())) {
                continue;
            }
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
        return new Resultado(plan, aMano);
    }

    /** Lo elegido como asignaciones, o null si ya no sirve (no suma lo que le toca o no hay esas unidades). */
    private static List<PlanFefo.Asignacion> siSirve(List<LoteElegido> eleccion, RepartoDeStock.Demanda demanda,
            int toca, Map<Long, Lote> porId, Map<Long, Integer> queda) {
        int suma = eleccion.stream().mapToInt(LoteElegido::getCantidad).sum();
        if (toca == 0 || suma != toca) {
            return null;
        }
        List<PlanFefo.Asignacion> asignaciones = new ArrayList<>();
        for (LoteElegido elegido : eleccion) {
            Lote lote = porId.get(elegido.getLoteId());
            if (lote == null || !lote.getProducto().getId().equals(demanda.productoId())
                    || elegido.getCantidad() <= 0 || queda.get(lote.getId()) < elegido.getCantidad()) {
                return null; // vencido, sin esas unidades o de otro producto
            }
            asignaciones.add(new PlanFefo.Asignacion(lote, elegido.getCantidad()));
        }
        return asignaciones;
    }
}

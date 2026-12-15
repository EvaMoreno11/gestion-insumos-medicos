package com.evamoreno.inventario.stock;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cálculos de stock compartidos por productos, alertas y movimientos.
 * Stock disponible = suma de los lotes NO vencidos (lo vencido no se puede despachar).
 */
@Service
@Transactional(readOnly = true)
public class StockService {

    private final LoteRepository lotes;
    private final Clock clock;

    public StockService(LoteRepository lotes, Clock clock) {
        this.lotes = lotes;
        this.clock = clock;
    }

    public LocalDate hoy() {
        return LocalDate.now(clock);
    }

    /** Stock disponible por producto. Los productos sin lotes no aparecen en el mapa (= 0). */
    public Map<Long, Integer> disponiblePorProducto(Collection<Long> productoIds) {
        if (productoIds.isEmpty()) {
            return Map.of();
        }
        return lotes.stockDisponible(productoIds, hoy()).stream()
                .collect(Collectors.toMap(LoteRepository.StockProducto::getProductoId,
                        s -> s.getDisponible().intValue()));
    }

    public int disponible(Long productoId) {
        return disponiblePorProducto(List.of(productoId)).getOrDefault(productoId, 0);
    }

    /**
     * Cuántos lotes con unidades tiene guardados cada producto, contando los vencidos (igual ocupan lugar). Los
     * productos sin lotes con unidades no aparecen en el mapa (= 0).
     */
    public Map<Long, Integer> lotesGuardados(Collection<Long> productoIds) {
        if (productoIds.isEmpty()) {
            return Map.of();
        }
        return lotes.lotesConUnidades(productoIds).stream()
                .collect(Collectors.toMap(LoteRepository.LotesProducto::getProductoId,
                        s -> s.getLotes().intValue()));
    }

    /** Lotes que se pueden despachar (con unidades y sin vencer) de cada producto, en orden FEFO. */
    public Map<Long, List<Lote>> lotesDespachables(Collection<Long> productoIds) {
        if (productoIds.isEmpty()) {
            return Map.of();
        }
        return lotes.disponiblesParaSalida(productoIds, hoy()).stream().collect(
                Collectors.groupingBy(l -> l.getProducto().getId(), LinkedHashMap::new, Collectors.toList()));
    }

    /**
     * Igual, pero BLOQUEADOS hasta que termine la transacción (al despachar): así dos despachos al mismo tiempo no
     * usan las mismas unidades. Se bloquean siempre en el mismo orden de productos para no trabarse entre sí.
     */
    @Transactional
    public Map<Long, List<Lote>> lotesDespachablesBloqueados(Collection<Long> productoIds) {
        Map<Long, List<Lote>> porProducto = new LinkedHashMap<>();
        for (Long productoId : productoIds.stream().distinct().sorted().toList()) {
            porProducto.put(productoId, lotes.disponiblesParaSalidaBloqueados(productoId, hoy()));
        }
        return porProducto;
    }

    /** Lotes con unidades (vencidos incluidos), en orden FEFO. */
    /** Lote de la última compra del producto (para reutilizarlo al registrar otra entrada); null si no hay. */
    public Lote ultimoLoteComprado(Long productoId) {
        return lotes.ultimoComprado(productoId).orElse(null);
    }

    public List<Lote> lotesConStock(Long productoId) {
        return lotes.conStock(productoId);
    }
}

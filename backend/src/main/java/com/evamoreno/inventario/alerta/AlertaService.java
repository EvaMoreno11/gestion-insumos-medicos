package com.evamoreno.inventario.alerta;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.evamoreno.inventario.alerta.VentasPorProducto.Venta;
import com.evamoreno.inventario.producto.Producto;
import com.evamoreno.inventario.producto.ProductoRepository;
import com.evamoreno.inventario.producto.ProductoResumen;
import com.evamoreno.inventario.stock.LoteRepository;
import com.evamoreno.inventario.stock.StockComprometido;
import com.evamoreno.inventario.stock.StockService;

@Service
@Transactional(readOnly = true)
public class AlertaService {

    /** De cuánto tiempo atrás cuentan las ventas para ordenar Stock bajo. */
    private static final int MESES_DE_VENTAS = 3;

    private final ProductoRepository productos;
    private final LoteRepository lotes;
    private final StockService stock;
    private final StockComprometido comprometido;
    private final VentasPorProducto ventas;
    private final Clock clock;

    public AlertaService(ProductoRepository productos, LoteRepository lotes, StockService stock,
            StockComprometido comprometido, VentasPorProducto ventas, Clock clock) {
        this.productos = productos;
        this.lotes = lotes;
        this.stock = stock;
        this.comprometido = comprometido;
        this.ventas = ventas;
        this.clock = clock;
    }

    /**
     * Productos activos con stock disponible menor o igual al mínimo. Primero los que salieron en más pedidos en los
     * últimos 3 meses (si empatan, el de más unidades); al final los que no se vendieron, primero los agotados.
     */
    public List<ProductoStockBajo> stockBajo() {
        List<Long> ids = productos.idsConStockBajo(stock.hoy());
        Map<Long, Integer> disponibles = stock.disponiblePorProducto(ids);
        Map<Long, Integer> pedidos = comprometido.pedidoEnBorradores(ids);
        Instant desde = stock.hoy().minusMonths(MESES_DE_VENTAS).atStartOfDay(clock.getZone()).toInstant();
        Map<Long, Venta> vendidos = ventas.vendidoDesde(desde, ids);
        Function<ProductoResumen, Venta> venta = p -> vendidos.getOrDefault(p.id(), Venta.NINGUNA);
        return productos.findAllByIdIn(ids).stream()
                .map((Producto p) -> ProductoResumen.de(p, disponibles.getOrDefault(p.getId(), 0),
                        pedidos.getOrDefault(p.getId(), 0)))
                .sorted(Comparator.comparingLong((ProductoResumen p) -> venta.apply(p).pedidos()).reversed()
                        .thenComparing(Comparator.comparingLong(
                                (ProductoResumen p) -> venta.apply(p).unidades()).reversed())
                        .thenComparingInt(ProductoResumen::stockDisponible)
                        .thenComparing(ProductoResumen::nombre))
                .map(p -> new ProductoStockBajo(p, venta.apply(p).pedidos() > 0))
                .toList();
    }

    /** Lotes con unidades que vencen entre hoy y dentro de {@code dias} días. */
    public List<LoteAlerta> porVencer(int dias) {
        LocalDate hoy = stock.hoy();
        return lotes.porVencer(hoy, hoy.plusDays(dias)).stream().map(l -> LoteAlerta.de(l, hoy)).toList();
    }

    /** Lotes vencidos que todavía tienen unidades (hay que darlos de baja con un ajuste). */
    public List<LoteAlerta> vencidos() {
        LocalDate hoy = stock.hoy();
        return lotes.vencidos(hoy).stream().map(l -> LoteAlerta.de(l, hoy)).toList();
    }
}

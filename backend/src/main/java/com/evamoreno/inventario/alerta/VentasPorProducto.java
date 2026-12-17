package com.evamoreno.inventario.alerta;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;

/**
 * Cuánto se vendió de cada producto, para poner primero en Stock bajo lo que más se pide.
 *
 * <p>Es una interfaz definida aquí e implementada en el paquete de pedidos, igual que
 * {@link com.evamoreno.inventario.stock.StockComprometido}: las alertas no dependen del código de pedidos.</p>
 */
public interface VentasPorProducto {

    /**
     * @param pedidos  en cuántos pedidos despachados salió (un pedido y su saldo cuentan como uno)
     * @param unidades cuántas unidades salieron en total
     */
    record Venta(long pedidos, long unidades) {

        static final Venta NINGUNA = new Venta(0, 0);
    }

    /** Lo vendido desde ese momento. Los productos que no se vendieron no aparecen. */
    Map<Long, Venta> vendidoDesde(Instant desde, Collection<Long> productoIds);
}

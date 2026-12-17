package com.evamoreno.inventario.pedido;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.evamoreno.inventario.alerta.VentasPorProducto;

/** Informa a las alertas en cuántos pedidos despachados salió cada producto. */
@Component
class VentasDePedidos implements VentasPorProducto {

    private final PedidoRepository pedidos;

    VentasDePedidos(PedidoRepository pedidos) {
        this.pedidos = pedidos;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Venta> vendidoDesde(Instant desde, Collection<Long> productoIds) {
        if (productoIds.isEmpty()) {
            return Map.of();
        }
        return pedidos.vendidoDesde(desde, productoIds).stream()
                .collect(Collectors.toMap(PedidoRepository.VentaDeProducto::getProductoId,
                        v -> new Venta(v.getPedidos(), v.getUnidades())));
    }
}

package com.evamoreno.inventario.alerta;

import com.evamoreno.inventario.producto.ProductoResumen;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * Un producto con stock bajo: los mismos datos que en las demás listas y si se vendió hace poco.
 *
 * @param conVentas false si no salió en ningún pedido de los últimos meses: va al final, en su propio grupo
 */
public record ProductoStockBajo(@JsonUnwrapped ProductoResumen producto, boolean conVentas) {
}

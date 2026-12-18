package com.evamoreno.inventario.stock;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import com.evamoreno.inventario.producto.Producto;

/**
 * Una entrada registrada, con lo que hace falta saber para corregirla o eliminarla.
 *
 * @param cantidadMinima       unidades de esta entrada que ya salieron del lote: no se puede dejar en menos, y si es
 *                             mayor que 0 no se puede eliminar
 * @param otrasEntradasDelLote cuántas entradas más tiene ese lote (el vencimiento es de todo el lote)
 * @param unicoCosto           el costo del producto salió de esta entrada y no hay una compra anterior de donde
 *                             recuperarlo: al eliminarla, el producto se queda con ese costo
 */
public record EntradaDetalle(
        Long id,
        Instant fecha,
        Long productoId,
        String productoNombre,
        String productoPresentacion,
        String productoMarca,
        String unidadMedida,
        String numeroLote,
        LocalDate fechaVencimiento,
        int cantidad,
        BigDecimal costoUnitario,
        int cantidadMinima,
        int otrasEntradasDelLote,
        boolean unicoCosto) {

    static EntradaDetalle de(Movimiento entrada, int cantidadMinima, int otrasEntradasDelLote, boolean unicoCosto) {
        Lote lote = entrada.getLote();
        Producto p = lote.getProducto();
        return new EntradaDetalle(entrada.getId(), entrada.getFecha(), p.getId(), p.getNombre(), p.getPresentacion(),
                p.getMarca(), p.getUnidadMedida(), lote.getNumeroLote(), lote.getFechaVencimiento(),
                entrada.getCantidad(), entrada.getCostoUnitario(), cantidadMinima, otrasEntradasDelLote, unicoCosto);
    }
}

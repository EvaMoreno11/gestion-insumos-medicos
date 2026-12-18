package com.evamoreno.inventario.stock;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface MovimientoRepository extends JpaRepository<Movimiento, Long> {

    @EntityGraph(attributePaths = { "lote", "lote.producto" })
    @Query(value = "select m from Movimiento m where m.lote.producto.id = :productoId order by m.fecha desc, m.id desc",
            countQuery = "select count(m) from Movimiento m where m.lote.producto.id = :productoId")
    Page<Movimiento> historialDeProducto(Long productoId, Pageable pageable);

    /** Movimientos con su lote y su producto (para listarlos sin una consulta por fila). */
    @Query("select m from Movimiento m join fetch m.lote l join fetch l.producto where m.id in :ids")
    List<Movimiento> conLoteYProducto(Collection<Long> ids);

    /** Todo el historial de un lote, en el orden en que se registró. */
    List<Movimiento> findByLoteIdOrderById(Long loteId);

    /** El lote de un movimiento, sin cargarlos (para bloquear el lote antes de leer nada más). */
    @Query("select m.lote.id from Movimiento m where m.id = :id")
    Optional<Long> loteDe(Long id);

    /** Entradas con costo de un producto (con la carga inicial), de la más reciente a la más antigua. */
    @Query("""
            select m from Movimiento m
            where m.lote.producto.id = :productoId and m.tipo = com.evamoreno.inventario.stock.TipoMovimiento.ENTRADA
              and m.costoUnitario is not null
            order by m.id desc
            """)
    List<Movimiento> entradasConCosto(Long productoId);

    /** Salidas generadas al despachar esos ítems de pedido, con su lote (para la nota de pedido). */
    @EntityGraph(attributePaths = "lote")
    List<Movimiento> findByPedidoItemIdInOrderById(Collection<Long> pedidoItemIds);
}

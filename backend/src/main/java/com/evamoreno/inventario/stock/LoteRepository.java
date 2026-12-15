package com.evamoreno.inventario.stock;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import jakarta.persistence.LockModeType;

public interface LoteRepository extends JpaRepository<Lote, Long> {

    /** Resultado de sumar el stock disponible de un producto. */
    interface StockProducto {
        Long getProductoId();

        Long getDisponible();
    }

    /** Stock disponible (lotes NO vencidos) de varios productos en una sola consulta. */
    @Query("""
            select l.producto.id as productoId, sum(l.cantidadActual) as disponible
            from Lote l
            where l.producto.id in :productoIds
              and (l.fechaVencimiento is null or l.fechaVencimiento >= :hoy)
            group by l.producto.id
            """)
    List<StockProducto> stockDisponible(Collection<Long> productoIds, LocalDate hoy);

    /** Resultado de contar los lotes con unidades de un producto. */
    interface LotesProducto {
        Long getProductoId();

        Long getLotes();
    }

    /** Cuántos lotes con unidades (vencidos o no) tiene cada producto. */
    @Query("""
            select l.producto.id as productoId, count(l) as lotes
            from Lote l
            where l.producto.id in :productoIds and l.cantidadActual > 0
            group by l.producto.id
            """)
    List<LotesProducto> lotesConUnidades(Collection<Long> productoIds);

    /** Lotes con unidades de un producto, en orden FEFO (primero el que vence antes). */
    @Query("""
            select l from Lote l
            where l.producto.id = :productoId and l.cantidadActual > 0
            order by l.fechaVencimiento asc nulls last, l.fechaIngreso, l.id
            """)
    List<Lote> conStock(Long productoId);

    /** Lotes que se pueden despachar de varios productos, en orden FEFO (sin bloquear: para mostrarlos). */
    @Query("""
            select l from Lote l
            where l.producto.id in :productoIds and l.cantidadActual > 0
              and (l.fechaVencimiento is null or l.fechaVencimiento >= :hoy)
            order by l.fechaVencimiento asc nulls last, l.fechaIngreso, l.id
            """)
    List<Lote> disponiblesParaSalida(Collection<Long> productoIds, LocalDate hoy);

    /**
     * Lotes que se pueden despachar, en orden FEFO, BLOQUEADOS hasta que termine la transacción
     * (SELECT ... FOR UPDATE). Así dos salidas simultáneas no pueden usar las mismas unidades.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select l from Lote l
            where l.producto.id = :productoId and l.cantidadActual > 0
              and (l.fechaVencimiento is null or l.fechaVencimiento >= :hoy)
            order by l.fechaVencimiento asc nulls last, l.fechaIngreso, l.id
            """)
    List<Lote> disponiblesParaSalidaBloqueados(Long productoId, LocalDate hoy);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from Lote l where l.id = :id")
    Optional<Lote> buscarBloqueado(Long id);

    /** Todos los lotes con unidades, con su producto (para exportar el inventario). */
    @EntityGraph(attributePaths = { "producto", "producto.categoria" })
    List<Lote> findByCantidadActualGreaterThan(int cantidad);

    /** Lote de la última entrada (compra) del producto, aunque ya no le queden unidades. */
    @Query(value = """
            SELECT l.* FROM lote l JOIN movimiento m ON m.lote_id = l.id
            WHERE l.producto_id = :productoId AND m.tipo = 'ENTRADA'
            ORDER BY m.id DESC
            LIMIT 1
            """, nativeQuery = true)
    Optional<Lote> ultimoComprado(Long productoId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select l from Lote l
            where l.producto.id = :productoId
              and (l.numeroLote = :numeroLote or (:numeroLote is null and l.numeroLote is null))
            """)
    Optional<Lote> buscarPorNumeroBloqueado(Long productoId, String numeroLote);

    @EntityGraph(attributePaths = "producto")
    @Query("""
            select l from Lote l
            where l.cantidadActual > 0 and l.producto.activo = true
              and l.fechaVencimiento between :desde and :hasta
            order by l.fechaVencimiento, l.id
            """)
    List<Lote> porVencer(LocalDate desde, LocalDate hasta);

    @EntityGraph(attributePaths = "producto")
    @Query("""
            select l from Lote l
            where l.cantidadActual > 0 and l.producto.activo = true
              and l.fechaVencimiento < :hoy
            order by l.fechaVencimiento, l.id
            """)
    List<Lote> vencidos(LocalDate hoy);
}

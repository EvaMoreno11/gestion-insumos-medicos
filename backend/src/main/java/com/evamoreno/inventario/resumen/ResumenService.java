package com.evamoreno.inventario.resumen;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.evamoreno.inventario.common.RecursoNoEncontradoException;
import com.evamoreno.inventario.resumen.ResumenDto.ClienteInactivo;
import com.evamoreno.inventario.resumen.ResumenDto.ClienteTop;
import com.evamoreno.inventario.resumen.ResumenDto.Cobrado;
import com.evamoreno.inventario.resumen.ResumenDto.Compras;
import com.evamoreno.inventario.resumen.ResumenDto.Detalles;
import com.evamoreno.inventario.resumen.ResumenDto.Ganancia;
import com.evamoreno.inventario.resumen.ResumenDto.Inventario;
import com.evamoreno.inventario.resumen.ResumenDto.Mes;
import com.evamoreno.inventario.resumen.ResumenDto.Pendiente;
import com.evamoreno.inventario.resumen.ResumenDto.ProductoSinCosto;
import com.evamoreno.inventario.resumen.ResumenDto.ProductoSinMovimiento;
import com.evamoreno.inventario.resumen.ResumenDto.ProductoVendido;
import com.evamoreno.inventario.resumen.ResumenDto.Resumen;
import com.evamoreno.inventario.resumen.ResumenDto.ResumenCliente;
import com.evamoreno.inventario.resumen.ResumenDto.Ventas;
import com.evamoreno.inventario.stock.MovimientoService;

import jakarta.persistence.EntityManager;

/**
 * Resumen ejecutivo: ventas, ganancia y compras de un periodo, y detalles de clientes, productos e inventario.
 * Son consultas de solo lectura con SQL agregado (suman en la base de datos, no en memoria).
 */
@Service
@Transactional(readOnly = true)
public class ResumenService {

    static final int MESES_GRAFICO = 12;
    static final int DIAS_INACTIVO = 60;
    static final int DIAS_SIN_MOVIMIENTO = 90;
    /** Productos más vendidos: hasta cuántos se pueden ver por ventas y cuántos por ganancia. */
    private static final int MAXIMO_PRODUCTOS = 50;
    private static final int MAXIMO_LISTA = 20;
    /** Cuántos locales tiene el cliente "c" y el nombre de uno, para reconocerlo por su botica (ver botica()). */
    private static final String LOCALES = """
            (SELECT COUNT(*) FROM cliente_local l WHERE l.cliente_id = c.id) AS locales,
            (SELECT MIN(l.nombre) FROM cliente_local l WHERE l.cliente_id = c.id) AS nombre_local""";

    /**
     * Cada línea de los pedidos despachados en [inicio, fin), con lo vendido y lo que costó.
     * Una línea "sin costo" (escrita a mano, o con un lote de costo desconocido) no entra en la ganancia.
     */
    /** Líneas vendidas (pedidos despachados) entre :inicio y :fin, con su venta y costo. También la usan las medallas. */
    static final String LINEAS_VENDIDAS = """
            SELECT p.id AS pedido_id, p.cliente_id, i.producto_id, i.cantidad,
                   to_char(p.despachado_en AT TIME ZONE :zona, 'YYYY-MM') AS mes,
                   COALESCE(i.cantidad * i.precio_unitario, 0) AS venta,
                   (i.producto_id IS NULL OR EXISTS (
                        SELECT 1 FROM movimiento m
                        WHERE m.pedido_item_id = i.id AND m.costo_unitario IS NULL)) AS sin_costo,
                   COALESCE((SELECT SUM(CASE WHEN m.tipo = 'DEVOLUCION' THEN -1 ELSE 1 END
                                        * m.cantidad * m.costo_unitario)
                             FROM movimiento m
                             WHERE m.pedido_item_id = i.id AND m.tipo IN ('SALIDA', 'DEVOLUCION')), 0) AS costo
            FROM pedido p
            JOIN pedido_item i ON i.pedido_id = p.id
            WHERE p.estado = 'DESPACHADO' AND p.despachado_en >= :inicio AND p.despachado_en < :fin
            """;

    private final JdbcClient jdbc;
    private final EntityManager entityManager;
    private final Clock clock;
    private final MedallasClientes medallas;

    public ResumenService(JdbcClient jdbc, EntityManager entityManager, Clock clock, MedallasClientes medallas) {
        this.jdbc = jdbc;
        this.entityManager = entityManager;
        this.clock = clock;
        this.medallas = medallas;
    }

    // ================================================================== pantalla principal

    public Resumen resumen(Periodo.Tipo tipo, LocalDate desde, LocalDate hasta) {
        entityManager.flush(); // lo pendiente de la transacción también cuenta (las consultas van por JDBC)
        Periodo periodo = Periodo.de(tipo, desde, hasta, hoy());
        Totales actual = totales(periodo.desde(), periodo.hasta());
        Totales anterior = totales(periodo.anteriorDesde(), periodo.anteriorHasta());
        Ventas ventas = new Ventas(actual.ventas, actual.pedidos, anterior.ventas, anterior.pedidos,
                cobradoDeLoVendido(periodo.desde(), periodo.hasta()));
        Ganancia ganancia = new Ganancia(actual.ganancia(), actual.margen(), actual.ventasConCosto(),
                actual.costo, actual.ventasSinCosto, anterior.ganancia(), anterior.margen());
        Compras compras = compras(periodo.desde(), periodo.hasta(), compras(periodo.anteriorDesde(),
                periodo.anteriorHasta(), null).total());
        return new Resumen(periodo, ventas, ganancia, cobrado(periodo), compras,
                ventasPorMes(YearMonth.from(periodo.hasta())));
    }

    /** De los pedidos despachados entre esas fechas, lo que se ha cobrado hasta hoy. */
    private BigDecimal cobradoDeLoVendido(LocalDate desde, LocalDate hasta) {
        return jdbc.sql("""
                SELECT COALESCE(SUM(g.monto), 0) AS cobrado
                FROM pago g JOIN pedido p ON p.id = g.pedido_id
                WHERE p.estado = 'DESPACHADO' AND p.despachado_en >= :inicio AND p.despachado_en < :fin
                """)
                .param("inicio", inicioDelDia(desde))
                .param("fin", inicioDelDia(hasta.plusDays(1)))
                .query((rs, n) -> dinero(rs, "cobrado"))
                .single();
    }

    /** Pagos recibidos en el periodo y lo que se debe hoy. */
    private Cobrado cobrado(Periodo periodo) {
        BigDecimal anterior = jdbc.sql("SELECT COALESCE(SUM(monto), 0) AS total FROM pago WHERE fecha BETWEEN :desde AND :hasta")
                .param("desde", periodo.anteriorDesde()).param("hasta", periodo.anteriorHasta())
                .query((rs, n) -> dinero(rs, "total")).single();
        return jdbc.sql("""
                SELECT (SELECT COALESCE(SUM(monto), 0) FROM pago WHERE fecha BETWEEN :desde AND :hasta) AS total,
                       (SELECT COUNT(*) FROM pago WHERE fecha BETWEEN :desde AND :hasta) AS pagos,
                       COALESCE(SUM(d.saldo), 0) AS por_cobrar,
                       COALESCE(SUM(d.saldo) FILTER (WHERE d.plazo_dias IS NOT NULL
                           AND (d.despachado_en AT TIME ZONE :zona)::date + d.plazo_dias < :hoy), 0) AS vencido
                FROM (SELECT p.despachado_en, p.plazo_dias,
                             (SELECT COALESCE(SUM(i.cantidad * i.precio_unitario), 0) FROM pedido_item i
                              WHERE i.pedido_id = p.id)
                             - (SELECT COALESCE(SUM(g.monto), 0) FROM pago g WHERE g.pedido_id = p.id) AS saldo
                      FROM pedido p WHERE p.estado = 'DESPACHADO') d
                WHERE d.saldo > 0
                """)
                .param("desde", periodo.desde()).param("hasta", periodo.hasta())
                .param("zona", clock.getZone().getId()).param("hoy", hoy())
                .query((rs, n) -> new Cobrado(dinero(rs, "total"), rs.getLong("pagos"), anterior,
                        dinero(rs, "por_cobrar"), dinero(rs, "vencido")))
                .single();
    }

    /** Lo vendido y su costo entre dos fechas (inclusive). */
    private Totales totales(LocalDate desde, LocalDate hasta) {
        return consulta("""
                SELECT COALESCE(SUM(venta), 0) AS ventas,
                       COALESCE(SUM(venta) FILTER (WHERE sin_costo), 0) AS ventas_sin_costo,
                       COALESCE(SUM(costo) FILTER (WHERE NOT sin_costo), 0) AS costo,
                       COUNT(DISTINCT pedido_id) AS pedidos
                FROM (%s) lineas
                """.formatted(LINEAS_VENDIDAS), desde, hasta)
                .query((rs, n) -> new Totales(dinero(rs, "ventas"), dinero(rs, "ventas_sin_costo"),
                        dinero(rs, "costo"), rs.getLong("pedidos")))
                .single();
    }

    private Compras compras(LocalDate desde, LocalDate hasta, BigDecimal totalAnterior) {
        return consulta("""
                SELECT COALESCE(SUM(m.cantidad * m.costo_unitario), 0) AS total,
                       COUNT(*) AS entradas,
                       COUNT(*) FILTER (WHERE m.costo_unitario IS NULL) AS sin_costo
                FROM movimiento m
                WHERE m.tipo = 'ENTRADA' AND NOT m.inicial AND m.fecha >= :inicio AND m.fecha < :fin
                """, desde, hasta)
                .query((rs, n) -> new Compras(dinero(rs, "total"), rs.getLong("entradas"), rs.getLong("sin_costo"),
                        totalAnterior))
                .single();
    }

    /** Ventas y ganancia de los últimos 12 meses (hasta el mes indicado), incluidos los meses sin ventas. */
    private List<Mes> ventasPorMes(YearMonth ultimo) {
        YearMonth primero = ultimo.minusMonths(MESES_GRAFICO - 1L);
        Map<String, Mes> porMes = new HashMap<>();
        consulta("""
                SELECT mes,
                       COALESCE(SUM(venta), 0) AS ventas,
                       COALESCE(SUM(venta - costo) FILTER (WHERE NOT sin_costo), 0) AS ganancia
                FROM (%s) lineas
                GROUP BY mes
                """.formatted(LINEAS_VENDIDAS), primero.atDay(1), ultimo.atEndOfMonth())
                .query((rs, n) -> new Mes(rs.getString("mes"), dinero(rs, "ventas"), dinero(rs, "ganancia"), cero()))
                .list()
                .forEach(m -> porMes.put(m.mes(), m));
        Map<String, BigDecimal> cobradoPorMes = new HashMap<>();
        jdbc.sql("""
                SELECT to_char(fecha, 'YYYY-MM') AS mes, SUM(monto) AS cobrado
                FROM pago WHERE fecha BETWEEN :desde AND :hasta
                GROUP BY 1
                """)
                .param("desde", primero.atDay(1)).param("hasta", ultimo.atEndOfMonth())
                .query((rs, n) -> Map.entry(rs.getString("mes"), dinero(rs, "cobrado")))
                .list()
                .forEach(e -> cobradoPorMes.put(e.getKey(), e.getValue()));
        List<Mes> meses = new ArrayList<>();
        for (YearMonth mes = primero; !mes.isAfter(ultimo); mes = mes.plusMonths(1)) {
            String clave = mes.toString();
            Mes ventas = porMes.getOrDefault(clave, new Mes(clave, cero(), cero(), cero()));
            meses.add(new Mes(clave, ventas.ventas(), ventas.ganancia(), cobradoPorMes.getOrDefault(clave, cero())));
        }
        return meses;
    }

    // ================================================================== más detalles

    public Detalles detalles(Periodo.Tipo tipo, LocalDate desde, LocalDate hasta) {
        entityManager.flush();
        LocalDate hoy = hoy();
        Periodo periodo = Periodo.de(tipo, desde, hasta, hoy);
        return new Detalles(periodo, productosMasVendidos(periodo), mejoresClientes(periodo),
                clientesInactivos(hoy), DIAS_INACTIVO, inventario(hoy, periodo), sinMovimiento(hoy), DIAS_SIN_MOVIMIENTO,
                pendiente());
    }

    /**
     * Los productos vendidos en el periodo, del que más vendió al que menos, con su ganancia y margen. Se quedan los
     * que están entre los primeros por ventas o entre los primeros por ganancia: la pantalla los ordena de las dos
     * formas, y el que más deja puede vender poco.
     */
    private List<ProductoVendido> productosMasVendidos(Periodo periodo) {
        List<ProductoVendido> porVentas = consulta("""
                SELECT pr.id, pr.nombre, pr.presentacion, pr.marca,
                       SUM(lineas.cantidad) AS unidades, SUM(lineas.venta) AS ventas,
                       COALESCE(SUM(lineas.venta) FILTER (WHERE lineas.sin_costo), 0) AS ventas_sin_costo,
                       COALESCE(SUM(lineas.costo) FILTER (WHERE NOT lineas.sin_costo), 0) AS costo
                FROM (%s) lineas
                JOIN producto pr ON pr.id = lineas.producto_id
                GROUP BY pr.id, pr.nombre, pr.presentacion, pr.marca
                ORDER BY ventas DESC, unidades DESC, pr.id
                """.formatted(LINEAS_VENDIDAS), periodo.desde(), periodo.hasta())
                .query((rs, n) -> {
                    Totales t = new Totales(dinero(rs, "ventas"), dinero(rs, "ventas_sin_costo"),
                            dinero(rs, "costo"), 0);
                    return new ProductoVendido(rs.getLong("id"), rs.getString("nombre"),
                            rs.getString("presentacion"), rs.getString("marca"), rs.getLong("unidades"),
                            t.ventas(), t.ganancia(), t.margen());
                })
                .list();
        Set<Long> primeros = Stream.concat(
                porVentas.stream().limit(MAXIMO_PRODUCTOS),
                porVentas.stream().sorted(Comparator.comparing(ProductoVendido::ganancia).reversed())
                        .limit(MAXIMO_PRODUCTOS))
                .map(ProductoVendido::productoId)
                .collect(Collectors.toSet());
        return porVentas.stream().filter(p -> primeros.contains(p.productoId())).toList();
    }

    /**
     * Todos los clientes que compraron en el periodo, del que más compró al que menos, con su ganancia y margen
     * (la pantalla muestra los primeros y puede ordenarlos por ganancia).
     */
    private List<ClienteTop> mejoresClientes(Periodo periodo) {
        Map<Long, MedallasClientes.Clasificacion> clasificacion = medallas.calcular();
        return consulta("""
                SELECT c.id, c.nombre, %s,
                       COUNT(DISTINCT lineas.pedido_id) AS pedidos, SUM(lineas.venta) AS ventas,
                       COALESCE(SUM(lineas.venta) FILTER (WHERE NOT lineas.sin_costo), 0) AS ventas_con_costo,
                       COALESCE(SUM(lineas.costo) FILTER (WHERE NOT lineas.sin_costo), 0) AS costo
                FROM (%s) lineas
                JOIN cliente c ON c.id = lineas.cliente_id
                GROUP BY c.id, c.nombre
                ORDER BY ventas DESC, c.nombre
                """.formatted(LOCALES, LINEAS_VENDIDAS), periodo.desde(), periodo.hasta())
                .query((rs, n) -> {
                    Totales t = new Totales(dinero(rs, "ventas"),
                            dinero(rs, "ventas").subtract(dinero(rs, "ventas_con_costo")), dinero(rs, "costo"),
                            rs.getLong("pedidos"));
                    MedallasClientes.Clasificacion c = clasificacion.getOrDefault(rs.getLong("id"),
                            MedallasClientes.Clasificacion.SIN_COMPRAS);
                    return new ClienteTop(rs.getLong("id"), rs.getString("nombre"), botica(rs),
                            rs.getInt("locales"), t.pedidos(), t.ventas(), t.ganancia(), t.margen(), c.medalla(),
                            c.dormido());
                })
                .list();
    }

    /** Lo que compró un cliente en lo que va del año, con su ganancia, y su último pedido despachado. */
    public ResumenCliente deCliente(Long clienteId) {
        entityManager.flush();
        boolean existe = jdbc.sql("SELECT EXISTS (SELECT 1 FROM cliente WHERE id = :id)").param("id", clienteId)
                .query(Boolean.class).single();
        if (!existe) {
            throw new RecursoNoEncontradoException("No existe el cliente con id " + clienteId);
        }
        Periodo periodo = Periodo.de(Periodo.Tipo.ANIO, null, null, hoy());
        Totales t = consulta("""
                SELECT COALESCE(SUM(venta), 0) AS ventas,
                       COALESCE(SUM(venta) FILTER (WHERE sin_costo), 0) AS ventas_sin_costo,
                       COALESCE(SUM(costo) FILTER (WHERE NOT sin_costo), 0) AS costo,
                       COUNT(DISTINCT pedido_id) AS pedidos
                FROM (%s) lineas
                WHERE lineas.cliente_id = :cliente
                """.formatted(LINEAS_VENDIDAS), periodo.desde(), periodo.hasta())
                .param("cliente", clienteId)
                .query((rs, n) -> new Totales(dinero(rs, "ventas"), dinero(rs, "ventas_sin_costo"),
                        dinero(rs, "costo"), rs.getLong("pedidos")))
                .single();
        List<LocalDate> ultimo = jdbc.sql("""
                SELECT MAX(despachado_en) AS ultimo FROM pedido WHERE cliente_id = :cliente AND estado = 'DESPACHADO'
                """)
                .param("cliente", clienteId)
                .query((rs, n) -> fecha(rs, "ultimo")) // null si nunca compró
                .list();
        return new ResumenCliente(periodo.desde(), periodo.hasta(), t.ventas(), t.pedidos(), t.ganancia(),
                t.margen(), t.ventasSinCosto(), ultimo.isEmpty() ? null : ultimo.getFirst());
    }

    /** Clientes activos que ya compraron, cuyo último despacho fue hace más de 60 días y no tienen pedidos nuevos. */
    private List<ClienteInactivo> clientesInactivos(LocalDate hoy) {
        OffsetDateTime limite = inicioDelDia(hoy.minusDays(DIAS_INACTIVO));
        return jdbc.sql("""
                SELECT c.id, c.nombre, %s, MAX(p.despachado_en) AS ultimo,
                       SUM(COALESCE(i.cantidad * i.precio_unitario, 0)) AS total
                FROM cliente c
                JOIN pedido p ON p.cliente_id = c.id AND p.estado = 'DESPACHADO'
                JOIN pedido_item i ON i.pedido_id = p.id
                WHERE c.activo
                  AND NOT EXISTS (SELECT 1 FROM pedido b
                                  WHERE b.cliente_id = c.id AND b.estado = 'BORRADOR' AND b.creado_en >= :limite)
                GROUP BY c.id, c.nombre
                HAVING MAX(p.despachado_en) < :limite
                ORDER BY total DESC
                LIMIT %d
                """.formatted(LOCALES, MAXIMO_LISTA))
                .param("limite", limite)
                .query((rs, n) -> {
                    LocalDate ultimo = fecha(rs, "ultimo");
                    return new ClienteInactivo(rs.getLong("id"), rs.getString("nombre"), botica(rs),
                            rs.getInt("locales"), ultimo, ChronoUnit.DAYS.between(ultimo, hoy), dinero(rs, "total"));
                })
                .list();
    }

    private Inventario inventario(LocalDate hoy, Periodo periodo) {
        BigDecimal dadoDeBaja = consulta("""
                SELECT COALESCE(SUM(-m.cantidad * m.costo_unitario), 0) AS valor
                FROM movimiento m
                WHERE m.tipo = 'AJUSTE' AND m.nota = :nota AND m.fecha >= :inicio AND m.fecha < :fin
                """, periodo.desde(), periodo.hasta())
                .param("nota", MovimientoService.NOTA_BAJA_POR_VENCIDO)
                .query((rs, n) -> dinero(rs, "valor"))
                .single();
        List<ProductoSinCosto> sinCosto = jdbc.sql("""
                SELECT p.id, p.nombre, p.presentacion, p.marca,
                       array_agg(l.numero_lote ORDER BY l.fecha_vencimiento NULLS LAST, l.id) AS lotes
                FROM lote l JOIN producto p ON p.id = l.producto_id
                WHERE l.cantidad_actual > 0 AND p.activo AND l.costo_promedio IS NULL
                  AND (l.fecha_vencimiento IS NULL OR l.fecha_vencimiento >= :hoy)
                GROUP BY p.id
                ORDER BY p.nombre, p.id
                """)
                .param("hoy", hoy)
                .query((rs, n) -> new ProductoSinCosto(rs.getLong("id"), rs.getString("nombre"),
                        rs.getString("presentacion"), rs.getString("marca"),
                        Arrays.asList((String[]) rs.getArray("lotes").getArray())))
                .list();
        return jdbc.sql("""
                SELECT COALESCE(SUM(l.cantidad_actual * l.costo_promedio) FILTER (WHERE l.vigente), 0) AS valor,
                       COALESCE(SUM(l.cantidad_actual) FILTER (WHERE l.vigente), 0) AS unidades,
                       COUNT(DISTINCT l.producto_id) FILTER (WHERE l.vigente AND l.costo_promedio IS NULL)
                           AS productos_sin_costo,
                       COALESCE(SUM(l.cantidad_actual * l.costo_promedio) FILTER (WHERE NOT l.vigente), 0)
                           AS valor_vencido,
                       COUNT(*) FILTER (WHERE NOT l.vigente) AS lotes_vencidos
                FROM (SELECT l.*, (l.fecha_vencimiento IS NULL OR l.fecha_vencimiento >= :hoy) AS vigente
                      FROM lote l JOIN producto p ON p.id = l.producto_id
                      WHERE l.cantidad_actual > 0 AND p.activo) l
                """)
                .param("hoy", hoy)
                .query((rs, n) -> new Inventario(dinero(rs, "valor"), rs.getLong("unidades"),
                        rs.getLong("productos_sin_costo"), dinero(rs, "valor_vencido"), rs.getLong("lotes_vencidos"),
                        dadoDeBaja, sinCosto))
                .single();
    }

    /** Productos con stock desde hace más de 90 días que no se venden hace 90 días (o nunca). */
    private List<ProductoSinMovimiento> sinMovimiento(LocalDate hoy) {
        OffsetDateTime limite = inicioDelDia(hoy.minusDays(DIAS_SIN_MOVIMIENTO));
        return jdbc.sql("""
                SELECT p.id, p.nombre, p.presentacion, p.marca, s.stock, s.valor, s.ultima_salida
                FROM producto p
                JOIN LATERAL (
                    SELECT SUM(l.cantidad_actual) AS stock,
                           SUM(l.cantidad_actual * l.costo_promedio) AS valor,
                           MIN(l.fecha_ingreso) AS primer_ingreso,
                           (SELECT MAX(m.fecha) FROM movimiento m JOIN lote l2 ON l2.id = m.lote_id
                            WHERE l2.producto_id = p.id AND m.tipo = 'SALIDA') AS ultima_salida
                    FROM lote l
                    WHERE l.producto_id = p.id AND l.cantidad_actual > 0
                ) s ON s.stock > 0
                WHERE p.activo
                  AND s.primer_ingreso < :limite
                  AND (s.ultima_salida IS NULL OR s.ultima_salida < :limite)
                ORDER BY s.valor DESC NULLS LAST, s.stock DESC
                LIMIT %d
                """.formatted(MAXIMO_LISTA))
                .param("limite", limite)
                .query((rs, n) -> new ProductoSinMovimiento(rs.getLong("id"), rs.getString("nombre"),
                        rs.getString("presentacion"), rs.getString("marca"), rs.getLong("stock"),
                        rs.getBigDecimal("valor") == null ? null : dinero(rs, "valor"), fecha(rs, "ultima_salida")))
                .list();
    }

    private Pendiente pendiente() {
        return jdbc.sql("""
                SELECT COALESCE(SUM(i.cantidad * i.precio_unitario), 0) AS total,
                       COUNT(DISTINCT p.id) AS pedidos,
                       COUNT(DISTINCT p.id) FILTER (WHERE p.origen_id IS NOT NULL) AS saldos
                FROM pedido p
                LEFT JOIN pedido_item i ON i.pedido_id = p.id
                WHERE p.estado = 'BORRADOR'
                """)
                .query((rs, n) -> new Pendiente(dinero(rs, "total"), rs.getLong("pedidos"), rs.getLong("saldos")))
                .single();
    }

    // ================================================================== utilidades

    /** Consulta con :zona, :inicio y :fin para un rango de fechas (inclusive) en la zona horaria del negocio. */
    private JdbcClient.StatementSpec consulta(String sql, LocalDate desde, LocalDate hasta) {
        return jdbc.sql(sql)
                .param("zona", clock.getZone().getId())
                .param("inicio", inicioDelDia(desde))
                .param("fin", inicioDelDia(hasta.plusDays(1)));
    }

    private OffsetDateTime inicioDelDia(LocalDate dia) {
        return dia.atStartOfDay(clock.getZone()).toInstant().atOffset(ZoneOffset.UTC);
    }

    private LocalDate fecha(ResultSet rs, String columna) throws SQLException {
        OffsetDateTime valor = rs.getObject(columna, OffsetDateTime.class);
        return valor == null ? null : valor.atZoneSameInstant(clock.getZone()).toLocalDate();
    }

    private LocalDate hoy() {
        return LocalDate.now(clock);
    }

    private static String botica(ResultSet rs) throws SQLException {
        return ResumenDto.botica(rs.getString("nombre"), rs.getInt("locales"), rs.getString("nombre_local"));
    }

    private static BigDecimal dinero(ResultSet rs, String columna) throws SQLException {
        BigDecimal valor = rs.getBigDecimal(columna);
        return (valor == null ? BigDecimal.ZERO : valor).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal cero() {
        return BigDecimal.ZERO.setScale(2);
    }

    /** Lo vendido en un periodo. */
    private record Totales(BigDecimal ventas, BigDecimal ventasSinCosto, BigDecimal costo, long pedidos) {

        BigDecimal ventasConCosto() {
            return ventas.subtract(ventasSinCosto);
        }

        BigDecimal ganancia() {
            return ventasConCosto().subtract(costo);
        }

        /** % de ganancia sobre las ventas con costo, con 1 decimal; null si no las hay. */
        BigDecimal margen() {
            return ventasConCosto().signum() == 0 ? null
                    : ganancia().multiply(BigDecimal.valueOf(100)).divide(ventasConCosto(), 1, RoundingMode.HALF_UP);
        }
    }
}

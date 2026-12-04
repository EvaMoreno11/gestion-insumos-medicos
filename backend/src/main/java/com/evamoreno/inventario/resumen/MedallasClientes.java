package com.evamoreno.inventario.resumen;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;

/**
 * Medallas de los clientes según lo que dejaron (la ganancia, como en el resumen) en los últimos 12 meses, con
 * proporciones fijas entre los que compraron en ese tiempo: 🥇 oro el 20 % que más dejó, 🥈 plata el 30 % siguiente
 * y 🥉 bronce el resto. Además, "dormido" (💤) si su último pedido despachado fue hace más de 60 días; se suma a su
 * medalla. Se calcula en el momento, así que se actualiza sola cada día.
 */
@Service
@Transactional(readOnly = true)
public class MedallasClientes {

    public static final int DIAS_DORMIDO = ResumenService.DIAS_INACTIVO;
    private static final double PROPORCION_ORO = 0.20;
    private static final double PROPORCION_ORO_Y_PLATA = 0.50;

    public enum Medalla {
        ORO, PLATA, BRONCE
    }

    /**
     * @param medalla        null si no compró en los últimos 12 meses
     * @param puesto         1 = el que más dejó; los que no compraron en el año van al final
     * @param diasSinComprar días desde su último pedido despachado; null si nunca compró
     */
    public record Clasificacion(Medalla medalla, int puesto, boolean dormido, Integer diasSinComprar) {

        public static final Clasificacion SIN_COMPRAS = new Clasificacion(null, Integer.MAX_VALUE, false, null);
    }

    private record Fila(long clienteId, BigDecimal ganancia, BigDecimal ventas, OffsetDateTime ultimo) {
    }

    private final JdbcClient jdbc;
    private final EntityManager entityManager;
    private final Clock clock;

    public MedallasClientes(JdbcClient jdbc, EntityManager entityManager, Clock clock) {
        this.jdbc = jdbc;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    /** La clasificación de cada cliente que alguna vez compró (los que no están, nunca compraron). */
    public Map<Long, Clasificacion> calcular() {
        entityManager.flush(); // lo pendiente de la transacción también cuenta (la consulta va por JDBC)
        LocalDate hoy = LocalDate.now(clock);
        List<Fila> filas = jdbc.sql("""
                WITH lineas AS (%s),
                ganancias AS (
                    SELECT cliente_id, SUM(venta) AS ventas,
                           COALESCE(SUM(venta) FILTER (WHERE NOT sin_costo), 0)
                             - COALESCE(SUM(costo) FILTER (WHERE NOT sin_costo), 0) AS ganancia
                    FROM lineas GROUP BY cliente_id
                ),
                ultimos AS (
                    SELECT cliente_id, MAX(despachado_en) AS ultimo FROM pedido
                    WHERE estado = 'DESPACHADO' GROUP BY cliente_id
                )
                SELECT u.cliente_id, g.ganancia, g.ventas, u.ultimo
                FROM ultimos u LEFT JOIN ganancias g ON g.cliente_id = u.cliente_id
                """.formatted(ResumenService.LINEAS_VENDIDAS))
                .param("zona", clock.getZone().getId())
                .param("inicio", inicioDelDia(hoy.minusMonths(12).plusDays(1)))
                .param("fin", inicioDelDia(hoy.plusDays(1)))
                .query((rs, n) -> new Fila(rs.getLong("cliente_id"), rs.getBigDecimal("ganancia"),
                        rs.getBigDecimal("ventas"), rs.getObject("ultimo", OffsetDateTime.class)))
                .list();

        // Los que compraron en los últimos 12 meses, del que más dejó al que menos
        List<Fila> conCompras = new ArrayList<>(filas.stream().filter(f -> f.ventas() != null).toList());
        conCompras.sort(Comparator.comparing(Fila::ganancia).reversed()
                .thenComparing(Comparator.comparing(Fila::ventas).reversed())
                .thenComparingLong(Fila::clienteId));
        int total = conCompras.size();
        int oro = (int) Math.ceil(total * PROPORCION_ORO);
        int oroYPlata = (int) Math.ceil(total * PROPORCION_ORO_Y_PLATA);
        Map<Long, Integer> puestos = new HashMap<>();
        for (int i = 0; i < total; i++) {
            puestos.put(conCompras.get(i).clienteId(), i + 1);
        }

        Map<Long, Clasificacion> resultado = new HashMap<>();
        for (Fila f : filas) {
            int dias = (int) ChronoUnit.DAYS.between(f.ultimo().atZoneSameInstant(clock.getZone()).toLocalDate(), hoy);
            Integer puesto = puestos.get(f.clienteId());
            Medalla medalla = puesto == null ? null
                    : puesto <= oro ? Medalla.ORO : puesto <= oroYPlata ? Medalla.PLATA : Medalla.BRONCE;
            resultado.put(f.clienteId(), new Clasificacion(medalla, puesto == null ? Integer.MAX_VALUE : puesto,
                    dias > DIAS_DORMIDO, dias));
        }
        return resultado;
    }

    /** La de un cliente (sin compras si nunca compró). */
    public Clasificacion de(Long clienteId) {
        return calcular().getOrDefault(clienteId, Clasificacion.SIN_COMPRAS);
    }

    private OffsetDateTime inicioDelDia(LocalDate dia) {
        return dia.atStartOfDay(clock.getZone()).toInstant().atOffset(ZoneOffset.UTC);
    }
}

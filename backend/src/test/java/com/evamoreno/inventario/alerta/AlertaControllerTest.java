package com.evamoreno.inventario.alerta;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import com.evamoreno.inventario.IntegracionTest;
import com.jayway.jsonpath.JsonPath;

import jakarta.persistence.EntityManager;

/** "Hoy" es el 15/06/2026 (reloj fijo de los tests). Los vencimientos se guardan como fin de mes. */
class AlertaControllerTest extends IntegracionTest {

    @Autowired
    private Clock clock;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private LocalDate hoy;

    private int clientes;

    @BeforeEach
    void fijarHoy() {
        hoy = LocalDate.now(clock);
    }

    private Long producto(String nombre, int stockMinimo) throws Exception {
        return crear("/api/productos", """
                {"nombre": "%s", "marca": "Marca A", "categoriaId": %d, "presentacion": "Caja x 100",
                 "unidadMedida": "Caja", "stockMinimo": %d}""".formatted(nombre, idCategoria("Otros"), stockMinimo));
    }

    private void entrada(Long productoId, String lote, LocalDate vence, int cantidad) throws Exception {
        mockMvc.perform(post("/api/movimientos/entrada").contentType(MediaType.APPLICATION_JSON).content("""
                {"productoId": %d, "numeroLote": "%s", "fechaVencimiento": %s, "cantidad": %d, "costo": 5}"""
                .formatted(productoId, lote, vence == null ? "null" : "\"" + vence + "\"", cantidad)))
                .andExpect(status().isCreated());
    }

    private ResultActions postJson(String url, String json) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    /** Un pedido pendiente de un cliente nuevo con ese producto. */
    private Long pedido(Long productoId, int cantidad) throws Exception {
        Long cliente = crear("/api/clientes", """
                {"nombre": "Botica Demo %d", "porcentaje": 10}""".formatted(++clientes));
        Long pedido = crear("/api/pedidos", """
                {"clienteId": %d}""".formatted(cliente));
        postJson("/api/pedidos/" + pedido + "/items", """
                {"productoId": %d, "cantidad": %d}""".formatted(productoId, cantidad)).andExpect(status().isOk());
        return pedido;
    }

    private Long despachar(Long pedido) throws Exception {
        postJson("/api/pedidos/" + pedido + "/despachar", "").andExpect(jsonPath("$.estado").value("DESPACHADO"));
        return pedido;
    }

    /** Mueve la fecha de despacho a las 00:00 de Lima de ese día. */
    private void despachadoEl(Long pedido, String dia) {
        entityManager.flush();
        jdbc.update("UPDATE pedido SET despachado_en = ? WHERE id = ?",
                Timestamp.from(LocalDate.parse(dia).atStartOfDay(clock.getZone()).toInstant()), pedido);
        entityManager.clear(); // que el pedido se vuelva a leer con la fecha nueva
    }

    @Test
    void sinVentasElStockBajoVaPrimeroLosAgotados() throws Exception {
        Long normal = producto("Producto normal", 5);
        Long bajo = producto("Producto bajo", 5);
        producto("Producto nunca ingresado", 1);
        Long soloVencido = producto("Producto solo vencido", 2);
        // Sin stock mínimo no avisan, ni agotados ni con poco stock
        producto("Producto sin mínimo agotado", 0);
        Long sinMinimo = producto("Producto sin mínimo con poco", 0);

        entrada(normal, "N1", null, 10);
        entrada(bajo, "B1", hoy.plusMonths(3), 3);
        entrada(soloVencido, "V1", hoy.minusMonths(1), 10); // vencido no cuenta: queda agotado
        entrada(sinMinimo, "S1", null, 1);

        mockMvc.perform(get("/api/alertas/stock-bajo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].nombre", contains(
                        "Producto nunca ingresado", "Producto solo vencido", "Producto bajo")))
                .andExpect(jsonPath("$[0].estadoStock").value("AGOTADO"))
                .andExpect(jsonPath("$[2].estadoStock").value("BAJO"))
                .andExpect(jsonPath("$[2].stockDisponible").value(3))
                .andExpect(jsonPath("$[*].conVentas", contains(false, false, false)));
    }

    @Test
    void stockBajoPrimeroLosQueSalieronEnMasPedidos() throws Exception {
        Long agotadoSinVentas = producto("Agotado sin ventas", 1);
        Long unPedidoGrande = producto("Un pedido grande", 50);
        Long dosPedidos = producto("Dos pedidos", 50);
        Long dosPedidosMasUnidades = producto("Dos pedidos con más unidades", 50);
        for (Long p : List.of(unPedidoGrande, dosPedidos, dosPedidosMasUnidades)) {
            entrada(p, "L" + p, null, 40);
        }
        despachar(pedido(unPedidoGrande, 30));
        despachar(pedido(dosPedidos, 1));
        despachar(pedido(dosPedidos, 1));
        despachar(pedido(dosPedidosMasUnidades, 2));
        despachar(pedido(dosPedidosMasUnidades, 1));

        mockMvc.perform(get("/api/alertas/stock-bajo"))
                .andExpect(jsonPath("$[*].id", contains(Stream.of(
                        dosPedidosMasUnidades, dosPedidos, unPedidoGrande, agotadoSinVentas)
                        .map(Long::intValue).toArray())))
                .andExpect(jsonPath("$[*].conVentas", contains(true, true, true, false)));
    }

    @Test
    void soloCuentanLosPedidosDespachadosDeLosUltimosTresMeses() throws Exception {
        Long enElLimite = producto("En el límite", 50);
        Long viejo = producto("Viejo", 50);
        Long pendiente = producto("Pendiente", 50);
        Long anulado = producto("Anulado", 50);
        Long devuelto = producto("Devuelto", 50);
        for (Long p : List.of(enElLimite, viejo, pendiente, anulado, devuelto)) {
            entrada(p, "L" + p, null, 10);
        }
        despachadoEl(despachar(pedido(enElLimite, 1)), "2026-03-15"); // justo 3 meses antes de hoy
        despachadoEl(despachar(pedido(viejo, 1)), "2026-03-14");
        pedido(pendiente, 1);
        postJson("/api/pedidos/" + pedido(anulado, 1) + "/anular", "").andExpect(status().isOk());
        // Se devolvió todo al corregir: el ítem queda con cantidad 0
        Long corregido = despachar(pedido(devuelto, 1));
        Integer item = JsonPath.read(mockMvc.perform(get("/api/pedidos/{id}", corregido)).andReturn()
                .getResponse().getContentAsString(), "$.items[0].id");
        postJson("/api/pedidos/" + corregido + "/correcciones", """
                {"cambios": [{"itemId": %d, "cantidad": 0}],
                 "nuevos": [{"productoId": %d, "cantidad": 1}]}""".formatted(item, enElLimite))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/alertas/stock-bajo"))
                .andExpect(jsonPath("$[?(@.conVentas == true)].nombre", contains("En el límite")))
                .andExpect(jsonPath("$[?(@.conVentas == false)].nombre",
                        containsInAnyOrder("Viejo", "Pendiente", "Anulado", "Devuelto")));
    }

    @Test
    void unPedidoYSuSaldoCuentanComoUnSoloPedido() throws Exception {
        Long conSaldo = producto("Con saldo", 50);
        Long dosPedidos = producto("Dos pedidos", 50);
        entrada(conSaldo, "S1", null, 10);
        entrada(dosPedidos, "D1", null, 10);
        // Se piden 30 y hay 10: salen 10 y los otros 20 salen después, con el saldo
        Long saldo = ((Number) JsonPath.read(postJson("/api/pedidos/" + pedido(conSaldo, 30) + "/despachar", """
                {"entregarLoDisponible": true}""").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.grupo.pedidos[1].id")).longValue();
        entrada(conSaldo, "S2", null, 20);
        despachar(saldo);
        despachar(pedido(dosPedidos, 1));
        despachar(pedido(dosPedidos, 1));

        mockMvc.perform(get("/api/alertas/stock-bajo"))
                .andExpect(jsonPath("$[*].nombre", contains("Dos pedidos", "Con saldo")));
    }

    @Test
    void porVencerSoloIncluyeLotesDentroDeLaVentana() throws Exception {
        Long p = producto("Gasa", 0);
        entrada(p, "ESTE-MES", hoy, 1);                    // vence 30/06: faltan 15 días
        entrada(p, "PROXIMO-MES", hoy.plusMonths(1), 2);   // vence 31/07: faltan 46 días
        entrada(p, "EN-6-MESES", hoy.plusMonths(6), 3);
        entrada(p, "VENCIDO", hoy.minusMonths(1), 4);      // venció el 31/05

        mockMvc.perform(get("/api/alertas/por-vencer").param("dias", "30"))
                .andExpect(jsonPath("$[*].numeroLote", contains("ESTE-MES")))
                .andExpect(jsonPath("$[0].fechaVencimiento").value("2026-06-30"))
                .andExpect(jsonPath("$[0].diasParaVencer").value(15))
                .andExpect(jsonPath("$[0].productoNombre").value("Gasa"));

        mockMvc.perform(get("/api/alertas/por-vencer").param("dias", "60"))
                .andExpect(jsonPath("$[*].numeroLote", contains("ESTE-MES", "PROXIMO-MES")));

        mockMvc.perform(get("/api/alertas/vencidos"))
                .andExpect(jsonPath("$[*].numeroLote", contains("VENCIDO")))
                .andExpect(jsonPath("$[0].diasParaVencer").value(-15));
    }

    @Test
    void validaLaVentanaDeDias() throws Exception {
        mockMvc.perform(get("/api/alertas/por-vencer").param("dias", "0"))
                .andExpect(status().isBadRequest());
    }
}

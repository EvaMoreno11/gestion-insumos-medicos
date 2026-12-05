package com.evamoreno.inventario.pedido;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.evamoreno.inventario.IntegracionTest;
import com.jayway.jsonpath.JsonPath;

/**
 * "Unir lo que hay a la nota": cuando llega el stock que faltaba, lo de un saldo pasa a su nota original (como una
 * corrección) en vez de salir en una nota aparte. "Hoy" es el 15/06/2026 (reloj fijo de los tests).
 */
class UnirSaldoTest extends IntegracionTest {

    private static final String URL = "/api/pedidos";
    private static final LocalDate HOY = LocalDate.of(2026, 6, 15);

    private ResultActions postJson(String url, String json) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private Long producto(String nombre, String costo) throws Exception {
        return crear("/api/productos", """
                {"nombre": "%s", "marca": "Marca A", "categoriaId": %d, "presentacion": "Caja x 100",
                 "unidadMedida": "Caja", "costo": %s}""".formatted(nombre, idCategoria("Otros"), costo));
    }

    private void entrada(Long productoId, String costo, String lote, LocalDate vence, int cantidad) throws Exception {
        postJson("/api/movimientos/entrada", """
                {"productoId": %d, "numeroLote": "%s", "fechaVencimiento": "%s", "cantidad": %d, "costo": %s}"""
                .formatted(productoId, lote, vence, cantidad, costo)).andExpect(status().isCreated());
    }

    private Long pedido(String cliente) throws Exception {
        Long clienteId = crear("/api/clientes", """
                {"nombre": "%s", "porcentaje": 10, "locales": [{"direccion": "Av. Los Olivos 123"}]}"""
                .formatted(cliente));
        return crear(URL, """
                {"clienteId": %d}""".formatted(clienteId));
    }

    private void agregar(Long pedidoId, Long productoId, int cantidad) throws Exception {
        postJson(URL + "/" + pedidoId + "/items", """
                {"productoId": %d, "cantidad": %d}""".formatted(productoId, cantidad)).andExpect(status().isOk());
    }

    private Long saldoDe(Long pedidoId) throws Exception {
        String json = mockMvc.perform(get(URL + "/{id}", pedidoId)).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.grupo.pedidos[1].id")).longValue();
    }

    @Test
    void loQueLlegaDelSaldoPasaASuNotaYLoQueFaltaSigueEnElSaldo() throws Exception {
        mockMvc.perform(put(URL + "/numeracion").contentType(MediaType.APPLICATION_JSON).content("""
                {"siguiente": 120}""")).andExpect(status().isOk());
        Long guantes = producto("Guantes talla M", "20");   // precio 22.00
        Long jeringas = producto("Jeringa 5 ml", "10");     // precio 11.00
        Long gasa = producto("Gasa estéril", "5");          // precio 5.50
        entrada(guantes, "20", "G-VIEJO", HOY.plusMonths(6), 14);
        entrada(jeringas, "10", "J1", HOY.plusMonths(12), 30);

        // Se despacha lo que hay para alistar: 14 guantes y 30 jeringas; quedan 36 guantes y 20 gasas en el saldo
        Long nota = pedido("Botica El Sol");
        agregar(nota, guantes, 50);
        agregar(nota, jeringas, 30);
        agregar(nota, gasa, 20);
        postJson(URL + "/" + nota + "/despachar", """
                {"entregarLoDisponible": true}""").andExpect(jsonPath("$.numero").value("0001-000120"));
        Long saldo = saldoDe(nota);

        // Sin stock nuevo no hay nada que unir
        mockMvc.perform(post(URL + "/{id}/unir", saldo))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("no hay stock")));

        // Llegan los guantes (otro lote); las gasas todavía no
        entrada(guantes, "20", "G-NUEVO", HOY.plusMonths(18), 50);
        mockMvc.perform(post(URL + "/{id}/unir", saldo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(nota))
                .andExpect(jsonPath("$.numero").value("0001-000120"))           // la nota conserva su número
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].descripcion").value("Guantes talla M"))
                .andExpect(jsonPath("$.items[0].cantidad").value(50))
                .andExpect(jsonPath("$.items[0].lotes", hasSize(2)))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("G-VIEJO"))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(14))
                .andExpect(jsonPath("$.items[0].lotes[1].numeroLote").value("G-NUEVO"))
                .andExpect(jsonPath("$.items[0].lotes[1].cantidad").value(36))
                .andExpect(jsonPath("$.total").value(1430.00))                  // 50 × 22 + 30 × 11
                .andExpect(jsonPath("$.correcciones[0].motivo").value("Se unió el saldo"))
                .andExpect(jsonPath("$.correcciones[0].detalle[0]")
                        .value("Guantes talla M: 14 → 50 (se entregan 36 más)"))
                .andExpect(jsonPath("$.correcciones[0].totalAnterior").value(638.00))
                .andExpect(jsonPath("$.correcciones[0].totalNuevo").value(1430.00))
                .andExpect(jsonPath("$.grupo.pendiente").value(110.00));          // 20 gasas × 5.50
        mockMvc.perform(get("/api/productos/{id}", guantes)).andExpect(jsonPath("$.stockDisponible").value(14));

        // Las gasas siguen en el saldo
        mockMvc.perform(get(URL + "/{id}", saldo))
                .andExpect(jsonPath("$.estado").value("BORRADOR"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].descripcion").value("Gasa estéril"))
                .andExpect(jsonPath("$.items[0].cantidad").value(20));

        // Llegan las gasas: pasan a la nota con su precio de siempre y el saldo desaparece
        entrada(gasa, "5", "GA1", HOY.plusMonths(24), 20);
        mockMvc.perform(post(URL + "/{id}/unir", saldo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.items[2].descripcion").value("Gasa estéril"))
                .andExpect(jsonPath("$.items[2].cantidad").value(20))
                .andExpect(jsonPath("$.items[2].precioUnitario").value(5.50))
                .andExpect(jsonPath("$.items[2].precioManual").value(false))   // no queda como precio especial
                .andExpect(jsonPath("$.items[2].lotes[0].numeroLote").value("GA1"))
                .andExpect(jsonPath("$.total").value(1540.00))
                .andExpect(jsonPath("$.correcciones", hasSize(2)))
                .andExpect(jsonPath("$.correcciones[1].detalle[0]").value("Agregado: Gasa estéril × 20 a S/ 5.50"))
                .andExpect(jsonPath("$.grupo").value(nullValue()));
        mockMvc.perform(get(URL + "/{id}", saldo)).andExpect(status().isNotFound());
        mockMvc.perform(get(URL).param("estado", "BORRADOR"))
                .andExpect(jsonPath("$.contenido", hasSize(0)));
    }

    @Test
    void soloSeUneUnSaldoPendiente() throws Exception {
        Long jeringas = producto("Jeringa 5 ml", "10");
        entrada(jeringas, "10", "J1", HOY.plusMonths(12), 5);
        Long pedido = pedido("Botica Mi Salud");
        agregar(pedido, jeringas, 2);

        // Un pedido que no es saldo no tiene nota a la que unirse
        mockMvc.perform(post(URL + "/{id}/unir", pedido))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("no es un saldo")));

        // Un pedido despachado tampoco
        postJson(URL + "/" + pedido + "/despachar", "").andExpect(status().isOk());
        mockMvc.perform(post(URL + "/{id}/unir", pedido)).andExpect(status().isConflict());
    }
}

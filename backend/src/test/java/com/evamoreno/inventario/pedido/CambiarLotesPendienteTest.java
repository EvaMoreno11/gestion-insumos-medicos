package com.evamoreno.inventario.pedido;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.evamoreno.inventario.IntegracionTest;
import com.jayway.jsonpath.JsonPath;

/**
 * "Cambiar lotes" en un pedido pendiente: elegir a mano de qué lotes sale un ítem (por ejemplo, todo de uno). "Hoy"
 * es el 15/06/2026 (reloj fijo de los tests).
 */
class CambiarLotesPendienteTest extends IntegracionTest {

    private static final String URL = "/api/pedidos";
    private static final LocalDate HOY = LocalDate.of(2026, 6, 15);

    @Autowired
    private PedidoService service;

    // ------------------------------------------------------------------ ayudas

    private ResultActions postJson(String url, String json) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions putJson(String url, String json) throws Exception {
        return mockMvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private Long producto(String nombre) throws Exception {
        return crear("/api/productos", """
                {"nombre": "%s", "marca": "Marca D", "categoriaId": %d, "presentacion": "Unidad",
                 "unidadMedida": "Unidad", "costo": 1.20}""".formatted(nombre, idCategoria("Otros")));
    }

    /** Entrada; devuelve el id del lote. */
    private Long entrada(Long productoId, String lote, LocalDate vence, int cantidad) throws Exception {
        String json = postJson("/api/movimientos/entrada", """
                {"productoId": %d, "numeroLote": "%s", "fechaVencimiento": "%s", "cantidad": %d, "costo": 1.20}"""
                .formatted(productoId, lote, vence, cantidad)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.movimientos[0].loteId")).longValue();
    }

    private Long pedido(String cliente) throws Exception {
        Long clienteId = crear("/api/clientes", """
                {"nombre": "%s", "porcentaje": 10, "locales": [{"direccion": "Av. Los Olivos 123"}]}"""
                .formatted(cliente));
        return crear(URL, """
                {"clienteId": %d}""".formatted(clienteId));
    }

    /** Agrega el ítem; devuelve su id. */
    private Long agregar(Long pedidoId, Long productoId, int cantidad) throws Exception {
        String json = postJson(URL + "/" + pedidoId + "/items", """
                {"productoId": %d, "cantidad": %d}""".formatted(productoId, cantidad)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.items[-1].id")).longValue();
    }

    private ResultActions elegir(Long pedidoId, Long itemId, Long loteId, int cantidad) throws Exception {
        return putJson(URL + "/" + pedidoId + "/items/" + itemId + "/lotes", """
                {"lotes": [{"loteId": %d, "cantidad": %d}]}""".formatted(loteId, cantidad));
    }

    // ------------------------------------------------------------------ elegir y despachar

    @Test
    void eligeTodoDeUnLoteYAlDespacharSaleEse() throws Exception {
        Long alcohol = producto("Alcohol 70 x 120 ml");
        Long a1 = entrada(alcohol, "A1001", HOY.plusMonths(6), 12);
        Long a2 = entrada(alcohol, "A1002", HOY.plusMonths(7), 30);
        Long pedido = pedido("Botica El Sol");
        Long item = agregar(pedido, alcohol, 24);

        // Automático: primero el que vence antes
        mockMvc.perform(get(URL + "/{id}", pedido))
                .andExpect(jsonPath("$.items[0].lotesAMano").value(false))
                .andExpect(jsonPath("$.items[0].lotes", hasSize(2)))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("A1001"))
                .andExpect(jsonPath("$.items[0].lotes[1].cantidad").value(12));

        // Entre qué lotes se puede elegir
        mockMvc.perform(get(URL + "/{id}/items/{itemId}/lotes", pedido, item))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unidades").value(24))
                .andExpect(jsonPath("$.lotes", hasSize(2)))
                .andExpect(jsonPath("$.lotes[0].loteId").value(a1))
                .andExpect(jsonPath("$.lotes[0].hay").value(12))
                .andExpect(jsonPath("$.lotes[1].numeroLote").value("A1002"))
                .andExpect(jsonPath("$.lotes[1].hay").value(30));

        // Todo del A1002
        elegir(pedido, item, a2, 24)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].lotesAMano").value(true))
                .andExpect(jsonPath("$.items[0].lotes", hasSize(1)))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("A1002"))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(24))
                .andExpect(jsonPath("$.items[0].disponibilidad").value("DISPONIBLE"))
                .andExpect(jsonPath("$.listoParaDespachar").value(true));

        // La hoja para alistar ya lo usa
        assertThat(service.alistar(pedido).filas())
                .extracting(NotaPedido.Fila::lote, NotaPedido.Fila::cantidad)
                .containsExactly(tuple("A1002", 24));

        // Al despachar sale ese lote
        postJson(URL + "/" + pedido + "/despachar", "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].lotes", hasSize(1)))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("A1002"))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(24))
                .andExpect(jsonPath("$.items[0].lotesAMano").value(false));
        mockMvc.perform(get("/api/productos/{id}", alcohol))
                .andExpect(jsonPath("$.lotes[0].numeroLote").value("A1001"))
                .andExpect(jsonPath("$.lotes[0].cantidad").value(12))
                .andExpect(jsonPath("$.lotes[1].numeroLote").value("A1002"))
                .andExpect(jsonPath("$.lotes[1].cantidad").value(6));
    }

    @Test
    void losDemasPedidosSeAcomodanConLoQueQueda() throws Exception {
        Long alcohol = producto("Alcohol 70 x 120 ml");
        Long a1 = entrada(alcohol, "A1001", HOY.plusMonths(6), 12);
        entrada(alcohol, "A1002", HOY.plusMonths(7), 30);
        Long primero = pedido("Botica El Sol");
        agregar(primero, alcohol, 10);
        Long segundo = pedido("Botica Mi Salud");
        Long item = agregar(segundo, alcohol, 12);

        // El primero de la fila tenía el A1001; el segundo lo elige entero a mano
        mockMvc.perform(get(URL + "/{id}", primero))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("A1001"));
        elegir(segundo, item, a1, 12)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("A1001"))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(12));

        // El primero no pierde unidades: pasa al A1002
        mockMvc.perform(get(URL + "/{id}", primero))
                .andExpect(jsonPath("$.items[0].disponibilidad").value("DISPONIBLE"))
                .andExpect(jsonPath("$.items[0].lotesAMano").value(false))
                .andExpect(jsonPath("$.items[0].lotes", hasSize(1)))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("A1002"))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(10));

        // Un tercero ya no puede elegir el A1001: lo eligió el segundo
        Long tercero = pedido("Botica La Paz");
        Long otro = agregar(tercero, alcohol, 5);
        mockMvc.perform(get(URL + "/{id}/items/{itemId}/lotes", tercero, otro))
                .andExpect(jsonPath("$.unidades").value(5))
                .andExpect(jsonPath("$.lotes", hasSize(1)))
                .andExpect(jsonPath("$.lotes[0].numeroLote").value("A1002"))
                .andExpect(jsonPath("$.lotes[0].hay").value(30));
        elegir(tercero, otro, a1, 5)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("no le quedan unidades libres")));

        // El primero se despacha y se lleva el A1002; el segundo conserva lo que eligió
        postJson(URL + "/" + primero + "/despachar", "")
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("A1002"));
        mockMvc.perform(get(URL + "/{id}", segundo))
                .andExpect(jsonPath("$.items[0].lotesAMano").value(true))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("A1001"));
    }

    // ------------------------------------------------------------------ volver a lo automático

    @Test
    void vuelveALoAutomaticoAlCambiarLaCantidadSiYaNoHayEsasUnidadesOAMano() throws Exception {
        Long alcohol = producto("Alcohol 70 x 120 ml");
        entrada(alcohol, "A1001", HOY.plusMonths(6), 12);
        Long a2 = entrada(alcohol, "A1002", HOY.plusMonths(7), 30);
        Long pedido = pedido("Botica El Sol");
        Long item = agregar(pedido, alcohol, 24);

        // Cambiar la cantidad
        elegir(pedido, item, a2, 24).andExpect(jsonPath("$.items[0].lotesAMano").value(true));
        putJson(URL + "/" + pedido + "/items/" + item, """
                {"cantidad": 20}""")
                .andExpect(jsonPath("$.items[0].lotesAMano").value(false))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("A1001"))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(12))
                .andExpect(jsonPath("$.items[0].lotes[1].cantidad").value(8));

        // "Volver a lo automático"
        elegir(pedido, item, a2, 20).andExpect(jsonPath("$.items[0].lotesAMano").value(true));
        mockMvc.perform(delete(URL + "/{id}/items/{itemId}/lotes", pedido, item))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].lotesAMano").value(false))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("A1001"));

        // Ya no hay esas unidades: salen 15 del A1002 por otro lado (quedan 15 y había elegido 20)
        elegir(pedido, item, a2, 20).andExpect(jsonPath("$.items[0].lotesAMano").value(true));
        postJson("/api/movimientos/salida", """
                {"productoId": %d, "cantidad": 15, "loteId": %d}""".formatted(alcohol, a2))
                .andExpect(status().isCreated());
        mockMvc.perform(get(URL + "/{id}", pedido))
                .andExpect(jsonPath("$.items[0].lotesAMano").value(false))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("A1001"))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(12))
                .andExpect(jsonPath("$.items[0].lotes[1].cantidad").value(8));
    }

    // ------------------------------------------------------------------ validaciones

    @Test
    void losLotesElegidosDebenSumarLoQueLeTocaYNoPasarseDeLoQueHay() throws Exception {
        Long guantes = producto("Guantes talla M");
        Long g1 = entrada(guantes, "G1", HOY.plusMonths(6), 10);
        Long g2 = entrada(guantes, "G2", HOY.plusMonths(8), 10);
        Long pedido = pedido("Botica El Sol");
        Long item = agregar(pedido, guantes, 50); // solo hay 20

        mockMvc.perform(get(URL + "/{id}/items/{itemId}/lotes", pedido, item))
                .andExpect(jsonPath("$.unidades").value(20));
        elegir(pedido, item, g1, 10)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail")
                        .value("Los lotes deben sumar 20 (lo que hay para este pedido) y suman 10"));
        putJson(URL + "/" + pedido + "/items/" + item + "/lotes", """
                {"lotes": [{"loteId": %d, "cantidad": 5}, {"loteId": %d, "cantidad": 15}]}""".formatted(g1, g2))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Del lote G2 solo hay 10 para este pedido"));
        putJson(URL + "/" + pedido + "/items/" + item + "/lotes", """
                {"lotes": []}""").andExpect(status().isBadRequest());

        // Un ítem escrito a mano no sale de ningún lote
        String json = postJson(URL + "/" + pedido + "/items", """
                {"descripcion": "Tensiómetro", "cantidad": 1, "precio": 80}""").andReturn().getResponse()
                .getContentAsString();
        Long aMano = ((Number) JsonPath.read(json, "$.items[1].id")).longValue();
        elegir(pedido, aMano, g1, 1)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("está escrito a mano")));

        // Un pedido despachado ya no cambia sus lotes así (se usa Corregir)
        putJson(URL + "/" + pedido + "/items/" + item + "/lotes", """
                {"lotes": [{"loteId": %d, "cantidad": 10}, {"loteId": %d, "cantidad": 10}]}""".formatted(g1, g2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].lotesAMano").value(true));
        postJson(URL + "/" + pedido + "/despachar", """
                {"entregarLoDisponible": true}""").andExpect(status().isOk());
        elegir(pedido, item, g1, 10).andExpect(status().isConflict());
    }
}

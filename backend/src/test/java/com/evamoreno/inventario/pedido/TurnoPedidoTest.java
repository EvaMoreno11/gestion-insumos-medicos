package com.evamoreno.inventario.pedido;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.evamoreno.inventario.IntegracionTest;
import com.jayway.jsonpath.JsonPath;

/**
 * Fila de pedidos pendientes: por defecto el más antiguo se queda primero con el stock; con la flecha ⬆
 * (POST /api/pedidos/{id}/primero) un pedido pasa al primer lugar, y con la ⬇ (POST /api/pedidos/{id}/bajar) baja uno.
 */
class TurnoPedidoTest extends IntegracionTest {

    private static final String URL = "/api/pedidos";
    private static final LocalDate HOY = LocalDate.of(2026, 6, 15);

    private ResultActions postJson(String url, String json) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private Long producto(String nombre) throws Exception {
        return crear("/api/productos", """
                {"nombre": "%s", "marca": "Marca A", "categoriaId": %d, "presentacion": "Caja x 100",
                 "unidadMedida": "Caja", "costo": 10}""".formatted(nombre, idCategoria("Otros")));
    }

    private void entrada(Long productoId, String lote, int cantidad) throws Exception {
        postJson("/api/movimientos/entrada", """
                {"productoId": %d, "numeroLote": "%s", "fechaVencimiento": "%s", "cantidad": %d, "costo": 10}"""
                .formatted(productoId, lote, HOY.plusMonths(12), cantidad)).andExpect(status().isCreated());
    }

    private Long pedido(String cliente, Long productoId, int cantidad) throws Exception {
        Long clienteId = crear("/api/clientes", """
                {"nombre": "%s", "porcentaje": 10, "locales": [{"direccion": "Av. Prueba 1"}]}""".formatted(cliente));
        Long pedido = crear(URL, """
                {"clienteId": %d}""".formatted(clienteId));
        postJson(URL + "/" + pedido + "/items", """
                {"productoId": %d, "cantidad": %d}""".formatted(productoId, cantidad)).andExpect(status().isOk());
        return pedido;
    }

    private ResultActions pendientes() throws Exception {
        return mockMvc.perform(get(URL).param("estado", "BORRADOR"));
    }

    @Test
    void conLaFlechaUnPedidoPasaPrimeroYSeQuedaConElStock() throws Exception {
        Long guantes = producto("Guantes talla M");
        entrada(guantes, "G1", 5);
        Long cotizacion = pedido("Botica Cotización", guantes, 5); // el más antiguo: separa los 5
        Long urgente = pedido("Clínica Urgente", guantes, 5);

        mockMvc.perform(get(URL + "/{id}", urgente))
                .andExpect(jsonPath("$.items[0].faltante").value(5))
                .andExpect(jsonPath("$.listoParaDespachar").value(false));
        pendientes() // en orden de atención: primero el más antiguo
                .andExpect(jsonPath("$.contenido[0].id").value(cotizacion))
                .andExpect(jsonPath("$.contenido[1].id").value(urgente));

        mockMvc.perform(post(URL + "/{id}/primero", urgente)).andExpect(status().isNoContent());

        mockMvc.perform(get(URL + "/{id}", urgente))
                .andExpect(jsonPath("$.items[0].disponible").value(5))
                .andExpect(jsonPath("$.items[0].faltante").value(0))
                .andExpect(jsonPath("$.listoParaDespachar").value(true));
        mockMvc.perform(get(URL + "/{id}", cotizacion))
                .andExpect(jsonPath("$.items[0].faltante").value(5));
        pendientes()
                .andExpect(jsonPath("$.contenido[0].id").value(urgente))
                .andExpect(jsonPath("$.contenido[1].id").value(cotizacion))
                .andExpect(jsonPath("$.contenido[0].itemsConFaltante").value(0))
                .andExpect(jsonPath("$.contenido[1].itemsConFaltante").value(1));

        // Y ya se puede despachar completo
        postJson(URL + "/" + urgente + "/despachar", "").andExpect(status().isOk());
    }

    @Test
    void elPrimeroNoCambiaYUnPedidoDespachadoNoSeMueve() throws Exception {
        Long gasa = producto("Gasa estéril");
        entrada(gasa, "G1", 10);
        Long primero = pedido("Botica Primera", gasa, 2);
        Long segundo = pedido("Botica Segunda", gasa, 2);

        mockMvc.perform(post(URL + "/{id}/primero", primero)).andExpect(status().isNoContent());
        pendientes()
                .andExpect(jsonPath("$.contenido[0].id").value(primero))
                .andExpect(jsonPath("$.contenido[1].id").value(segundo));

        postJson(URL + "/" + segundo + "/despachar", "").andExpect(status().isOk());
        mockMvc.perform(post(URL + "/{id}/primero", segundo)).andExpect(status().isConflict());
    }

    @Test
    void laUltimaFlechaGanaYElSaldoConservaSuLugar() throws Exception {
        Long jeringas = producto("Jeringa 5 ml");
        entrada(jeringas, "J1", 4);
        Long a = pedido("Botica A", jeringas, 3);
        Long b = pedido("Botica B", jeringas, 6);
        Long c = pedido("Botica C", jeringas, 1);

        mockMvc.perform(post(URL + "/{id}/primero", c)).andExpect(status().isNoContent());
        mockMvc.perform(post(URL + "/{id}/primero", b)).andExpect(status().isNoContent());
        pendientes() // b (última flecha), c, y luego a por antigüedad
                .andExpect(jsonPath("$.contenido[0].id").value(b))
                .andExpect(jsonPath("$.contenido[1].id").value(c))
                .andExpect(jsonPath("$.contenido[2].id").value(a));

        // b se lleva las 4 que hay; lo que le falta (2) queda en un saldo que conserva el primer lugar
        String despacho = postJson(URL + "/" + b + "/despachar", """
                {"entregarLoDisponible": true}""").andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        Long saldo = ((Number) JsonPath.read(despacho, "$.grupo.pedidos[1].id")).longValue();
        entrada(jeringas, "J2", 3);
        mockMvc.perform(get(URL + "/{id}", saldo))
                .andExpect(jsonPath("$.items[0].disponible").value(2))
                .andExpect(jsonPath("$.items[0].faltante").value(0));
        mockMvc.perform(get(URL + "/{id}", c)).andExpect(jsonPath("$.items[0].faltante").value(0));
        mockMvc.perform(get(URL + "/{id}", a)).andExpect(jsonPath("$.items[0].faltante").value(3));
        pendientes().andExpect(jsonPath("$.contenido[0].id").value(saldo));
    }

    @Test
    void conLaFlechaHaciaAbajoBajaUnLugarYElSiguienteSeQuedaConElStock() throws Exception {
        Long alcohol = producto("Alcohol 70°");
        entrada(alcohol, "A1", 3);
        Long a = pedido("Botica A", alcohol, 3); // el más antiguo: separa los 3
        Long b = pedido("Botica B", alcohol, 3);
        Long c = pedido("Botica C", alcohol, 1);
        mockMvc.perform(post(URL + "/{id}/primero", c)).andExpect(status().isNoContent()); // c, a, b

        mockMvc.perform(post(URL + "/{id}/bajar", a)).andExpect(status().isNoContent());
        pendientes() // a baja uno: b pasa antes y se queda con el stock
                .andExpect(jsonPath("$.contenido[0].id").value(c))
                .andExpect(jsonPath("$.contenido[1].id").value(b))
                .andExpect(jsonPath("$.contenido[2].id").value(a));
        mockMvc.perform(get(URL + "/{id}", b)).andExpect(jsonPath("$.items[0].faltante").value(1));
        mockMvc.perform(get(URL + "/{id}", a)).andExpect(jsonPath("$.items[0].faltante").value(3));

        mockMvc.perform(post(URL + "/{id}/bajar", c)).andExpect(status().isNoContent());
        mockMvc.perform(post(URL + "/{id}/bajar", a)).andExpect(status().isNoContent()); // ya es el último
        pendientes()
                .andExpect(jsonPath("$.contenido[0].id").value(b))
                .andExpect(jsonPath("$.contenido[1].id").value(c))
                .andExpect(jsonPath("$.contenido[2].id").value(a));

        // Los pedidos nuevos siguen entrando al final, y la flecha ⬆ sigue funcionando
        Long d = pedido("Botica D", alcohol, 1);
        mockMvc.perform(post(URL + "/{id}/primero", a)).andExpect(status().isNoContent());
        pendientes()
                .andExpect(jsonPath("$.contenido[0].id").value(a))
                .andExpect(jsonPath("$.contenido[1].id").value(b))
                .andExpect(jsonPath("$.contenido[2].id").value(c))
                .andExpect(jsonPath("$.contenido[3].id").value(d));

        postJson(URL + "/" + b + "/despachar", "").andExpect(status().isConflict()); // le falta 1: no completo
        mockMvc.perform(post(URL + "/{id}/anular", d)).andExpect(status().isOk());
        mockMvc.perform(post(URL + "/{id}/bajar", d)).andExpect(status().isConflict()); // ya no está pendiente
    }
}

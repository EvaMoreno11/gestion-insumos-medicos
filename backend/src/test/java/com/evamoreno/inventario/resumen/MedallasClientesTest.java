package com.evamoreno.inventario.resumen;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import com.evamoreno.inventario.IntegracionTest;

/**
 * Medallas de los clientes: 🥇 el 20 % que más dejó en los últimos 12 meses, 🥈 el 30 % siguiente, 🥉 el resto;
 * 💤 si no compra hace más de 60 días. "Hoy" es el 15/06/2026 (reloj fijo de los tests).
 */
class MedallasClientesTest extends IntegracionTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private jakarta.persistence.EntityManager entityManager;

    private ResultActions postJson(String url, String json) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    /** Un pedido despachado de "cantidad" unidades: con costo 10 y 10 % de porcentaje, deja S/ 1 por unidad. */
    private Long venta(Long clienteId, Long productoId, int cantidad) throws Exception {
        Long pedido = crear("/api/pedidos", """
                {"clienteId": %d}""".formatted(clienteId));
        postJson("/api/pedidos/" + pedido + "/items", """
                {"productoId": %d, "cantidad": %d}""".formatted(productoId, cantidad)).andExpect(status().isOk());
        postJson("/api/pedidos/" + pedido + "/despachar", "").andExpect(jsonPath("$.estado").value("DESPACHADO"));
        return pedido;
    }

    private Long cliente(String nombre) throws Exception {
        return crear("/api/clientes", """
                {"nombre": "%s", "porcentaje": 10}""".formatted(nombre));
    }

    private void despachadoEl(Long pedido, String dia) {
        entityManager.flush();
        jdbc.update("UPDATE pedido SET despachado_en = ? WHERE id = ?",
                Timestamp.from(Instant.parse(dia + "T17:00:00Z")), pedido);
        entityManager.clear();
    }

    @Test
    void oroPlataYBronceConProporcionesFijasYDormidos() throws Exception {
        Long jeringa = crear("/api/productos", """
                {"nombre": "Jeringa 5 ml", "marca": "Marca A", "categoriaId": %d, "presentacion": "Caja x 100",
                 "unidadMedida": "Caja", "costo": 10}""".formatted(idCategoria("Otros")));
        postJson("/api/movimientos/entrada", """
                {"productoId": %d, "numeroLote": "L1", "fechaVencimiento": "2028-12-31", "cantidad": 1000, "costo": 10}"""
                .formatted(jeringa)).andExpect(status().isCreated());

        // 10 clientes que compraron en el año: el 1 deja S/ 100, el 2 S/ 90… el 10 S/ 10
        List<Long> clientes = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            Long c = cliente("Botica %02d".formatted(i));
            venta(c, jeringa, 110 - 10 * i);
            clientes.add(c);
        }
        // La 4 no compra hace 70 días: sigue con su medalla (plata) y además está dormida
        venta(clientes.get(3), jeringa, 1);
        entityManager.flush();
        jdbc.update("UPDATE pedido SET despachado_en = ? WHERE cliente_id = ?",
                Timestamp.from(Instant.parse("2026-04-06T17:00:00Z")), clientes.get(3));
        entityManager.clear();
        // Una que compró hace más de un año: sin medalla, dormida
        Long antigua = cliente("Botica Antigua");
        despachadoEl(venta(antigua, jeringa, 50), "2025-05-01");
        // Una que nunca compró
        Long nueva = cliente("Botica Nueva");

        // 10 con compras en el año: oro los 2 primeros (20 %), plata hasta el 5.º (50 %), bronce el resto
        mockMvc.perform(get("/api/clientes").param("tamano", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contenido[0].nombre").value("Botica 01"))
                .andExpect(jsonPath("$.contenido[0].numero").value(1))
                .andExpect(jsonPath("$.contenido[0].medalla").value("ORO"))
                .andExpect(jsonPath("$.contenido[1].medalla").value("ORO"))
                .andExpect(jsonPath("$.contenido[2].medalla").value("PLATA"))
                .andExpect(jsonPath("$.contenido[3].nombre").value("Botica 04"))
                .andExpect(jsonPath("$.contenido[3].medalla").value("PLATA"))
                .andExpect(jsonPath("$.contenido[3].dormido").value(true))
                .andExpect(jsonPath("$.contenido[3].diasSinComprar").value(70))
                .andExpect(jsonPath("$.contenido[4].medalla").value("PLATA"))
                .andExpect(jsonPath("$.contenido[5].medalla").value("BRONCE"))
                .andExpect(jsonPath("$.contenido[9].nombre").value("Botica 10"))
                .andExpect(jsonPath("$.contenido[9].medalla").value("BRONCE"))
                .andExpect(jsonPath("$.contenido[9].dormido").value(false))
                // Al final, por nombre, los que no compraron en el año
                .andExpect(jsonPath("$.contenido[10].nombre").value("Botica Antigua"))
                .andExpect(jsonPath("$.contenido[10].medalla").doesNotExist())
                .andExpect(jsonPath("$.contenido[10].dormido").value(true))
                .andExpect(jsonPath("$.contenido[11].nombre").value("Botica Nueva"))
                .andExpect(jsonPath("$.contenido[11].numero").value(12)) // los sin compras también se cuentan
                .andExpect(jsonPath("$.contenido[11].dormido").value(false))
                .andExpect(jsonPath("$.contenido[11].diasSinComprar").doesNotExist());

        // La ficha y el buscador (al elegir el cliente de un pedido) llevan la medalla
        mockMvc.perform(get("/api/clientes/{id}", clientes.get(0))).andExpect(jsonPath("$.medalla").value("ORO"));
        mockMvc.perform(get("/api/clientes/{id}", nueva)).andExpect(jsonPath("$.medalla").doesNotExist());
        mockMvc.perform(get("/api/clientes").param("buscar", "botica 10"))
                .andExpect(jsonPath("$.totalElementos").value(1))
                .andExpect(jsonPath("$.contenido[0].medalla").value("BRONCE"))
                .andExpect(jsonPath("$.contenido[0].numero").value(10)); // al buscar conserva su número
        // En la segunda página la numeración sigue
        mockMvc.perform(get("/api/clientes").param("tamano", "5").param("pagina", "1"))
                .andExpect(jsonPath("$.contenido[0].nombre").value("Botica 06"))
                .andExpect(jsonPath("$.contenido[0].numero").value(6));

        // Mejores clientes del resumen, con su medalla
        mockMvc.perform(get("/api/resumen/detalles").param("periodo", "ANIO"))
                .andExpect(jsonPath("$.mejoresClientes[0].nombre").value("Botica 01"))
                .andExpect(jsonPath("$.mejoresClientes[0].medalla").value("ORO"))
                .andExpect(jsonPath("$.mejoresClientes[0].dormido").value(false));
    }
}

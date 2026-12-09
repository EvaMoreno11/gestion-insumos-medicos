package com.evamoreno.inventario.facturacion;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.ResultActions;

import com.evamoreno.inventario.IntegracionTest;

/** Sin SUNAT_AMBIENTE, como está la app publicada: no se ve nada de facturación y no se puede emitir. */
class FacturacionApagadaTest extends IntegracionTest {

    @Autowired
    private JdbcClient jdbc;

    private Long pedido;

    @BeforeEach
    void despachar() throws Exception {
        Long cliente = crear("/api/clientes", "{\"nombre\": \"Botica El Sol\", \"porcentaje\": 10}");
        pedido = crear("/api/pedidos", "{\"clienteId\": %d}".formatted(cliente));
        postJson("/api/pedidos/" + pedido + "/items", "{\"descripcion\": \"Gasa\", \"cantidad\": 1, \"precio\": 118}")
                .andExpect(status().isOk());
        postJson("/api/pedidos/" + pedido + "/despachar", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.facturacion").value(nullValue()));
    }

    private ResultActions postJson(String url, String json) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions corregir() throws Exception {
        return postJson("/api/pedidos/" + pedido + "/correcciones",
                "{\"nuevos\": [{\"descripcion\": \"Alcohol\", \"cantidad\": 1, \"precio\": 5}]}");
    }

    @Test
    void noSePuedeEmitir() throws Exception {
        mockMvc.perform(get("/api/facturacion")).andExpect(jsonPath("$.ambiente").value("APAGADO"));
        mockMvc.perform(get("/api/facturacion/pedidos/{id}", pedido)).andExpect(status().isConflict());
        postJson("/api/facturacion/pedidos/" + pedido, """
                {"tipo": "BOLETA", "total": 118}""").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("apagada")));
        postJson("/api/facturacion/comprobantes/1/anular", "{\"motivo\": \"x\"}").andExpect(status().isConflict());
        mockMvc.perform(get("/api/facturacion/comprobantes")).andExpect(status().isConflict());
        mockMvc.perform(get("/api/facturacion/comprobantes/descarga").param("desde", "2026-06-01")
                .param("hasta", "2026-06-30")).andExpect(status().isConflict());
        mockMvc.perform(get("/api/auth/estado")).andExpect(jsonPath("$.facturacion").value("APAGADO"));
    }

    @Test
    void unaFacturaDePruebaNoImpideCorregirPeroUnaRealSi() throws Exception {
        comprobante("PRUEBAS");
        corregir().andExpect(status().isOk());
        comprobante("PRODUCCION");
        corregir().andExpect(status().isConflict()).andExpect(jsonPath("$.detail", containsString("F002-000007")));
    }

    private void comprobante(String ambiente) {
        jdbc.sql("""
                INSERT INTO comprobante (pedido_id, ambiente, tipo, serie, numero, emitido_en, emisor_ruc,
                    emisor_razon_social, emisor_nombre, cliente_nombre, gravada, igv, total, estado, hash, xml)
                VALUES (:pedido, :ambiente, 'FACTURA', 'F002', 7, now(), '20000000001', 'DEMO', 'Demo', 'BOTICA', 100, 18,
                    118, 'ACEPTADO', 'x', ''::bytea)""")
                .param("pedido", pedido).param("ambiente", ambiente).update();
    }
}

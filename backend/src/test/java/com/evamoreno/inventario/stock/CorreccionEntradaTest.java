package com.evamoreno.inventario.stock;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.evamoreno.inventario.IntegracionTest;
import com.jayway.jsonpath.JsonPath;

/** Corregir o eliminar una entrada (compra) mal registrada. "Hoy" es el 15/06/2026 (reloj fijo de los tests). */
class CorreccionEntradaTest extends IntegracionTest {

    private static final LocalDate MARZO_2028 = LocalDate.of(2028, 3, 31);

    @Autowired
    private MovimientoService movimientoService;

    private Long productoId;

    @BeforeEach
    void crearProducto() throws Exception {
        productoId = crear("/api/productos", """
                {"nombre": "Guantes de nitrilo talla M", "marca": "Marca A", "categoriaId": %d,
                 "presentacion": "Caja x 100", "unidadMedida": "Caja", "costo": 5}"""
                .formatted(idCategoria("Guantes")));
    }

    private ResultActions postJson(String url, String json) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private Long entrada(String lote, int cantidad, String costo) throws Exception {
        String json = postJson("/api/movimientos/entrada", """
                {"productoId": %d, "numeroLote": "%s", "fechaVencimiento": "%s", "cantidad": %d, "costo": %s}"""
                .formatted(productoId, lote, MARZO_2028, cantidad, costo))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.movimientos[0].id")).longValue();
    }

    private void salida(int cantidad) throws Exception {
        postJson("/api/movimientos/salida", """
                {"productoId": %d, "cantidad": %d}""".formatted(productoId, cantidad))
                .andExpect(status().isCreated());
    }

    private ResultActions corregir(Long id, String lote, String vence, int cantidad, String costo, boolean unir)
            throws Exception {
        return mockMvc.perform(put("/api/movimientos/entradas/{id}", id).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"numeroLote": "%s", "fechaVencimiento": "%s", "cantidad": %d, "costo": %s, "unir": %s}"""
                        .formatted(lote, vence, cantidad, costo, unir)));
    }

    private ResultActions eliminar(Long id) throws Exception {
        return mockMvc.perform(delete("/api/movimientos/entradas/{id}", id));
    }

    private ResultActions producto() throws Exception {
        return mockMvc.perform(get("/api/productos/{id}", productoId));
    }

    private ResultActions registradas() throws Exception {
        return mockMvc.perform(get("/api/movimientos/entradas"));
    }

    private ResultActions historial() throws Exception {
        return mockMvc.perform(get("/api/movimientos").param("productoId", productoId.toString()));
    }

    // ------------------------------------------------------------------ corregir

    @Test
    void corrigeElVencimientoSinTocarNadaMas() throws Exception {
        Long id = entrada("L-1", 10, "5");

        corregir(id, "L-1", "2029-08-01", 10, "5", false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fechaVencimiento").value("2029-08-31")); // solo cuentan mes y año

        producto()
                .andExpect(jsonPath("$.stockDisponible").value(10))
                .andExpect(jsonPath("$.lotes", hasSize(1)))
                .andExpect(jsonPath("$.lotes[0].fechaVencimiento").value("2029-08-31"));
        historial().andExpect(jsonPath("$.totalElementos").value(1)); // no queda un ajuste
    }

    @Test
    void unVencimientoYaPasadoPorErrorTambienSePuedeCorregir() throws Exception {
        Long id = entrada("L-1", 10, "5");
        corregir(id, "L-1", "2025-03-31", 10, "5", false).andExpect(status().isOk());
        producto().andExpect(jsonPath("$.stockDisponible").value(0));

        corregir(id, "L-1", "2028-03-31", 10, "5", false).andExpect(status().isOk());
        producto().andExpect(jsonPath("$.stockDisponible").value(10));
    }

    @Test
    void corrigeCantidadYCostoEnElStockLasComprasYElCostoDelProducto() throws Exception {
        Long id = entrada("L-1", 100, "50"); // eran 10 a S/ 5.50

        corregir(id, "L-1", "2028-03-31", 10, "5.50", false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cantidad").value(10))
                .andExpect(jsonPath("$.costoUnitario").value(5.5));

        producto()
                .andExpect(jsonPath("$.stockDisponible").value(10))
                .andExpect(jsonPath("$.costo").value(5.5))
                .andExpect(jsonPath("$.lotes[0].costoPromedio").value(5.5));
        registradas()
                .andExpect(jsonPath("$.entradas").value(1))
                .andExpect(jsonPath("$.total").value(55.0));
        historial().andExpect(jsonPath("$.contenido[0].stockResultanteLote").value(10));
    }

    @Test
    void laGananciaDeLoYaVendidoNoCambiaYLoQueSeVendaDespuesSaleConElCostoCorregido() throws Exception {
        Long id = entrada("L-1", 10, "50");
        salida(4);

        corregir(id, "L-1", "2028-03-31", 10, "5", false).andExpect(status().isOk());
        salida(1);

        historial()
                .andExpect(jsonPath("$.contenido[0].costoUnitario").value(5.0)) // la venta nueva
                .andExpect(jsonPath("$.contenido[1].costoUnitario").value(50.0)) // la que ya estaba
                .andExpect(jsonPath("$.contenido[2].costoUnitario").value(5.0)); // la compra
    }

    @Test
    void noDejaPonerMenosDeLoQueYaSalio() throws Exception {
        Long id = entrada("L-1", 10, "5");
        salida(4);

        mockMvc.perform(get("/api/movimientos/entradas/{id}", id))
                .andExpect(jsonPath("$.cantidadMinima").value(4))
                .andExpect(jsonPath("$.unidadMedida").value("Caja"));
        corregir(id, "L-1", "2028-03-31", 3, "5", false)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("ya salieron 4")));
        corregir(id, "L-1", "2028-03-31", 4, "5", false).andExpect(status().isOk());
        producto().andExpect(jsonPath("$.stockDisponible").value(0));
    }

    @Test
    void siHuboUnaCompraPosteriorElCostoDelProductoNoCambia() throws Exception {
        Long primera = entrada("L-1", 10, "5");
        entrada("L-2", 10, "6");

        corregir(primera, "L-1", "2028-03-31", 10, "4", false).andExpect(status().isOk());

        producto().andExpect(jsonPath("$.costo").value(6.0));
    }

    @Test
    void siElCostoSeCambioAManoEnElProductoNoSePisa() throws Exception {
        Long id = entrada("L-1", 10, "50");
        movimientoService.registrarAjuste(new AjusteRequest(loteDe(id), 9, "conteo"));
        mockMvc.perform(put("/api/productos/{id}", productoId).contentType(MediaType.APPLICATION_JSON).content("""
                {"nombre": "Guantes de nitrilo talla M", "marca": "Marca A", "categoriaId": %d,
                 "presentacion": "Caja x 100", "unidadMedida": "Caja", "costo": 7}"""
                .formatted(idCategoria("Guantes")))).andExpect(status().isOk());

        corregir(id, "L-1", "2028-03-31", 10, "5", false).andExpect(status().isOk());

        producto().andExpect(jsonPath("$.costo").value(7.0));
    }

    // ------------------------------------------------------------------ número de lote

    @Test
    void cambiaElNumeroDelLoteYSiYaExistePideConfirmarParaUnirlos() throws Exception {
        entrada("L-1", 10, "5");
        Long mal = entrada("L-7", 5, "8");

        corregir(mal, "L-1", "2028-03-31", 5, "8", false)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("Confirma para unir")));
        corregir(mal, "l-1", "2028-03-31", 5, "8", true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.numeroLote").value("L-1"));

        producto()
                .andExpect(jsonPath("$.lotes[*].numeroLote", contains("L-1")))
                .andExpect(jsonPath("$.lotes[0].cantidad").value(15))
                .andExpect(jsonPath("$.lotes[0].costoPromedio").value(6.0)); // (10 × 5 + 5 × 8) / 15
    }

    @Test
    void siElLoteTieneOtrasComprasSoloCambiaDeNumeroEstaEntrada() throws Exception {
        entrada("L-1", 10, "5");
        Long mal = entrada("L-1", 5, "8"); // era del L-2

        mockMvc.perform(get("/api/movimientos/entradas/{id}", mal))
                .andExpect(jsonPath("$.otrasEntradasDelLote").value(1));
        corregir(mal, "L-2", "2029-05-31", 5, "8", false).andExpect(status().isOk());

        producto()
                .andExpect(jsonPath("$.stockDisponible").value(15))
                .andExpect(jsonPath("$.lotes[*].numeroLote", contains("L-1", "L-2")))
                .andExpect(jsonPath("$.lotes[*].cantidad", contains(10, 5)))
                .andExpect(jsonPath("$.lotes[0].costoPromedio").value(5.0))
                .andExpect(jsonPath("$.lotes[1].costoPromedio").value(8.0))
                .andExpect(jsonPath("$.lotes[0].fechaVencimiento").value("2028-03-31"));
    }

    @Test
    void siYaSalioUnaParteYElLoteTieneOtrasComprasNoSePuedeSepararla() throws Exception {
        Long primera = entrada("L-1", 10, "5");
        salida(4);
        entrada("L-1", 5, "8");

        corregir(primera, "L-2", "2028-03-31", 10, "5", false)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("corrige el lote desde el producto")));
    }

    // ------------------------------------------------------------------ eliminar

    @Test
    void eliminaLaEntradaConSuLoteYVuelveElCostoDeLaCompraAnterior() throws Exception {
        entrada("L-1", 10, "5");
        Long mal = entrada("L-9", 100, "50");

        eliminar(mal).andExpect(status().isNoContent());

        producto()
                .andExpect(jsonPath("$.stockDisponible").value(10))
                .andExpect(jsonPath("$.costo").value(5.0))
                .andExpect(jsonPath("$.lotes[*].numeroLote", contains("L-1")))
                .andExpect(jsonPath("$.ultimoLote.numeroLote").value("L-1"));
        registradas()
                .andExpect(jsonPath("$.entradas").value(1))
                .andExpect(jsonPath("$.total").value(50.0));
        eliminar(mal).andExpect(status().isNotFound());
    }

    @Test
    void siElLoteTieneOtrasComprasSoloSeQuitaLaEliminada() throws Exception {
        entrada("L-1", 10, "5");
        Long repetida = entrada("L-1", 10, "8");

        eliminar(repetida).andExpect(status().isNoContent());

        producto()
                .andExpect(jsonPath("$.lotes[0].cantidad").value(10))
                .andExpect(jsonPath("$.lotes[0].costoPromedio").value(5.0))
                .andExpect(jsonPath("$.costo").value(5.0));
    }

    @Test
    void siYaSalioUnaParteNoSePuedeEliminar() throws Exception {
        Long id = entrada("L-1", 10, "5");
        salida(1);

        eliminar(id)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("ya salieron 1")));
        producto().andExpect(jsonPath("$.stockDisponible").value(9));
    }

    @Test
    void avisaSiNoHayUnaCompraAnteriorDeDondeRecuperarElCosto() throws Exception {
        Long unica = entrada("L-1", 10, "50");
        mockMvc.perform(get("/api/movimientos/entradas/{id}", unica)).andExpect(jsonPath("$.unicoCosto").value(true));

        Long segunda = entrada("L-2", 10, "6");
        mockMvc.perform(get("/api/movimientos/entradas/{id}", segunda)).andExpect(jsonPath("$.unicoCosto").value(false));
    }

    // ------------------------------------------------------------------ lo que no es una compra

    @Test
    void laCargaInicialYLasSalidasNoSeCorrigenAqui() throws Exception {
        Long inicial = movimientoService.registrarEntradaInicial(new EntradaRequest(productoId, "L-0", MARZO_2028, 10,
                new BigDecimal("5"), null)).movimientos().getFirst().id();
        eliminar(inicial).andExpect(status().isNotFound());
        corregir(inicial, "L-0", "2028-03-31", 5, "5", false).andExpect(status().isNotFound());

        salida(2);
        Long salida = ((Number) JsonPath.read(historial().andReturn().getResponse().getContentAsString(),
                "$.contenido[0].id")).longValue();
        mockMvc.perform(get("/api/movimientos/entradas/{id}", salida)).andExpect(status().isNotFound());
    }

    @Test
    void validaLosDatos() throws Exception {
        Long id = entrada("L-1", 10, "5");

        corregir(id, "L-1", "2028-03-31", 0, "5", false).andExpect(status().isBadRequest());
        corregir(id, "L-1", "2028-03-31", 10, "-1", false).andExpect(status().isBadRequest());
        corregir(id, "L-1", "2028-03-31", 10, "null", false)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("El costo es obligatorio"));
    }

    private Long loteDe(Long entradaId) throws Exception {
        String json = historial().andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.<List<Object>>read(json,
                "$.contenido[?(@.id == %d)].loteId".formatted(entradaId)).getFirst()).longValue();
    }
}

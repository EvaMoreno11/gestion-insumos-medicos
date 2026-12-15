package com.evamoreno.inventario.pedido;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.evamoreno.inventario.IntegracionTest;
import com.jayway.jsonpath.JsonPath;

/**
 * Pedidos pendientes con lotes: de qué lotes sale cada ítem antes de despachar (y al despachar salen esos), la hoja
 * para alistar y la cotización. "Hoy" es el 15/06/2026 (reloj fijo de los tests).
 */
class AlistarConLotesTest extends IntegracionTest {

    private static final String URL = "/api/pedidos";
    private static final LocalDate HOY = LocalDate.of(2026, 6, 15);

    @Autowired
    private PedidoService service;

    // ------------------------------------------------------------------ ayudas

    private ResultActions postJson(String url, String json) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private Long producto(String nombre, String costo) throws Exception {
        return crear("/api/productos", """
                {"nombre": "%s", "marca": "Marca A", "categoriaId": %d, "presentacion": "Caja x 100",
                 "unidadMedida": "Caja", "costo": %s}""".formatted(nombre, idCategoria("Otros"), costo));
    }

    /** Entrada con el costo que ya tiene el producto (así no cambian los precios que se esperan). */
    private void entrada(Long productoId, String lote, LocalDate vence, int cantidad) throws Exception {
        Object costo = JsonPath.read(mockMvc.perform(get("/api/productos/{id}", productoId)).andReturn()
                .getResponse().getContentAsString(), "$.costo");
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

    private String textoDelPdf(String url, Long pedidoId) throws Exception {
        byte[] pdf = mockMvc.perform(get(url, pedidoId))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PDF_VALUE))
                .andReturn().getResponse().getContentAsByteArray();
        try (PdfReader lector = new PdfReader(pdf)) {
            return new PdfTextExtractor(lector).getTextFromPage(1);
        }
    }

    // ------------------------------------------------------------------ lotes previstos y despacho

    @Test
    void unPedidoPendienteMuestraDeQueLotesSaleYAlDespacharSalenEsos() throws Exception {
        Long guantes = producto("Guantes talla M", "20");
        entrada(guantes, "G-A", HOY.plusMonths(6), 14);
        entrada(guantes, "G-B", HOY.plusMonths(18), 50);

        Long primero = pedido("Botica El Sol");
        agregar(primero, guantes, 20);
        Long segundo = pedido("Botica Mi Salud");
        agregar(segundo, guantes, 40);

        // El primero de la fila: lo que vence antes (14 del A) y el resto del B; el segundo, lo que queda del B
        mockMvc.perform(get(URL + "/{id}", primero))
                .andExpect(jsonPath("$.items[0].lotes", hasSize(2)))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("G-A"))
                .andExpect(jsonPath("$.items[0].lotes[0].fechaVencimiento").value("2026-12-31"))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(14))
                .andExpect(jsonPath("$.items[0].lotes[1].numeroLote").value("G-B"))
                .andExpect(jsonPath("$.items[0].lotes[1].cantidad").value(6));
        mockMvc.perform(get(URL + "/{id}", segundo))
                .andExpect(jsonPath("$.items[0].lotes", hasSize(1)))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("G-B"))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(40));

        // El segundo se despacha antes (fuera de turno): salen los lotes que se veían, no el A del primero
        postJson(URL + "/" + segundo + "/despachar", "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].lotes", hasSize(1)))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("G-B"))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(40));

        // El primero conserva sus lotes y, al despacharlo, salen esos mismos
        mockMvc.perform(get(URL + "/{id}", primero))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("G-A"))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(14))
                .andExpect(jsonPath("$.items[0].lotes[1].numeroLote").value("G-B"))
                .andExpect(jsonPath("$.items[0].lotes[1].cantidad").value(6));
        postJson(URL + "/" + primero + "/despachar", "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].lotes", hasSize(2)))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("G-A"))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(14))
                .andExpect(jsonPath("$.items[0].lotes[1].numeroLote").value("G-B"))
                .andExpect(jsonPath("$.items[0].lotes[1].cantidad").value(6));
        mockMvc.perform(get("/api/productos/{id}", guantes)).andExpect(jsonPath("$.stockDisponible").value(4));
    }

    @Test
    void entreLotesQueVencenIgualSaleDeUnoSolo() throws Exception {
        Long jeringas = producto("Jeringa 5 ml", "10");
        LocalDate vence = HOY.plusMonths(12);
        entrada(jeringas, "SUELTAS", vence, 3);
        entrada(jeringas, "CAJA", vence, 100);

        Long primero = pedido("Botica El Sol");
        agregar(primero, jeringas, 10);   // las sueltas no alcanzan: las 10 de la caja, sin partir en dos lotes
        Long segundo = pedido("Botica Mi Salud");
        agregar(segundo, jeringas, 2);    // alcanzan las sueltas: no se abre la caja

        mockMvc.perform(get(URL + "/{id}", primero))
                .andExpect(jsonPath("$.items[0].lotes", hasSize(1)))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("CAJA"))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(10));
        mockMvc.perform(get(URL + "/{id}", segundo))
                .andExpect(jsonPath("$.items[0].lotes", hasSize(1)))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("SUELTAS"))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(2));

        postJson(URL + "/" + segundo + "/despachar", "")
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("SUELTAS"));
        postJson(URL + "/" + primero + "/despachar", "")
                .andExpect(jsonPath("$.items[0].lotes", hasSize(1)))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("CAJA"));
    }

    @Test
    void conEntregaParcialSaleLoQueSeVeiaYElRestoPasaAlSaldoSinLotes() throws Exception {
        Long guantes = producto("Guantes talla M", "20");
        entrada(guantes, "G-A", HOY.plusMonths(6), 14);
        Long pedido = pedido("Botica El Sol");
        agregar(pedido, guantes, 50);

        mockMvc.perform(get(URL + "/{id}", pedido))
                .andExpect(jsonPath("$.items[0].lotes", hasSize(1)))
                .andExpect(jsonPath("$.items[0].lotes[0].cantidad").value(14))
                .andExpect(jsonPath("$.items[0].faltante").value(36));
        postJson(URL + "/" + pedido + "/despachar", """
                {"entregarLoDisponible": true}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].cantidad").value(14))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("G-A"))
                .andExpect(jsonPath("$.grupo.pedidos[1].esSaldo").value(true));
        Long saldo = ((Number) JsonPath.read(mockMvc.perform(get(URL + "/{id}", pedido))
                .andReturn().getResponse().getContentAsString(), "$.grupo.pedidos[1].id")).longValue();
        mockMvc.perform(get(URL + "/{id}", saldo))
                .andExpect(jsonPath("$.items[0].cantidad").value(36))
                .andExpect(jsonPath("$.items[0].lotes", hasSize(0)));
    }

    @Test
    void sabeSiElProductoTieneMasDeUnLoteGuardadoParaBuscarloAlAlistar() throws Exception {
        Long guantes = producto("Guantes talla M", "20");
        entrada(guantes, "G-A", HOY.plusMonths(6), 10);
        entrada(guantes, "G-B", HOY.plusMonths(18), 10);
        Long gasa = producto("Gasa estéril", "5");
        entrada(gasa, "GA-1", HOY.plusMonths(12), 10);
        entrada(gasa, "GA-V", HOY.minusMonths(1), 4);                  // vencido, pero igual está guardado
        Long jeringas = producto("Jeringa 5 ml", "10");
        entrada(jeringas, "J1", HOY.plusMonths(12), 10);
        Long termometro = producto("Termómetro digital", "30");        // nunca entró

        Long pedido = pedido("Botica El Sol");
        agregar(pedido, guantes, 5);
        agregar(pedido, gasa, 2);
        agregar(pedido, jeringas, 2);
        agregar(pedido, termometro, 1);
        postJson(URL + "/" + pedido + "/items", """
                {"descripcion": "Tensiómetro", "cantidad": 1, "precio": 80}""").andExpect(status().isOk());

        mockMvc.perform(get(URL + "/{id}", pedido))
                .andExpect(jsonPath("$.items[0].variosLotes").value(true))
                .andExpect(jsonPath("$.items[1].variosLotes").value(true))
                .andExpect(jsonPath("$.items[2].variosLotes").value(false))
                .andExpect(jsonPath("$.items[3].variosLotes").value(false))
                .andExpect(jsonPath("$.items[4].variosLotes").value(false));

        // Se acaba el lote G-A: los guantes quedan en un solo lote
        postJson("/api/movimientos/salida", """
                {"productoId": %d, "cantidad": 10}""".formatted(guantes)).andExpect(status().isCreated());
        mockMvc.perform(get(URL + "/{id}", pedido))
                .andExpect(jsonPath("$.items[0].lotes[0].numeroLote").value("G-B"))
                .andExpect(jsonPath("$.items[0].variosLotes").value(false));
    }

    // ------------------------------------------------------------------ hoja para alistar y cotización

    /**
     * Un pedido con un poco de todo: guantes (hay 14 de 50), jeringas (de 2 lotes), gasa (se acabó; su último
     * lote fue GA-1), alcohol (solo hay un lote vencido), termómetro (nunca entró) y un ítem escrito a mano.
     */
    private Long pedidoDeTodo() throws Exception {
        Long guantes = producto("Guantes talla M", "20");             // precio 22.00
        Long jeringas = producto("Jeringa 5 ml", "10");
        Long gasa = producto("Gasa estéril", "5");
        Long alcohol = producto("Alcohol 70", "8");
        Long termometro = producto("Termómetro digital", "30");
        entrada(guantes, "G-A", HOY.plusMonths(6), 14);                // vence 12/2026
        entrada(jeringas, "J1", HOY.plusMonths(7), 20);                // vence 01/2027
        entrada(jeringas, "J2", HOY.plusMonths(12), 10);               // vence 06/2027
        entrada(gasa, "GA-1", HOY.plusMonths(16), 5);                  // vence 10/2027
        postJson("/api/movimientos/salida", """
                {"productoId": %d, "cantidad": 5}""".formatted(gasa)).andExpect(status().isCreated());
        entrada(alcohol, "AL-V", HOY.minusMonths(1), 8);               // ya venció

        Long pedido = pedido("Botica El Sol");
        agregar(pedido, guantes, 50);
        agregar(pedido, jeringas, 30);
        agregar(pedido, gasa, 20);
        agregar(pedido, alcohol, 12);
        agregar(pedido, termometro, 5);
        postJson(URL + "/" + pedido + "/items", """
                {"descripcion": "Tensiómetro", "cantidad": 1, "precio": 80}""").andExpect(status().isOk());
        return pedido;
    }

    @Test
    void laHojaParaAlistarLlevaUnaFilaPorLoteYLoQueFaltaSinPrecios() throws Exception {
        Long pedido = pedidoDeTodo();

        NotaPedido hoja = service.alistar(pedido);
        assertThat(hoja.hoja()).isEqualTo(NotaPedido.Hoja.ALISTAR);
        assertThat(hoja.soloTabla()).isFalse();
        assertThat(hoja.filas())
                .extracting(NotaPedido.Fila::numero, NotaPedido.Fila::descripcion, NotaPedido.Fila::lote,
                        NotaPedido.Fila::vencimiento, NotaPedido.Fila::cantidad)
                .containsExactly(
                        tuple(1, "Guantes talla M", "G-A", "12/2026", 14),
                        tuple(null, "Guantes talla M", "FALTA", null, 36),
                        tuple(2, "Jeringa 5 ml", "J1", "01/2027", 20),
                        tuple(null, "Jeringa 5 ml", "J2", "06/2027", 10),
                        tuple(3, "Gasa estéril", "FALTA", null, 20),
                        tuple(4, "Alcohol 70", "FALTA", null, 12),
                        tuple(5, "Termómetro digital", "FALTA", null, 5),
                        tuple(6, "Tensiómetro", null, null, 1));            // a mano: no se cuenta del stock

        String texto = textoDelPdf(URL + "/{id}/alistar.pdf", pedido);
        assertThat(texto).contains("PARA ALISTAR", "Botica El Sol", "Fecha", "G-A", "J2", "FALTA", "CANT.")
                .doesNotContain("NOTA DE PEDIDO", "BORRADOR", "PRECIO", "TOTAL", "22.00");
        mockMvc.perform(get(URL + "/{id}/alistar.pdf", pedido))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        containsString("alistar-pedido-" + pedido + ".pdf")));
    }

    @Test
    void laCotizacionLlevaUnaFilaPorProductoConLaCantidadPedidaYUnLote() throws Exception {
        Long pedido = pedidoDeTodo();

        NotaPedido cotizacion = service.cotizacion(pedido);
        assertThat(cotizacion.hoja()).isEqualTo(NotaPedido.Hoja.COTIZACION);
        assertThat(cotizacion.filas())
                .extracting(NotaPedido.Fila::numero, NotaPedido.Fila::lote, NotaPedido.Fila::vencimiento,
                        NotaPedido.Fila::cantidad)
                .containsExactly(
                        tuple(1, "G-A", "12/2026", 50),      // hay 14 de ese lote: va con los 50
                        tuple(2, "J1", "01/2027", 30),       // de 2 lotes: el que vence antes
                        tuple(3, "GA-1", "10/2027", 20),     // no hay: el último lote que se compró
                        tuple(4, null, null, 12),            // su último lote está vencido: en blanco
                        tuple(5, null, null, 5),             // nunca tuvo lote: en blanco
                        tuple(6, null, null, 1));            // escrito a mano: en blanco
        assertThat(cotizacion.filas().get(0).precio()).isEqualByComparingTo("22.00");
        assertThat(cotizacion.filas().get(0).total()).isEqualByComparingTo("1100.00");
        assertThat(cotizacion.total()).isEqualByComparingTo(cotizacion.filas().stream()
                .map(NotaPedido.Fila::total).reduce(BigDecimal.ZERO, BigDecimal::add));

        String texto = textoDelPdf(URL + "/{id}/cotizacion.pdf", pedido);
        assertThat(texto).contains("COTIZACIÓN", "Botica El Sol", "G-A", "GA-1", "1,100.00", "TOTAL S/")
                .doesNotContain("NOTA DE PEDIDO", "BORRADOR", "FALTA", "J2", "AL-V");
        mockMvc.perform(get(URL + "/{id}/cotizacion.pdf", pedido))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        containsString("cotizacion-pedido-" + pedido + ".pdf")));
    }

    @Test
    void laCotizacionDeUnPedidoSoloTablaVaSinEncabezado() throws Exception {
        Long jeringas = producto("Jeringa 5 ml", "10");
        entrada(jeringas, "J1", HOY.plusMonths(7), 20);
        Long clienteId = crear("/api/clientes", """
                {"nombre": "Botica Santa Rosa", "porcentaje": 10, "locales": [{"direccion": "Av. Los Olivos 123"}]}""");
        Long pedido = crear(URL, """
                {"clienteId": %d, "documento": "SOLO_TABLA"}""".formatted(clienteId));
        agregar(pedido, jeringas, 3);

        String texto = textoDelPdf(URL + "/{id}/cotizacion.pdf", pedido);
        assertThat(texto).contains("DESCRIPCIÓN", "Jeringa 5 ml", "J1", "TOTAL S/", "33.00")
                .doesNotContain("Botica", "COTIZACIÓN", "Fecha");
        // La hoja para alistar es interna: siempre lleva el encabezado
        assertThat(textoDelPdf(URL + "/{id}/alistar.pdf", pedido)).contains("PARA ALISTAR", "Botica Santa Rosa");
    }

    @Test
    void soloUnPedidoPendienteTieneCotizacionYHojaParaAlistar() throws Exception {
        Long jeringas = producto("Jeringa 5 ml", "10");
        entrada(jeringas, "J1", HOY.plusMonths(7), 20);
        Long pedido = pedido("Botica El Sol");
        agregar(pedido, jeringas, 3);
        postJson(URL + "/" + pedido + "/despachar", "").andExpect(status().isOk());

        mockMvc.perform(get(URL + "/{id}/cotizacion.pdf", pedido))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("usa la nota de pedido")));
        mockMvc.perform(get(URL + "/{id}/alistar.pdf", pedido)).andExpect(status().isConflict());
    }
}

package com.evamoreno.inventario.facturacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.imageio.ImageIO;

import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfDictionary;
import org.openpdf.text.pdf.PdfName;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.ResultActions;
import org.w3c.dom.Document;

import com.evamoreno.inventario.IntegracionTest;
import com.jayway.jsonpath.JsonPath;

/** Facturar un pedido, con un SUNAT de mentira. "Hoy" es el 15/06/2026 (reloj fijo de los tests). */
class FacturacionTest extends IntegracionTest {

    private static final SunatDeMentira SUNAT = new SunatDeMentira();
    private static final String URL = "/api/facturacion";
    private static final String RUC_CLIENTE = "20123456786";

    @Autowired
    private EnvioDeComprobantes envio;

    @Autowired
    private JdbcClient jdbc;

    private int clientes;

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registro) {
        registro.add("app.facturacion.ambiente", () -> "PRUEBAS");
        registro.add("app.facturacion.url-envio", SUNAT::urlEnvio);
        registro.add("app.facturacion.url-consulta", SUNAT::urlConsulta);
        registro.add("app.url-publica", () -> "https://inventario-demo.onrender.com/");
    }

    @BeforeEach
    void configurar() throws Exception {
        SUNAT.reiniciar();
        putJson(URL, """
                {"ruc": "20000000001", "razonSocial": "EMPRESA DEMO S.A.C.", "descripcion": "Venta de insumos de ejemplo",
                 "correo": "demo@ejemplo.com", "serieFactura": "F002", "serieBoleta": "B002"}""")
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ ayudas

    private ResultActions postJson(String url, String json) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions putJson(String url, String json) throws Exception {
        return mockMvc.perform(put(url).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static Long numero(ResultActions resultado, String ruta) throws Exception {
        return ((Number) JsonPath.read(resultado.andReturn().getResponse().getContentAsString(), ruta)).longValue();
    }

    private Long cliente(String ruc) throws Exception {
        return crear("/api/clientes", """
                {"nombre": "Botica %d", "rucDni": %s, "porcentaje": 10, "locales": [{"direccion": "Av. Uno 1"}]}"""
                .formatted(++clientes, ruc == null ? null : "\"" + ruc + "\""));
    }

    /** Pedido despachado de un ítem a mano de ese precio. */
    private Long despachado(Long cliente, String documento, String precio) throws Exception {
        Long pedido = crear("/api/pedidos", """
                {"clienteId": %d, "documento": "%s"}""".formatted(cliente, documento));
        item(pedido, "Gasa", precio);
        despachar(pedido);
        return pedido;
    }

    /** Pedido despachado a ese local, de un ítem a mano de ese precio. */
    private Long despachadoEn(Long cliente, Long local, String precio) throws Exception {
        Long pedido = crear("/api/pedidos", """
                {"clienteId": %d, "localId": %d, "documento": "NOTA"}""".formatted(cliente, local));
        item(pedido, "Gasa", precio);
        despachar(pedido);
        return pedido;
    }

    /** Cliente sin RUC (se escribe al facturar) con esos locales, cada uno con su dirección. */
    private Long clienteConLocales(String... locales) throws Exception {
        List<String> json = new ArrayList<>();
        for (String local : locales) {
            json.add("{\"nombre\": \"%s\", \"direccion\": \"Av. Demo 1\"}".formatted(local));
        }
        return crear("/api/clientes", """
                {"nombre": "Botica %d", "porcentaje": 10, "locales": [%s]}"""
                .formatted(++clientes, String.join(", ", json)));
    }

    private Long local(Long cliente, String nombre) throws Exception {
        String json = mockMvc.perform(get("/api/clientes/{id}", cliente)).andReturn().getResponse()
                .getContentAsString();
        List<Number> ids = JsonPath.read(json, "$.locales[?(@.nombre == '%s')].id".formatted(nombre));
        return ids.getFirst().longValue();
    }

    private void item(Long pedido, String descripcion, String precio) throws Exception {
        postJson("/api/pedidos/" + pedido + "/items", """
                {"descripcion": "%s", "presentacion": "Paquete x 10", "cantidad": 1, "precio": %s}"""
                .formatted(descripcion, precio)).andExpect(status().isOk());
    }

    private void despachar(Long pedido) throws Exception {
        postJson("/api/pedidos/" + pedido + "/despachar", "").andExpect(jsonPath("$.estado").value("DESPACHADO"));
    }

    private ResultActions emitir(Long pedido, String tipo, String documento, String total) throws Exception {
        return postJson(URL + "/pedidos/" + pedido, """
                {"tipo": "%s", "documento": %s, "nombre": "BOTICA EL EJEMPLO S.A.C.", "direccion": "Av. Central 789",
                 "total": %s}""".formatted(tipo, documento == null ? null : "\"" + documento + "\"", total));
    }

    private ResultActions factura(Long pedido) throws Exception {
        return emitir(pedido, "FACTURA", RUC_CLIENTE, "118").andExpect(status().isCreated());
    }

    private Long despachadoDe118() throws Exception {
        return despachado(cliente(null), "NOTA", "118");
    }

    private byte[] pdf(Long comprobante) throws Exception {
        return mockMvc.perform(get(URL + "/comprobantes/{id}/pdf", comprobante)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
    }

    private static String texto(byte[] pdf) throws IOException {
        try (PdfReader lector = new PdfReader(pdf)) {
            return new PdfTextExtractor(lector).getTextFromPage(1);
        }
    }

    private ResultActions anular(Long comprobante, String motivo) throws Exception {
        return postJson(URL + "/comprobantes/" + comprobante + "/anular", """
                {"motivo": "%s"}""".formatted(motivo));
    }

    private ResultActions corregirPrecio(Long pedido, String precio) throws Exception {
        Long item = numero(mockMvc.perform(get("/api/pedidos/{id}", pedido)), "$.items[0].id");
        return postJson("/api/pedidos/" + pedido + "/correcciones", """
                {"motivo": "Precio mal puesto", "cambios": [{"itemId": %d, "cantidad": 1, "precio": %s}]}"""
                .formatted(item, precio));
    }

    // ------------------------------------------------------------------ emitir

    @Test
    void facturaUnPedidoConSusLotesYSuCredito() throws Exception {
        Long guantes = crear("/api/productos", """
                {"nombre": "Guantes M", "marca": "Marca A", "categoriaId": %d, "presentacion": "Caja x 100",
                 "unidadMedida": "Caja", "costo": 10}""".formatted(idCategoria("Otros")));
        for (String lote : List.of("L1", "L2")) {
            postJson("/api/movimientos/entrada", """
                    {"productoId": %d, "numeroLote": "%s", "fechaVencimiento": "2029-0%s-01", "cantidad": 5, "costo": 10}"""
                    .formatted(guantes, lote, lote.substring(1))).andExpect(status().isCreated());
        }
        Long pedido = crear("/api/pedidos", """
                {"clienteId": %d}""".formatted(cliente(RUC_CLIENTE)));
        postJson("/api/pedidos/" + pedido + "/items", """
                {"productoId": %d, "cantidad": 8}""".formatted(guantes)).andExpect(status().isOk());
        despachar(pedido);
        putJson("/api/pedidos/" + pedido + "/plazo", "{\"plazoDias\": 30}").andExpect(status().isOk())
                .andExpect(jsonPath("$.facturacion.ambiente").value("PRUEBAS"))
                .andExpect(jsonPath("$.facturacion.comprobante").value(nullValue()));

        mockMvc.perform(get(URL + "/pedidos/{id}", pedido)).andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("FACTURA"))
                .andExpect(jsonPath("$.documento").value(RUC_CLIENTE))
                .andExpect(jsonPath("$.nombre").value("Botica 1"))
                .andExpect(jsonPath("$.direccion").value("Av. Uno 1"))
                .andExpect(jsonPath("$.local").value(nullValue()))
                .andExpect(jsonPath("$.vence").value("2026-07-15"))
                .andExpect(jsonPath("$.plazoDias").value(30))
                .andExpect(jsonPath("$.lineas[0].descripcion")
                        .value("Guantes M, Caja x 100, Marca A\nLOTE: L1 VCTO: 01/2029"))
                .andExpect(jsonPath("$.lineas[0].cantidad").value(5))
                .andExpect(jsonPath("$.lineas[1].cantidad").value(3))
                .andExpect(jsonPath("$.gravada").value(74.58))
                .andExpect(jsonPath("$.igv").value(13.42))
                .andExpect(jsonPath("$.total").value(88.00));

        Long id = numero(postJson(URL + "/pedidos/" + pedido, """
                {"tipo": "FACTURA", "documento": "%s", "nombre": "BOTICA EL EJEMPLO S.A.C.", "direccion": "Av. Central 789",
                 "vence": "2026-07-15", "total": 88}""".formatted(RUC_CLIENTE))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.numero").value("F002-000001"))
                .andExpect(jsonPath("$.estado").value("ACEPTADO"))
                .andExpect(jsonPath("$.mensaje").value(nullValue())), "$.id");

        assertThat(SUNAT.usuarios).containsExactly("20000000001MODDATOS");
        Document xml = SUNAT.recibidos.getFirst();
        assertThat(Xml.texto(xml, "InvoicedQuantity")).isEqualTo("5");
        assertThat(Xml.texto(xml, "PaymentDueDate")).isEqualTo("2026-07-15");
        assertThat(Xml.texto(xml, "PayableAmount")).isEqualTo("88.00");
        assertThat(Xml.texto(xml, "IssueDate")).isEqualTo("2026-06-15");
        try (PdfReader lector = new PdfReader(pdf(id))) {
            assertThat(lector.getNumberOfPages()).isEqualTo(1);
            assertThat(new PdfTextExtractor(lector).getTextFromPage(1)).contains("PRUEBA - SIN VALOR LEGAL",
                    "RUC 20000000001", "FACTURA ELECTRÓNICA", "F002-000001", "Venta de insumos de ejemplo",
                    "demo@ejemplo.com", "BOTICA EL EJEMPLO S.A.C.", "LOTE: L2 VCTO: 02/2029", "Crédito", "15/07/2026",
                    "OCHENTA Y OCHO CON 00/100 SOLES", "74.58", "13.42",
                    "(sin IGV)", "9.32"); // cada guante, 11.00 con IGV
        }
        mockMvc.perform(get("/api/pedidos/{id}", pedido))
                .andExpect(jsonPath("$.facturacion.comprobante.numero").value("F002-000001"))
                .andExpect(jsonPath("$.facturacion.comprobante.estado").value("ACEPTADO"));
    }

    @Test
    void laDescripcionDelNegocioNoSaleEnLaNotaDePedido() throws Exception {
        byte[] nota = mockMvc.perform(get("/api/pedidos/{id}/nota.pdf", despachadoDe118())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        try (PdfReader lector = new PdfReader(nota)) {
            assertThat(new PdfTextExtractor(lector).getTextFromPage(1)).contains("NOTA DE PEDIDO")
                    .doesNotContain("Venta de insumos", "demo@ejemplo.com");
        }
    }

    @Test
    void recuerdaLosDatosDelClienteParaLaSiguienteFactura() throws Exception {
        Long cliente = cliente(null);
        factura(despachado(cliente, "NOTA", "118"));

        mockMvc.perform(get(URL + "/pedidos/{id}", despachado(cliente, "NOTA", "50")))
                .andExpect(jsonPath("$.documento").value(RUC_CLIENTE))
                .andExpect(jsonPath("$.nombre").value("BOTICA EL EJEMPLO S.A.C."))
                .andExpect(jsonPath("$.direccion").value("Av. Central 789"));
        mockMvc.perform(get("/api/clientes/{id}", cliente)).andExpect(jsonPath("$.nombre").value("Botica 1"))
                .andExpect(jsonPath("$.rucDni").value(RUC_CLIENTE));
    }

    @Test
    void cadaLocalDelClienteTraeLaDireccionDeSuUltimaFactura() throws Exception {
        Long cliente = crear("/api/clientes", """
                {"nombre": "Botica %d", "rucDni": "%s", "porcentaje": 10, "locales": [
                 {"nombre": "Local Norte", "direccion": "Av. Norte 1"},
                 {"nombre": "Local Sur", "direccion": "Av. Sur 2"}]}"""
                .formatted(++clientes, RUC_CLIENTE));
        Long norte = local(cliente, "Local Norte");
        Long sur = local(cliente, "Local Sur");

        Long alNorte = despachadoEn(cliente, norte, "118");
        mockMvc.perform(get(URL + "/pedidos/{id}", alNorte))
                .andExpect(jsonPath("$.local").value("Local Norte"))
                .andExpect(jsonPath("$.direccion").value("Av. Norte 1"));
        factura(alNorte); // con la dirección escrita a mano: "Av. Central 789"

        // El otro local trae la suya, no la de la última factura del cliente; la razón social sí es del cliente
        mockMvc.perform(get(URL + "/pedidos/{id}", despachadoEn(cliente, sur, "50")))
                .andExpect(jsonPath("$.local").value("Local Sur"))
                .andExpect(jsonPath("$.nombre").value("BOTICA EL EJEMPLO S.A.C."))
                .andExpect(jsonPath("$.direccion").value("Av. Sur 2"));
        mockMvc.perform(get(URL + "/pedidos/{id}", despachadoEn(cliente, norte, "50")))
                .andExpect(jsonPath("$.local").value("Local Norte"))
                .andExpect(jsonPath("$.direccion").value("Av. Central 789"));
    }

    @Test
    void elPdfDiceElLocalSoloSiElClienteTieneVarios() throws Exception {
        Long cadena = clienteConLocales("Local Norte", "Local Sur");
        Long factura = numero(factura(despachadoEn(cadena, local(cadena, "Local Sur"), "118")), "$.id");
        assertThat(texto(pdf(factura))).contains("Local Sur").doesNotContain("Local Norte");
        Long nota = numero(anular(factura, "Devolución").andExpect(status().isCreated()), "$.id");
        assertThat(texto(pdf(nota))).contains("Local Sur");
        assertThat(new String(Xml.escribir(SUNAT.recibidos.getFirst()), StandardCharsets.UTF_8))
                .doesNotContain("Local Sur");

        Long botica = clienteConLocales("Botica Única");
        Long otra = numero(factura(despachadoEn(botica, local(botica, "Botica Única"), "118")), "$.id");
        assertThat(texto(pdf(otra))).doesNotContain("Botica Única", "Local");
    }

    @Test
    void cadaSerieLlevaSuPropiaNumeracion() throws Exception {
        factura(despachadoDe118()).andExpect(jsonPath("$.numero").value("F002-000001"));
        emitir(despachadoDe118(), "BOLETA", "12345678", "118").andExpect(jsonPath("$.numero").value("B002-000001"));
        emitir(despachadoDe118(), "BOLETA", null, "118").andExpect(jsonPath("$.numero").value("B002-000002"));
        factura(despachadoDe118()).andExpect(jsonPath("$.numero").value("F002-000002"));
        assertThat(SUNAT.recibidos).hasSize(4);
    }

    @Test
    void unClienteConDniVaConBoleta() throws Exception {
        mockMvc.perform(get(URL + "/pedidos/{id}", despachado(cliente("12345678"), "NOTA", "118")))
                .andExpect(jsonPath("$.tipo").value("BOLETA"));
    }

    // ------------------------------------------------------------------ vista previa

    private ResultActions vistaPrevia(Long pedido, String... parametros) throws Exception {
        var pedir = get(URL + "/pedidos/{id}/vista-previa", pedido);
        for (int i = 0; i < parametros.length; i += 2) {
            pedir.param(parametros[i], parametros[i + 1]);
        }
        return mockMvc.perform(pedir);
    }

    @Test
    void laVistaPreviaSaleComoLaFacturaSinGuardarNiGastarNumero() throws Exception {
        Long cliente = cliente(null);
        Long pedido = despachado(cliente, "NOTA", "118");

        byte[] pdf = vistaPrevia(pedido, "tipo", "FACTURA", "documento", RUC_CLIENTE, "nombre",
                "BOTICA EL EJEMPLO S.A.C.", "direccion", "Av. Central 789", "vence", "2026-07-15")
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(texto(pdf)).contains("VISTA PREVIA - TODAVÍA NO SE ENVIÓ A SUNAT", "PRUEBA - SIN VALOR LEGAL",
                "F002 - N.º al emitir", "BOTICA EL EJEMPLO S.A.C.", RUC_CLIENTE, "Av. Central 789", "Crédito",
                "15/07/2026", "Gasa", "(sin IGV)", "100.00", "118.00", "el número, el código QR y la firma salen al emitir")
                .doesNotContain("F002-000001", "Código de la firma");

        assertThat(SUNAT.recibidos).isEmpty();
        assertThat(jdbc.sql("SELECT count(*) FROM comprobante").query(Long.class).single()).isZero();
        mockMvc.perform(get("/api/clientes/{id}", cliente)).andExpect(jsonPath("$.rucDni").value(nullValue()));
        factura(pedido).andExpect(jsonPath("$.numero").value("F002-000001"));
        vistaPrevia(pedido, "tipo", "FACTURA", "documento", RUC_CLIENTE).andExpect(status().isConflict());
    }

    @Test
    void laVistaPreviaAvisaLoQueFaltaComoAlEmitir() throws Exception {
        Long pedido = despachadoDe118();
        vistaPrevia(pedido, "tipo", "FACTURA").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("hace falta el RUC")));
        vistaPrevia(pedido, "tipo", "BOLETA", "documento", "1234").andExpect(status().isBadRequest());
        vistaPrevia(pedido, "tipo", "NOTA_CREDITO").andExpect(status().isBadRequest());
        vistaPrevia(pedido).andExpect(status().isBadRequest());
        vistaPrevia(pedido, "tipo", "BOLETA").andExpect(status().isOk()); // a un cliente sin documento
    }

    // ------------------------------------------------------------------ lo que no se puede

    @Test
    void noEmiteConDatosQueSunatRechazaria() throws Exception {
        Long pedido = despachadoDe118();
        emitir(pedido, "FACTURA", null, "118").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("hace falta el RUC")));
        emitir(pedido, "FACTURA", "20123456789", "118").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("no es válido")));
        emitir(pedido, "FACTURA", "12345678", "118").andExpect(status().isBadRequest());
        emitir(pedido, "BOLETA", "1234", "118").andExpect(status().isBadRequest());
        emitir(pedido, "FACTURA", RUC_CLIENTE, "117").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("cambió")));
        postJson(URL + "/pedidos/" + pedido, """
                {"tipo": "FACTURA", "documento": "%s", "nombre": "BOTICA", "vence": "2026-06-15", "total": 118}"""
                .formatted(RUC_CLIENTE)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("después de hoy")));
        emitir(despachado(cliente(null), "NOTA", "700.10"), "BOLETA", null, "700.10").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("DNI")));
        assertThat(SUNAT.recibidos).isEmpty();

        factura(pedido).andExpect(jsonPath("$.numero").value("F002-000001")); // ningún intento gastó un número
    }

    @Test
    void soloSeFacturanLosDespachadosConNota() throws Exception {
        Long soloTabla = despachado(cliente(null), "SOLO_TABLA", "118");
        emitir(soloTabla, "FACTURA", RUC_CLIENTE, "118").andExpect(status().isConflict());
        mockMvc.perform(get("/api/pedidos/{id}", soloTabla)).andExpect(jsonPath("$.facturacion").value(nullValue()));

        Long pendiente = crear("/api/pedidos", """
                {"clienteId": %d}""".formatted(cliente(null)));
        item(pendiente, "Gasa", "118");
        emitir(pendiente, "FACTURA", RUC_CLIENTE, "118").andExpect(status().isConflict());
        assertThat(SUNAT.recibidos).isEmpty();
    }

    @Test
    void unPedidoFacturadoNoSeFacturaOtraVezNiSeCorrige() throws Exception {
        Long pedido = despachadoDe118();
        factura(pedido);
        emitir(pedido, "FACTURA", RUC_CLIENTE, "118").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("F002-000001")));
        postJson("/api/pedidos/" + pedido + "/correcciones", "{\"motivo\": \"x\", \"cambios\": []}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("F002-000001")));
        assertThat(SUNAT.recibidos).hasSize(1);
    }

    @Test
    void dosToquesALaVezEmitenUnaSolaFactura() throws Exception {
        Long pedido = despachadoDe118();
        Long cliente = jdbc.sql("SELECT cliente_id FROM pedido WHERE id = :id").param("id", pedido).query(Long.class)
                .single();
        TestTransaction.flagForCommit(); // las dos peticiones van en transacciones de verdad
        TestTransaction.end();
        try (var hilos = Executors.newFixedThreadPool(2)) {
            Callable<Integer> toque = () -> emitir(pedido, "FACTURA", RUC_CLIENTE, "118").andReturn().getResponse()
                    .getStatus();
            List<Integer> respuestas = hilos.invokeAll(List.of(toque, toque)).stream().map(Future::resultNow).toList();
            assertThat(respuestas).containsExactlyInAnyOrder(201, 409);
            assertThat(SUNAT.recibidos).hasSize(1);
        } finally {
            jdbc.sql("DELETE FROM comprobante").update();
            jdbc.sql("DELETE FROM pedido WHERE id = :id").param("id", pedido).update();
            jdbc.sql("DELETE FROM cliente WHERE id = :id").param("id", cliente).update();
            jdbc.sql("UPDATE facturacion SET ruc = NULL, razon_social = NULL").update();
            jdbc.sql("UPDATE numeracion_nota SET siguiente = siguiente - 1").update();
        }
    }

    // ------------------------------------------------------------------ lo que responde SUNAT

    @Test
    void conObservacionesTambienEsValida() throws Exception {
        SUNAT.alEnviar = SunatDeMentira.aceptado("4233 - Un dato no es exacto");
        factura(despachadoDe118()).andExpect(jsonPath("$.estado").value("ACEPTADO"))
                .andExpect(jsonPath("$.mensaje").value("4233 - Un dato no es exacto"));
    }

    @Test
    void siLaRechazaSePuedeEmitirOtraConOtroNumero() throws Exception {
        Long pedido = despachadoDe118();
        SUNAT.alEnviar = SunatDeMentira.rechazado(2017, "El RUC del cliente no existe");
        Long rechazada = numero(factura(pedido).andExpect(jsonPath("$.estado").value("RECHAZADO"))
                .andExpect(jsonPath("$.mensaje").value("El RUC del cliente no existe")), "$.id");
        mockMvc.perform(get(URL + "/comprobantes/{id}/pdf", rechazada)).andExpect(status().isConflict());

        SUNAT.alEnviar = SunatDeMentira.aceptado();
        factura(pedido).andExpect(jsonPath("$.numero").value("F002-000002"))
                .andExpect(jsonPath("$.estado").value("ACEPTADO"));
    }

    @Test
    void siSunatEstaCaidoQuedaPorEnviarYSaleDespuesConElMismoNumero() throws Exception {
        Long pedido = despachadoDe118();
        Long id = null;
        for (var falla : List.of(SunatDeMentira.caido(), SunatDeMentira.corta(),
                SunatDeMentira.error("soap-env:Server.0109", "El sistema no puede responder"))) {
            SUNAT.alEnviar = falla;
            ResultActions r = id == null ? factura(pedido) : postJson(URL + "/comprobantes/" + id + "/enviar", "");
            id = numero(r.andExpect(jsonPath("$.estado").value("POR_ENVIAR"))
                    .andExpect(jsonPath("$.numero").value("F002-000001"))
                    .andExpect(jsonPath("$.mensaje", containsString("SUNAT"))), "$.id");
        }
        assertThat(pdf(id)).isNotEmpty();

        SUNAT.alEnviar = SunatDeMentira.aceptado();
        envio.enviarPendientes(); // lo que hace la app sola
        mockMvc.perform(get("/api/pedidos/{id}", pedido))
                .andExpect(jsonPath("$.facturacion.comprobante.numero").value("F002-000001"))
                .andExpect(jsonPath("$.facturacion.comprobante.estado").value("ACEPTADO"));

        int enviados = SUNAT.recibidos.size();
        postJson(URL + "/comprobantes/" + id + "/enviar", "").andExpect(jsonPath("$.estado").value("ACEPTADO"));
        assertThat(SUNAT.recibidos).hasSize(enviados); // ya aceptada, no se envía otra vez
    }

    @Test
    void siSePerdioLaRespuestaRecuperaLaConstancia() throws Exception {
        SUNAT.alEnviar = SunatDeMentira.corta(); // SUNAT la recibió, pero la respuesta no llegó
        Long id = numero(factura(despachadoDe118()).andExpect(jsonPath("$.estado").value("POR_ENVIAR")), "$.id");

        SUNAT.alEnviar = SunatDeMentira.error("soap-env:Client.1033", "El comprobante fue registrado previamente");
        SUNAT.alConsultar = SunatDeMentira.caido();
        postJson(URL + "/comprobantes/" + id + "/enviar", "").andExpect(jsonPath("$.estado").value("POR_ENVIAR"));

        SUNAT.alConsultar = SunatDeMentira.yaAceptado();
        postJson(URL + "/comprobantes/" + id + "/enviar", "").andExpect(jsonPath("$.estado").value("ACEPTADO"));
        assertThat(SUNAT.consultas).isEqualTo(2);
    }

    @Test
    void siElNumeroYaEstabaUsadoNoTomaLaConstanciaDeOtraFactura() throws Exception {
        Long pedido = despachadoDe118();
        SUNAT.alEnviar = SunatDeMentira.error("soap-env:Client.1033", "El comprobante fue registrado previamente");
        SUNAT.alConsultar = SunatDeMentira.yaAceptado();
        factura(pedido).andExpect(jsonPath("$.estado").value("RECHAZADO"))
                .andExpect(jsonPath("$.mensaje", containsString("ya se usó")));
        assertThat(SUNAT.consultas).isZero();

        SUNAT.alEnviar = SunatDeMentira.aceptado();
        factura(pedido).andExpect(jsonPath("$.numero").value("F002-000002"))
                .andExpect(jsonPath("$.estado").value("ACEPTADO"));
    }

    @Test
    void unErrorDelComprobanteNoSeReintentaParaSiempre() throws Exception {
        SUNAT.alEnviar = SunatDeMentira.error("soap-env:Client.2335", "El documento fue alterado");
        factura(despachadoDe118()).andExpect(jsonPath("$.estado").value("RECHAZADO"))
                .andExpect(jsonPath("$.mensaje", containsString("2335")));
    }

    // ------------------------------------------------------------------ anular con nota de crédito

    @Test
    void anularConNotaDeCreditoPermiteCorregirYFacturarDeNuevo() throws Exception {
        Long pedido = despachadoDe118();
        Long factura = numero(factura(pedido), "$.id");

        Long nota = numero(anular(factura, "  El cliente   devolvió el pedido ").andExpect(status().isCreated())
                .andExpect(jsonPath("$.tipo").value("NOTA_CREDITO"))
                .andExpect(jsonPath("$.numero").value("FC02-000001"))
                .andExpect(jsonPath("$.total").value(118))
                .andExpect(jsonPath("$.estado").value("ACEPTADO"))
                .andExpect(jsonPath("$.motivo").value("El cliente devolvió el pedido")), "$.id");
        mockMvc.perform(get("/api/pedidos/{id}", pedido))
                .andExpect(jsonPath("$.facturacion.comprobante.numero").value("F002-000001"))
                .andExpect(jsonPath("$.facturacion.notaCredito.numero").value("FC02-000001"))
                .andExpect(jsonPath("$.facturacion.notaCredito.estado").value("ACEPTADO"));

        // Lo que recibió SUNAT: la nota de crédito, con las mismas líneas, apunta a la factura
        Document xml = SUNAT.recibidos.getLast();
        assertThat(xml.getDocumentElement().getLocalName()).isEqualTo("CreditNote");
        assertThat(Xml.texto(xml, "ReferenceID")).isEqualTo("F002-000001");
        assertThat(Xml.texto(xml, "ResponseCode")).isEqualTo("01");
        assertThat(Xml.texto(xml, "DocumentTypeCode")).isEqualTo("01");
        assertThat(xml.getElementsByTagNameNS("*", "CreditNoteLine").getLength()).isEqualTo(1);

        assertThat(texto(pdf(nota))).contains("NOTA DE CRÉDITO", "FC02-000001", "Factura F002-000001",
                "El cliente devolvió el", "PRUEBA - SIN VALOR LEGAL", "S/ 118.00")
                .doesNotContain("Cuotas", "Forma de pago");

        // Opción A: se corrige la nota y se factura de nuevo, con el total nuevo
        corregirPrecio(pedido, "100").andExpect(status().isOk());
        emitir(pedido, "FACTURA", RUC_CLIENTE, "100").andExpect(status().isCreated())
                .andExpect(jsonPath("$.numero").value("F002-000002"))
                .andExpect(jsonPath("$.estado").value("ACEPTADO"));
        mockMvc.perform(get("/api/pedidos/{id}", pedido))
                .andExpect(jsonPath("$.facturacion.comprobante.numero").value("F002-000002"))
                .andExpect(jsonPath("$.facturacion.notaCredito").value(nullValue()));
        corregirPrecio(pedido, "90").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("F002-000002")));
    }

    @Test
    void enLasListasDePedidosSeVeSiEstaFacturadoOPorEnviar() throws Exception {
        Long sinFacturar = despachadoDe118();
        Long aceptado = despachadoDe118();
        factura(aceptado);
        Long anulado = despachadoDe118();
        anular(numero(factura(anulado), "$.id"), "Devolución").andExpect(status().isCreated());
        Long rechazado = despachadoDe118();
        SUNAT.alEnviar = SunatDeMentira.rechazado(2017, "El RUC del cliente no existe");
        factura(rechazado);
        Long porEnviar = despachadoDe118();
        SUNAT.alEnviar = SunatDeMentira.caido();
        factura(porEnviar);
        SUNAT.alEnviar = SunatDeMentira.aceptado();

        Map<Long, Object> esperado = new HashMap<>();
        esperado.put(sinFacturar, null);
        esperado.put(aceptado, "ACEPTADO");
        esperado.put(anulado, null);
        esperado.put(rechazado, null);
        esperado.put(porEnviar, "POR_ENVIAR");
        assertThat(facturacionEnLaLista("/api/pedidos/despachados?tamano=100", "$.lista.contenido"))
                .containsAllEntriesOf(esperado);
        assertThat(facturacionEnLaLista("/api/pedidos?estado=DESPACHADO&tamano=100", "$.contenido"))
                .containsAllEntriesOf(esperado);
    }

    /** De cada pedido de la lista, su "facturacion". */
    private Map<Long, Object> facturacionEnLaLista(String url, String ruta) throws Exception {
        String json = mockMvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        List<Map<String, Object>> pedidos = JsonPath.read(json, ruta);
        Map<Long, Object> facturacion = new HashMap<>();
        pedidos.forEach(p -> facturacion.put(((Number) p.get("id")).longValue(), p.get("facturacion")));
        return facturacion;
    }

    @Test
    void unaBoletaSeAnulaConLaSerieDeLasBoletas() throws Exception {
        Long pedido = despachadoDe118();
        Long boleta = numero(emitir(pedido, "BOLETA", null, "118").andExpect(status().isCreated()), "$.id");
        anular(boleta, "Error en el pedido").andExpect(jsonPath("$.numero").value("BC02-000001"))
                .andExpect(jsonPath("$.estado").value("ACEPTADO"));
        assertThat(Xml.texto(SUNAT.recibidos.getLast(), "DocumentTypeCode")).isEqualTo("03");
    }

    @Test
    void soloSeAnulaUnaVezLoQueSunatYaAcepto() throws Exception {
        anular(999_999L, "x").andExpect(status().isNotFound());
        anular(numero(factura(despachadoDe118()), "$.id"), " ").andExpect(status().isBadRequest());

        SUNAT.alEnviar = SunatDeMentira.caido();
        Long porEnviar = numero(factura(despachadoDe118()), "$.id");
        anular(porEnviar, "x").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("todavía no la acepta")));

        SUNAT.alEnviar = SunatDeMentira.rechazado(2017, "El RUC del cliente no existe");
        Long rechazada = numero(factura(despachadoDe118()), "$.id");
        anular(rechazada, "x").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("no hace falta anularla")));

        SUNAT.alEnviar = SunatDeMentira.aceptado();
        Long factura = numero(factura(despachadoDe118()), "$.id");
        Long nota = numero(anular(factura, "x").andExpect(status().isCreated()), "$.id");
        anular(factura, "otra vez").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("Ya está anulada con la nota de crédito FC02-000001")));
        anular(nota, "x").andExpect(status().isConflict());
    }

    @Test
    void mientrasLaNotaDeCreditoNoSeaAceptadaLaFacturaSigueValiendo() throws Exception {
        Long pedido = despachadoDe118();
        Long factura = numero(factura(pedido), "$.id");

        SUNAT.alEnviar = SunatDeMentira.caido();
        anular(factura, "Devolución").andExpect(jsonPath("$.estado").value("POR_ENVIAR"));
        corregirPrecio(pedido, "100").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("se está anulando con la nota de crédito FC02-000001")));
        emitir(pedido, "FACTURA", RUC_CLIENTE, "118").andExpect(status().isConflict());
        anular(factura, "otra").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("Ya se está anulando")));

        SUNAT.alEnviar = SunatDeMentira.aceptado();
        envio.enviarPendientes(); // lo que hace la app sola
        mockMvc.perform(get("/api/pedidos/{id}", pedido))
                .andExpect(jsonPath("$.facturacion.notaCredito.estado").value("ACEPTADO"));
        factura(pedido).andExpect(jsonPath("$.numero").value("F002-000002"));
    }

    @Test
    void siSunatRechazaLaNotaDeCreditoSePuedeEmitirOtra() throws Exception {
        Long pedido = despachadoDe118();
        Long factura = numero(factura(pedido), "$.id");

        SUNAT.alEnviar = SunatDeMentira.rechazado(2116, "El tipo de nota de crédito no es válido");
        anular(factura, "Devolución").andExpect(jsonPath("$.estado").value("RECHAZADO"));
        corregirPrecio(pedido, "100").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("anúlala")));

        SUNAT.alEnviar = SunatDeMentira.aceptado();
        anular(factura, "Devolución").andExpect(jsonPath("$.numero").value("FC02-000002"))
                .andExpect(jsonPath("$.estado").value("ACEPTADO"));
        corregirPrecio(pedido, "100").andExpect(status().isOk());
    }

    @Test
    void dosToquesAlaVezEmitenUnaSolaNotaDeCredito() throws Exception {
        Long pedido = despachadoDe118();
        Long factura = numero(factura(pedido), "$.id");
        Long cliente = jdbc.sql("SELECT cliente_id FROM pedido WHERE id = :id").param("id", pedido).query(Long.class)
                .single();
        TestTransaction.flagForCommit(); // las dos peticiones van en transacciones de verdad
        TestTransaction.end();
        try (var hilos = Executors.newFixedThreadPool(2)) {
            Callable<Integer> toque = () -> anular(factura, "Devolución").andReturn().getResponse().getStatus();
            List<Integer> respuestas = hilos.invokeAll(List.of(toque, toque)).stream().map(Future::resultNow).toList();
            assertThat(respuestas).containsExactlyInAnyOrder(201, 409);
            assertThat(SUNAT.recibidos).hasSize(2); // la factura y una sola nota de crédito
        } finally {
            jdbc.sql("DELETE FROM comprobante").update();
            jdbc.sql("DELETE FROM pedido WHERE id = :id").param("id", pedido).update();
            jdbc.sql("DELETE FROM cliente WHERE id = :id").param("id", cliente).update();
            jdbc.sql("UPDATE facturacion SET ruc = NULL, razon_social = NULL").update();
            jdbc.sql("UPDATE numeracion_nota SET siguiente = siguiente - 1").update();
        }
    }

    // ------------------------------------------------------------------ pantalla Facturas y descarga

    /** Una factura anulada, una boleta y una factura rechazada: la anulada y su nota se compensan. */
    private void tresComprobantes() throws Exception {
        Long anulada = numero(factura(despachadoDe118()), "$.id");
        anular(anulada, "Devolución").andExpect(status().isCreated());
        Long otro = despachado(crear("/api/clientes", """
                {"nombre": "Farmacia Modelo", "rucDni": "87654321", "porcentaje": 10, "locales": [{"direccion": "Av. Dos 2"}]}"""),
                "NOTA", "59");
        emitir(otro, "BOLETA", "87654321", "59").andExpect(status().isCreated());
        SUNAT.alEnviar = SunatDeMentira.rechazado(2017, "El RUC del cliente no existe");
        factura(despachadoDe118());
        SUNAT.alEnviar = SunatDeMentira.aceptado();
    }

    @Test
    void listaLosComprobantesDelPeriodoConLoFacturado() throws Exception {
        tresComprobantes();
        mockMvc.perform(get(URL + "/comprobantes").param("desde", "2026-06-01").param("hasta", "2026-06-30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ambiente").value("PRUEBAS"))
                .andExpect(jsonPath("$.total").value(59))
                .andExpect(jsonPath("$.igv").value(9))
                .andExpect(jsonPath("$.comprobantes.totalElementos").value(4))
                // del más reciente al más antiguo
                .andExpect(jsonPath("$.comprobantes.contenido[0].numero").value("F002-000002"))
                .andExpect(jsonPath("$.comprobantes.contenido[0].estado").value("RECHAZADO"))
                .andExpect(jsonPath("$.comprobantes.contenido[1].numero").value("B002-000001"))
                .andExpect(jsonPath("$.comprobantes.contenido[1].cliente").value("BOTICA EL EJEMPLO S.A.C."))
                .andExpect(jsonPath("$.comprobantes.contenido[2].numero").value("FC02-000001"))
                .andExpect(jsonPath("$.comprobantes.contenido[2].modifica").value("F002-000001"))
                .andExpect(jsonPath("$.comprobantes.contenido[3].numero").value("F002-000001"))
                .andExpect(jsonPath("$.comprobantes.contenido[3].anuladoCon").value("FC02-000001"));

        Map<String, Integer> encontrados = new HashMap<>();
        for (String buscar : List.of("farmacia mod", "87654321", "FC02", "F002-1", "f002 000001", "000001", "nadie")) {
            encontrados.put(buscar, ((Number) JsonPath.read(mockMvc.perform(get(URL + "/comprobantes")
                    .param("desde", "2026-06-01").param("hasta", "2026-06-30").param("buscar", buscar))
                    .andReturn().getResponse().getContentAsString(), "$.comprobantes.totalElementos")).intValue());
        }
        assertThat(encontrados).containsEntry("farmacia mod", 1).containsEntry("87654321", 1).containsEntry("FC02", 1)
                .containsEntry("F002-1", 1).containsEntry("f002 000001", 1).containsEntry("000001", 3)
                .containsEntry("nadie", 0);

        mockMvc.perform(get(URL + "/comprobantes").param("desde", "2026-06-16").param("hasta", "2026-06-30"))
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.comprobantes.contenido.length()").value(0));
        mockMvc.perform(get(URL + "/comprobantes").param("desde", "2026-06-30").param("hasta", "2026-06-01"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void descargaUnZipConElRegistroDeVentasYCadaComprobante() throws Exception {
        tresComprobantes();
        byte[] zip = mockMvc.perform(get(URL + "/comprobantes/descarga").param("desde", "2026-06-15")
                .param("hasta", "2026-06-15"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("comprobantes-2026-06-15.zip")))
                .andReturn().getResponse().getContentAsByteArray();

        Map<String, byte[]> archivos = new HashMap<>();
        try (ZipInputStream entrada = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e = entrada.getNextEntry(); e != null; e = entrada.getNextEntry()) {
                archivos.put(e.getName(), entrada.readAllBytes());
            }
        }
        assertThat(archivos.keySet()).contains("Registro de ventas.xlsx",
                "XML/20000000001-01-F002-000001.xml", "Constancias/R-20000000001-01-F002-000001.xml",
                "PDF/20000000001-01-F002-000001.pdf", "PDF/20000000001-07-FC02-000001.pdf",
                "PDF/20000000001-03-B002-000001.pdf", "XML/20000000001-01-F002-000002.xml")
                .doesNotContain("PDF/20000000001-01-F002-000002.pdf"); // la rechazada no vale: no tiene PDF
        assertThat(texto(archivos.get("PDF/20000000001-07-FC02-000001.pdf"))).contains("NOTA DE CRÉDITO");

        try (XSSFWorkbook libro = new XSSFWorkbook(new ByteArrayInputStream(archivos.get("Registro de ventas.xlsx")))) {
            XSSFSheet hoja = libro.getSheetAt(0);
            DataFormatter formato = new DataFormatter(Locale.of("es", "PE"));
            List<String> filas = new ArrayList<>();
            for (int i = 0; i <= hoja.getLastRowNum(); i++) {
                List<String> celdas = new ArrayList<>();
                if (hoja.getRow(i) != null) hoja.getRow(i).forEach(c -> celdas.add(formato.formatCellValue(c)));
                filas.add(String.join(" | ", celdas));
            }
            assertThat(String.join("\n", filas)).contains("PRUEBA - SIN VALOR LEGAL",
                    "15/06/2026 | Factura | F002-000001 | 20123456786 | BOTICA EL EJEMPLO S.A.C. | 100.00 | 18.00 | 118.00 | Anulada con FC02-000001",
                    "Nota de crédito | FC02-000001 | 20123456786 | BOTICA EL EJEMPLO S.A.C. | -100.00 | -18.00 | -118.00 | Aceptada | Anula F002-000001: Devolución",
                    "Boleta | B002-000001 | 87654321",
                    "| Rechazada (no vale) |",
                    "TOTAL (4 comprobantes) | 50.00 | 9.00 | 59.00");
        }
        mockMvc.perform(get(URL + "/comprobantes/descarga").param("desde", "2026-06-15")).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ PDF y configuración

    @Test
    void lasCuentasSalenConElLogoDelBancoOConSuNombre() throws Exception {
        Long id = numero(factura(despachadoDe118()), "$.id");
        assertThat(imagenes(pdf(id))).isEqualTo(1); // solo el QR: sin logo del negocio no sale nada en su lugar

        ResultActions r = postJson(URL + "/cuentas", """
                {"banco": "Banco Demo", "numero": "000-0000000-0-01", "cci": "002-000-000000000001-01"}""")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.cuentas[0].conLogo").value(false));
        Long cuenta = numero(r, "$.cuentas[0].id");
        try (PdfReader lector = new PdfReader(pdf(id))) {
            assertThat(new PdfTextExtractor(lector).getTextFromPage(1)).contains("Banco Demo", "(SOLES) 000-0000000-0-01",
                    "CCI: 002-000-000000000001-01").doesNotContain("LOGO");
        }

        mockMvc.perform(multipart(URL + "/cuentas/{id}/logo", cuenta).file(png())).andExpect(status().isOk())
                .andExpect(jsonPath("$.cuentas[0].conLogo").value(true));
        assertThat(imagenes(pdf(id))).isEqualTo(2);
        try (PdfReader lector = new PdfReader(pdf(id))) {
            assertThat(new PdfTextExtractor(lector).getTextFromPage(1)).doesNotContain("Banco Demo");
        }

        mockMvc.perform(delete(URL + "/cuentas/{id}/logo", cuenta)).andExpect(jsonPath("$.cuentas[0].conLogo").value(false));
        putJson(URL + "/cuentas/" + cuenta, "{\"banco\": \"Otro Banco\", \"numero\": \"1\"}")
                .andExpect(jsonPath("$.cuentas[0].banco").value("Otro Banco"));
        mockMvc.perform(delete(URL + "/cuentas/{id}", cuenta)).andExpect(jsonPath("$.cuentas.length()").value(0));
        mockMvc.perform(delete(URL + "/cuentas/{id}", cuenta)).andExpect(status().isNotFound());
    }

    @Test
    void elTotalDeUnaFacturaLargaNuncaQuedaSoloEnLaUltimaHoja() throws Exception {
        for (int productos : new int[] { 12, 17, 19, 21, 24, 40 }) {
            Long pedido = crear("/api/pedidos", """
                    {"clienteId": %d}""".formatted(cliente(null)));
            for (int i = 1; i <= productos; i++) {
                item(pedido, "Producto " + i, "10");
            }
            despachar(pedido);
            Long id = numero(emitir(pedido, "BOLETA", "12345678", productos + "0").andExpect(status().isCreated()), "$.id");
            try (PdfReader lector = new PdfReader(pdf(id))) {
                assertThat(new PdfTextExtractor(lector).getTextFromPage(lector.getNumberOfPages()))
                        .contains("Producto " + productos, "SON:", "Op. gravada", "TOTAL");
            }
        }
    }

    @Test
    void muestraHastaCuandoValeElCertificado() throws Exception {
        mockMvc.perform(get(URL)).andExpect(jsonPath("$.certificado.vence").value("2046-12-03"))
                .andExpect(jsonPath("$.certificado.problema").value(nullValue()));
    }

    @Test
    void revisaElRucYLasSeriesDeLaConfiguracion() throws Exception {
        String datos = """
                {"ruc": "%s", "razonSocial": "EMPRESA DEMO S.A.C.", "serieFactura": "%s", "serieBoleta": "B002"}""";
        putJson(URL, datos.formatted("20000000002", "F002")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("RUC")));
        putJson(URL, datos.formatted("20000000001", "X002")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores.serieFactura").exists());
        putJson(URL, datos.formatted("20000000001", "FC02")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("notas de crédito")));
        putJson(URL, """
                {"ruc": "20000000001", "razonSocial": "EMPRESA DEMO S.A.C.", "serieFactura": "F002", "serieBoleta": "B002",
                 "serieNotaFactura": "FN01", "serieNotaBoleta": "BN01"}""").andExpect(status().isOk())
                .andExpect(jsonPath("$.serieNotaFactura").value("FN01"))
                .andExpect(jsonPath("$.serieNotaBoleta").value("BN01"));
        putJson(URL, datos.formatted("20000000001", "F002")).andExpect(jsonPath("$.serieNotaFactura").value("FN01"));
    }

    // ------------------------------------------------------------------ consulta pública

    /** Sin sesión, desde esa dirección IP: el límite de intentos fallidos es por dirección. */
    private ResultActions consultar(String archivo, String ip, String numero, String fecha, String total,
            String documento) throws Exception {
        return mockMvcSinSesion.perform(get("/api/consulta/comprobante" + archivo).param("numero", numero)
                .param("fecha", fecha).param("total", total).param("documento", documento)
                .with(peticion -> {
                    peticion.setRemoteAddr(ip);
                    return peticion;
                }));
    }

    private ResultActions consultar(String ip, String numero, String fecha, String total, String documento)
            throws Exception {
        return consultar("", ip, numero, fecha, total, documento);
    }

    @Test
    void elClienteVeYDescargaSuFacturaSinCuenta() throws Exception {
        factura(despachadoDe118());
        mockMvcSinSesion.perform(get("/api/consulta")).andExpect(status().isOk())
                .andExpect(jsonPath("$.razonSocial").value("EMPRESA DEMO S.A.C."))
                .andExpect(jsonPath("$.ruc").value("20000000001"));
        consultar("10.0.0.1", "F002-000001", "2026-06-15", "118.00", RUC_CLIENTE).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.tipo").value("FACTURA"))
                .andExpect(jsonPath("$.numero").value("F002-000001"))
                .andExpect(jsonPath("$.ambiente").value("PRUEBAS"))
                .andExpect(jsonPath("$.fecha").value("2026-06-15"))
                .andExpect(jsonPath("$.cliente").value("BOTICA EL EJEMPLO S.A.C."))
                .andExpect(jsonPath("$.documento").value(RUC_CLIENTE))
                .andExpect(jsonPath("$.total").value(118))
                .andExpect(jsonPath("$.estado").value("ACEPTADO"))
                .andExpect(jsonPath("$.anuladoCon").value(nullValue()));
        // Escrito de otras formas
        consultar("10.0.0.1", " f002-1 ", "2026-06-15", "S/ 118,00", " " + RUC_CLIENTE).andExpect(status().isOk());

        byte[] pdf = consultar("/pdf", "10.0.0.1", "F002-000001", "2026-06-15", "118", RUC_CLIENTE)
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition",
                        containsString("attachment; filename=\"20000000001-01-F002-000001.pdf\"")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(texto(pdf)).contains("F002-000001", "Consúltala en:", "https://inventario-demo.onrender.com/consulta");
        String xml = consultar("/xml", "10.0.0.1", "F002-000001", "2026-06-15", "118", RUC_CLIENTE)
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("20000000001-01-F002-000001.xml")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(xml).contains("F002-000001", "SignatureValue");

        // Lo demás sigue pidiendo la sesión
        mockMvcSinSesion.perform(get(URL + "/comprobantes")).andExpect(status().isUnauthorized());
        mockMvcSinSesion.perform(get(URL)).andExpect(status().isUnauthorized());
    }

    @Test
    void siUnDatoNoCoincideNoDiceCual() throws Exception {
        factura(despachadoDe118());
        List<List<String>> distintos = List.of(
                List.of("F002-000002", "2026-06-15", "118", RUC_CLIENTE),
                List.of("B002-000001", "2026-06-15", "118", RUC_CLIENTE),
                List.of("F002-000001", "2026-06-14", "118", RUC_CLIENTE),
                List.of("F002-000001", "2026-06-15", "118.01", RUC_CLIENTE),
                List.of("F002-000001", "2026-06-15", "118", "20000000001"),
                List.of("F002-000001", "2026-06-15", "118", ""));
        for (List<String> d : distintos) {
            consultar("10.0.0.2", d.get(0), d.get(1), d.get(2), d.get(3)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.detail").value(ConsultaPublica.NO_ENCONTRADO));
        }
        // Mal escrito: se dice qué corregir
        consultar("10.0.0.2", "123", "2026-06-15", "118", RUC_CLIENTE).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("F002-000123")));
        consultar("10.0.0.2", "F002-1", "", "118", RUC_CLIENTE).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("fecha")));
        consultar("10.0.0.2", "F002-1", "2026-06-15", "cero", RUC_CLIENTE).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("total")));
        consultar("10.0.0.2", "F002-1", "2026-06-15", "118", "2012345678").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("11 números")));
        consultar("10.0.0.2", "F002-1", "2026-06-15", "118", "20123456787").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("no es válido")));
    }

    @Test
    void unaBoletaSinDocumentoSeConsultaConElDocumentoVacio() throws Exception {
        emitir(despachadoDe118(), "BOLETA", null, "118").andExpect(status().isCreated());
        consultar("10.0.0.3", "B002-000001", "2026-06-15", "118", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("BOLETA"))
                .andExpect(jsonPath("$.documento").value(nullValue()));
        consultar("10.0.0.3", "B002-000001", "2026-06-15", "118", "87654321").andExpect(status().isNotFound());
    }

    @Test
    void laAnuladaDiceConQueNotaDeCreditoYLaNotaQueAnula() throws Exception {
        anular(numero(factura(despachadoDe118()), "$.id"), "Devolución").andExpect(status().isCreated());
        consultar("10.0.0.4", "F002-000001", "2026-06-15", "118", RUC_CLIENTE).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ACEPTADO"))
                .andExpect(jsonPath("$.anuladoCon").value("FC02-000001"))
                .andExpect(jsonPath("$.anuladoEl").value("2026-06-15"));
        consultar("10.0.0.4", "FC02-000001", "2026-06-15", "118", RUC_CLIENTE).andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("NOTA_CREDITO"))
                .andExpect(jsonPath("$.modifica").value("F002-000001"));
    }

    @Test
    void unaRechazadaNoSeEncuentra() throws Exception {
        SUNAT.alEnviar = SunatDeMentira.rechazado(2017, "El RUC del cliente no existe");
        factura(despachadoDe118()).andExpect(jsonPath("$.estado").value("RECHAZADO"));
        consultar("10.0.0.5", "F002-000001", "2026-06-15", "118", RUC_CLIENTE).andExpect(status().isNotFound());
    }

    @Test
    void trasMuchosIntentosFallidosHayQueEsperar() throws Exception {
        factura(despachadoDe118());
        for (int i = 0; i < LimiteDeConsultas.FALLOS_POR_PERSONA; i++) {
            consultar("10.0.0.6", "F002-000001", "2026-06-15", "1" + i, RUC_CLIENTE).andExpect(status().isNotFound());
        }
        // Aunque ahora acierte, espera; desde otra conexión, no
        consultar("10.0.0.6", "F002-000001", "2026-06-15", "118", RUC_CLIENTE).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail", containsString("Espera 15 minutos")));
        consultar("/pdf", "10.0.0.6", "F002-000001", "2026-06-15", "118", RUC_CLIENTE)
                .andExpect(status().isTooManyRequests());
        consultar("10.0.0.7", "F002-000001", "2026-06-15", "118", RUC_CLIENTE).andExpect(status().isOk());
    }

    private static MockMultipartFile png() throws IOException {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(120, 40, BufferedImage.TYPE_INT_RGB), "png", salida);
        return new MockMultipartFile("archivo", "banco.png", "image/png", salida.toByteArray());
    }

    private static int imagenes(byte[] pdf) throws IOException {
        try (PdfReader lector = new PdfReader(pdf)) {
            PdfDictionary objetos = lector.getPageN(1).getAsDict(PdfName.RESOURCES).getAsDict(PdfName.XOBJECT);
            return objetos == null ? 0 : objetos.size();
        }
    }
}

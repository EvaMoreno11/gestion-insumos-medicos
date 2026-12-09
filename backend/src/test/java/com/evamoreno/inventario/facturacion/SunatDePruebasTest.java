package com.evamoreno.inventario.facturacion;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.w3c.dom.Document;

import com.evamoreno.inventario.facturacion.ClienteSunat.Respuesta;
import com.evamoreno.inventario.facturacion.DatosComprobante.Emisor;
import com.evamoreno.inventario.facturacion.DatosComprobante.Linea;
import com.evamoreno.inventario.facturacion.DatosComprobante.Receptor;
import com.evamoreno.inventario.facturacion.DatosComprobante.Referencia;

/**
 * Envía comprobantes inventados al ambiente de pruebas de SUNAT (sin valor legal) y exige que los acepte sin
 * observaciones. Necesita internet y que SUNAT esté disponible, así que no corre con las demás pruebas:
 *
 * <pre>SUNAT_PRUEBAS=1 ./mvnw test -Dtest=SunatDePruebasTest</pre>
 */
@EnabledIfEnvironmentVariable(named = "SUNAT_PRUEBAS", matches = "1")
class SunatDePruebasTest {

    private static final String RUC = "20000000001";
    private static final Emisor EMISOR = new Emisor(RUC, "EMPRESA DEMO S.A.C.", "Insumos Demo", "Av. Principal 123, Lima");
    private static final Receptor BOTICA = new Receptor(RUC, "BOTICA EL EJEMPLO S.A.C.", "Av. Central 789, Lima");
    private static final ZoneId LIMA = ZoneId.of("America/Lima");

    private final ClienteSunat sunat = new ClienteSunat("https://e-beta.sunat.gob.pe/ol-ti-itcpfegem-beta/billService",
            null, "MODDATOS", "moddatos", Duration.ofSeconds(60));
    private int numero = (int) (System.currentTimeMillis() / 1000 % 900_000);

    private record Venta(int cantidad, String precio) {
    }

    @TestFactory
    List<DynamicTest> aceptaSinObservaciones() {
        LocalDate hoy = LocalDate.now(LIMA);
        List<Venta> una = List.of(new Venta(10, "18.50"));
        List<DynamicTest> casos = new ArrayList<>();
        casos.add(caso("factura al contado", TipoComprobante.FACTURA, null, BOTICA, "Caja", una));
        casos.add(caso("factura al crédito", TipoComprobante.FACTURA, hoy.plusDays(30), BOTICA, "Caja", una));
        casos.add(caso("factura sin dirección", TipoComprobante.FACTURA, null,
                new Receptor(RUC, "BOTICA & CÍA <ÑANDÚ>", null), "Unidad", List.of(new Venta(1, "0.10"))));
        casos.add(caso("boleta con DNI", TipoComprobante.BOLETA, null,
                new Receptor("12345678", "LUIS EJEMPLO DÍAZ", null), "Unidad", una));
        casos.add(caso("boleta con RUC", TipoComprobante.BOLETA, null, BOTICA, "Unidad", una));
        casos.add(caso("boleta sin documento", TipoComprobante.BOLETA, null,
                new Receptor(null, "CLIENTES VARIOS", null), "Unidad", una));
        for (String unidad : List.of("Unidad", "Caja", "Paquete", "Bolsa", "Docena", "Pares", "Ciento", "Kit", "Juego",
                "Tira", "Display", "Blister", "Frasco", "Rollo")) {
            casos.add(caso("unidad " + unidad, TipoComprobante.FACTURA, null, BOTICA, unidad,
                    List.of(new Venta(7, "3.33"))));
        }
        List<Venta> muchas = new ArrayList<>();
        for (int i = 1; i <= 120; i++) { // precios que al quitarles el IGV no dan exacto
            muchas.add(new Venta(1 + i % 13, new BigDecimal("0.07").multiply(new BigDecimal(i)).toPlainString()));
        }
        casos.add(caso("factura de 120 productos", TipoComprobante.FACTURA, hoy.plusDays(15), BOTICA, "Unidad", muchas));
        casos.add(anulada("nota de crédito de una factura al crédito", TipoComprobante.FACTURA, hoy.plusDays(30), BOTICA));
        casos.add(anulada("nota de crédito de una boleta con DNI", TipoComprobante.BOLETA, null,
                new Receptor("12345678", "LUIS EJEMPLO DÍAZ", null)));
        casos.add(anulada("nota de crédito de una boleta sin documento", TipoComprobante.BOLETA, null,
                new Receptor(null, "CLIENTES VARIOS", null)));
        return casos;
    }

    private DynamicTest caso(String nombre, TipoComprobante tipo, LocalDate vence, Receptor receptor, String unidad,
            List<Venta> ventas) {
        DatosComprobante datos = datos(tipo, vence, receptor, unidad, ventas);
        return DynamicTest.dynamicTest(nombre, () -> enviar(nombre, datos));
    }

    /** Emite una factura o boleta y después la nota de crédito que la anula: SUNAT debe aceptar las dos. */
    private DynamicTest anulada(String nombre, TipoComprobante tipo, LocalDate vence, Receptor receptor) {
        DatosComprobante original = datos(tipo, vence, receptor, "Caja", List.of(new Venta(10, "18.50"),
                new Venta(3, "2.35")));
        DatosComprobante nota = new DatosComprobante(TipoComprobante.NOTA_CREDITO,
                tipo == TipoComprobante.FACTURA ? "FC02" : "BC02", ++numero, LocalDate.now(LIMA), LocalTime.now(LIMA),
                null, EMISOR, receptor, original.lineas(), original.gravada(), original.igv(), original.total(),
                new Referencia(tipo, original.codigo(), original.fecha(), "El cliente devolvió el pedido"));
        return DynamicTest.dynamicTest(nombre, () -> {
            enviar(nombre + " (original)", original);
            enviar(nombre, nota);
        });
    }

    private DatosComprobante datos(TipoComprobante tipo, LocalDate vence, Receptor receptor, String unidad,
            List<Venta> ventas) {
        List<BigDecimal> totales = ventas.stream()
                .map(v -> new BigDecimal(v.precio()).multiply(new BigDecimal(v.cantidad()))).toList();
        DesgloseIgv igv = DesgloseIgv.de(totales);
        List<Linea> lineas = new ArrayList<>();
        for (int i = 0; i < ventas.size(); i++) {
            lineas.add(new Linea("PRODUCTO DE PRUEBA " + (i + 1) + " LOTE: A-" + i + " VCTO: 06/2029", unidad,
                    ventas.get(i).cantidad(), new BigDecimal(ventas.get(i).precio()), igv.valores().get(i),
                    totales.get(i)));
        }
        return new DatosComprobante(tipo, tipo == TipoComprobante.FACTURA ? "F002" : "B002", ++numero,
                LocalDate.now(LIMA), LocalTime.now(LIMA), vence, EMISOR, receptor, lineas, igv.gravada(), igv.igv(),
                igv.gravada().add(igv.igv()));
    }

    private void enviar(String nombre, DatosComprobante datos) throws Exception {
        Thread.sleep(3000); // si llegan muy seguidos, el servidor de pruebas responde 401
        Document xml = ComprobanteXml.generar(datos);
        certificado().firmar(xml);
        Respuesta respuesta = sunat.enviar(RUC, datos.tipo(), datos.serie(), datos.numero(), Xml.escribir(xml), false);
        System.out.println("SUNAT | " + nombre + " | " + switch (respuesta) {
            case Respuesta.Aceptado a -> "ACEPTADO " + a.mensaje() + " " + a.observaciones();
            case Respuesta.Rechazado r -> "RECHAZADO " + r.codigo() + " " + r.mensaje();
            case Respuesta.SinRespuesta s -> "SIN RESPUESTA " + s.motivo();
        });
        assertThat(respuesta).isInstanceOfSatisfying(Respuesta.Aceptado.class,
                a -> assertThat(a.observaciones()).isEmpty());
    }

    private static FirmaDigital certificado() throws IOException {
        try (var archivo = SunatDePruebasTest.class.getResourceAsStream("/sunat/certificado-de-prueba.p12")) {
            return FirmaDigital.de(archivo.readAllBytes(), "prueba123");
        }
    }
}

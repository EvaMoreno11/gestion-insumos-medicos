package com.evamoreno.inventario.pedido;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

/** Cómo se reparte la nota en las hojas: el total nunca queda solo en la última. */
class NotaPedidoPdfTest {

    private static final String[] NOMBRES = { "AGUJAS DESCARTABLES 22 X 1 1/2",
            "JERINGA ESTÉRIL DESC. 5 ML C/AGUJA 21G X 1 1/2", "GLICERINA X 30 ML", "VENDA ELÁSTICA 2 PULG X 5 YDS",
            "ALCOHOL PURO 96 GRADOS X 1 LITRO", "HOJAS DE BISTURÍ N 11" };
    private static final Pattern LOTE = Pattern.compile("L\\d{4}");

    @Test
    void elTotalNuncaQuedaSoloEnLaUltimaHoja() throws IOException {
        byte[] logo = logo();
        for (int productos = 1; productos <= 100; productos++) {
            revisar(nota(productos, 1, logo));
            revisar(soloTabla(productos, 1));
        }
    }

    @Test
    void siJuntarLasFilasNoAlcanzaLasDosUltimasPasanConElTotal() throws IOException {
        // Con filas muy altas, juntarlas casi no ahorra espacio
        boolean pasaronDos = false;
        for (int repetir = 2; repetir <= 14; repetir++) {
            for (int productos = 1; productos <= 30; productos++) {
                List<List<String>> hojas = revisar(soloTabla(productos, repetir));
                pasaronDos |= hojas.size() > 1 && hojas.getLast().size() == 2;
            }
        }
        assertThat(pasaronDos).isTrue();
    }

    @Test
    void juntaLasFilasParaAhorrarUnaHoja() throws IOException {
        // Con las filas de siempre entran 31 productos de un renglón en la primera hoja; juntándolas, más
        int enUnaHoja = 0;
        while (revisar(nota(enUnaHoja + 1, 0, null)).size() == 1) {
            enUnaHoja++;
        }
        assertThat(enUnaHoja).isGreaterThan(34);
    }

    // ------------------------------------------------------------------ ayudas

    /** Revisa que estén todas las filas, en orden, y que la última hoja tenga productos y el total. Devuelve los lotes por hoja. */
    private static List<List<String>> revisar(NotaPedido nota) throws IOException {
        List<List<String>> hojas = new ArrayList<>();
        try (PdfReader lector = new PdfReader(NotaPedidoPdf.generar(nota))) {
            PdfTextExtractor extractor = new PdfTextExtractor(lector);
            for (int i = 1; i <= lector.getNumberOfPages(); i++) {
                String texto = extractor.getTextFromPage(i);
                hojas.add(LOTE.matcher(texto).results().map(MatchResult::group).toList());
                assertThat(texto.contains("TOTAL S/")).isEqualTo(i == lector.getNumberOfPages());
            }
        }
        assertThat(hojas).as("%d productos", nota.filas().size()).noneMatch(List::isEmpty);
        assertThat(hojas.stream().flatMap(List::stream).toList())
                .isEqualTo(nota.filas().stream().map(NotaPedido.Fila::lote).toList());
        return hojas;
    }

    private static NotaPedido nota(int productos, int repetir, byte[] logo) {
        return new NotaPedido("Insumos Demo", "Av. Principal 123, Lima", "900 000 000", "0001-000001", "Botica El Sol",
                "20123456789", "Principal", "Av. Uno 1, Lima", "Ana", LocalDate.of(2026, 6, 15),
                filas(productos, repetir), new BigDecimal(productos), "nota", false, false, NotaPedido.Hoja.NOTA, logo);
    }

    private static NotaPedido soloTabla(int productos, int repetir) {
        return NotaPedido.soloTabla(filas(productos, repetir), new BigDecimal(productos), "tabla", false,
                NotaPedido.Hoja.NOTA);
    }

    /** @param repetir cuántas veces se repite el nombre, para filas más altas; 0 = nombre de un renglón */
    private static List<NotaPedido.Fila> filas(int productos, int repetir) {
        List<NotaPedido.Fila> filas = new ArrayList<>();
        for (int i = 1; i <= productos; i++) {
            String nombre = repetir == 0 ? "GASA" : (NOMBRES[i % NOMBRES.length] + " ").repeat(repetir).strip();
            filas.add(new NotaPedido.Fila(i, nombre, "Unidad", "MARCA A", "L%04d".formatted(i), "06/2028", 1,
                    BigDecimal.ONE, BigDecimal.ONE));
        }
        return filas;
    }

    private static byte[] logo() throws IOException {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(250, 110, BufferedImage.TYPE_INT_RGB), "png", salida);
        return salida.toByteArray();
    }
}

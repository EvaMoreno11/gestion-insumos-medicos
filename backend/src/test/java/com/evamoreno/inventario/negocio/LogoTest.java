package com.evamoreno.inventario.negocio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfDictionary;
import org.openpdf.text.pdf.PdfName;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import com.evamoreno.inventario.IntegracionTest;

/** Logo del negocio: se sube en Configuración y sale en la nota, la cotización y el catálogo, pero no en lo demás. */
class LogoTest extends IntegracionTest {

    private static final String LOGO = "/api/negocio/logo";

    @Test
    void seSubeReducidoSeCambiaYSeQuita() throws Exception {
        mockMvc.perform(get(LOGO)).andExpect(status().isNoContent());

        subir(imagen("png", 3000, 1000, BufferedImage.TYPE_INT_ARGB)).andExpect(status().isNoContent());
        BufferedImage guardado = logoGuardado();
        assertThat(guardado.getWidth()).isEqualTo(900);
        assertThat(guardado.getHeight()).isEqualTo(300);
        assertThat(guardado.getColorModel().hasAlpha()).isTrue(); // el fondo transparente se conserva

        subir(imagen("jpg", 250, 84, BufferedImage.TYPE_INT_RGB)).andExpect(status().isNoContent()); // reemplaza; no se agranda
        assertThat(logoGuardado().getWidth()).isEqualTo(250);

        mockMvc.perform(delete(LOGO)).andExpect(status().isNoContent());
        mockMvc.perform(get(LOGO)).andExpect(status().isNoContent()).andExpect(content().string(""));
    }

    @Test
    void soloAceptaImagenesPngOJpg() throws Exception {
        for (byte[] archivo : new byte[][] { "esto no es una imagen".getBytes(), {},
                imagen("gif", 50, 50, BufferedImage.TYPE_INT_RGB) }) {
            subir(archivo).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail", containsString("PNG o JPG")));
        }
        mockMvc.perform(get(LOGO)).andExpect(status().isNoContent());
    }

    @Test
    void saleEnLaNotaLaCotizacionYElCatalogoPeroNoEnSoloTablaNiEnAlistar() throws Exception {
        Long cliente = crear("/api/clientes", """
                {"nombre": "Botica El Sol", "porcentaje": 10, "locales": [{"direccion": "Av. Uno 1"}]}""");
        String pedido = "/api/pedidos/" + pedido(cliente, "NOTA");
        String soloTabla = "/api/pedidos/" + pedido(cliente, "SOLO_TABLA");
        assertThat(imagenes(pedido + "/nota.pdf")).isZero(); // todavía sin logo

        subir(imagen("png", 250, 84, BufferedImage.TYPE_INT_RGB)).andExpect(status().isNoContent());
        assertThat(imagenes(pedido + "/nota.pdf")).isEqualTo(1);
        assertThat(imagenes(pedido + "/cotizacion.pdf")).isEqualTo(1);
        assertThat(imagenes("/api/exportar/catalogo.pdf")).isEqualTo(1);
        assertThat(imagenes(pedido + "/alistar.pdf")).isZero();
        assertThat(imagenes(soloTabla + "/nota.pdf")).isZero();
        assertThat(imagenes(soloTabla + "/cotizacion.pdf")).isZero();
    }

    @Test
    void unaNotaLargaRepiteLosTitulosEnCadaHojaYElTotalVaAlFinal() throws Exception {
        Long cliente = crear("/api/clientes", """
                {"nombre": "Botica El Sol", "porcentaje": 10}""");
        Long pedido = pedido(cliente, "NOTA");
        for (int i = 2; i <= 60; i++) {
            item(pedido, i);
        }
        try (PdfReader lector = new PdfReader(pdf("/api/pedidos/" + pedido + "/nota.pdf"))) {
            assertThat(lector.getNumberOfPages()).isEqualTo(2);
            PdfTextExtractor texto = new PdfTextExtractor(lector);
            assertThat(texto.getTextFromPage(1)).contains("NOTA DE PEDIDO", "DESCRIPCIÓN", "Producto 1")
                    .doesNotContain("TOTAL S/");
            assertThat(texto.getTextFromPage(2)).contains("DESCRIPCIÓN", "Producto 60", "TOTAL S/", "600.00")
                    .doesNotContain("NOTA DE PEDIDO");
        }
    }

    // ------------------------------------------------------------------ ayudas

    private Long pedido(Long cliente, String documento) throws Exception {
        Long pedido = crear("/api/pedidos", """
                {"clienteId": %d, "documento": "%s"}""".formatted(cliente, documento));
        item(pedido, 1);
        return pedido;
    }

    private void item(Long pedido, int numero) throws Exception {
        mockMvc.perform(post("/api/pedidos/{id}/items", pedido).contentType(MediaType.APPLICATION_JSON).content("""
                {"descripcion": "Producto %d", "presentacion": "Unidad", "cantidad": 1, "precio": 10}""".formatted(numero)))
                .andExpect(status().isOk());
    }

    private ResultActions subir(byte[] archivo) throws Exception {
        return mockMvc.perform(multipart(LOGO).file(new MockMultipartFile("archivo", "logo.png", "image/png", archivo)));
    }

    private static byte[] imagen(String formato, int ancho, int alto, int tipo) throws IOException {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        assertThat(ImageIO.write(new BufferedImage(ancho, alto, tipo), formato, salida)).isTrue();
        return salida.toByteArray();
    }

    private BufferedImage logoGuardado() throws Exception {
        return ImageIO.read(new ByteArrayInputStream(mockMvc.perform(get(LOGO)).andExpect(status().isOk())
                .andExpect(content().contentType("image/png")).andReturn().getResponse().getContentAsByteArray()));
    }

    private byte[] pdf(String url) throws Exception {
        return mockMvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
    }

    /** Cuántas imágenes tiene la primera página. */
    private int imagenes(String url) throws Exception {
        try (PdfReader lector = new PdfReader(pdf(url))) {
            PdfDictionary imagenes = lector.getPageN(1).getAsDict(PdfName.RESOURCES).getAsDict(PdfName.XOBJECT);
            if (imagenes == null) {
                return 0;
            }
            int total = 0;
            for (PdfName nombre : imagenes.getKeys()) {
                if (PdfName.IMAGE.equals(imagenes.getAsStream(nombre).getAsName(PdfName.SUBTYPE))) {
                    total++;
                }
            }
            return total;
        }
    }
}

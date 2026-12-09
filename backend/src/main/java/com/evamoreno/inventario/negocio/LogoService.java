package com.evamoreno.inventario.negocio;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.evamoreno.inventario.common.SolicitudInvalidaException;

/**
 * Logo del negocio para los documentos (nota de pedido, cotización y catálogo). Se sube desde la app y vive en la
 * base de datos: nunca está en el código. Se guarda como PNG, reducido a lo que hace falta para imprimirlo bien.
 */
@Service
@Transactional
public class LogoService {

    /** En la hoja ocupa 4.7 cm de ancho como máximo: con 900 px se imprime nítido. */
    private static final int ANCHO_MAXIMO = 900;
    private static final int ALTO_MAXIMO = 450;
    /** Una foto de celular tiene 12 a 48 megapíxeles; más que eso podría agotar la memoria del servidor. */
    private static final long PIXELES_MAXIMOS = 50_000_000;

    private final JdbcClient jdbc;

    public LogoService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return el logo en PNG; null si no hay */
    @Transactional(readOnly = true)
    public byte[] obtener() {
        return jdbc.sql("SELECT imagen FROM negocio_logo").query((rs, n) -> rs.getBytes("imagen")).optional().orElse(null);
    }

    /** Guarda el logo (PNG o JPG); reemplaza al anterior. */
    public void guardar(byte[] archivo) {
        jdbc.sql("""
                INSERT INTO negocio_logo (imagen) VALUES (:imagen)
                ON CONFLICT (id) DO UPDATE SET imagen = excluded.imagen, actualizado_en = now()""")
                .param("imagen", preparar(archivo))
                .update();
    }

    public void quitar() {
        jdbc.sql("DELETE FROM negocio_logo").update();
    }

    // ------------------------------------------------------------------ imagen

    private static byte[] preparar(byte[] archivo) {
        try {
            BufferedImage imagen = reducir(leer(archivo));
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(imagen, "png", png);
            return png.toByteArray();
        } catch (IOException | IllegalArgumentException e) { // dañada o de un tipo que Java no lee (p. ej. CMYK)
            throw noSeLee();
        }
    }

    /** Lee solo PNG y JPG. Si es muy grande, se salta píxeles al leer para no llenar la memoria. */
    private static BufferedImage leer(byte[] archivo) throws IOException {
        try (ImageInputStream entrada = ImageIO.createImageInputStream(new ByteArrayInputStream(archivo))) {
            Iterator<ImageReader> lectores = ImageIO.getImageReaders(entrada);
            if (!lectores.hasNext()) {
                throw noSeLee();
            }
            ImageReader lector = lectores.next();
            try {
                String formato = lector.getFormatName();
                if (!formato.equalsIgnoreCase("png") && !formato.equalsIgnoreCase("jpeg")) {
                    throw noSeLee();
                }
                lector.setInput(entrada, true, true);
                int ancho = lector.getWidth(0);
                int alto = lector.getHeight(0);
                if ((long) ancho * alto > PIXELES_MAXIMOS) {
                    throw new SolicitudInvalidaException("La imagen es demasiado grande: usa una de hasta 50 megapíxeles");
                }
                int paso = Math.max(1, Math.max(ancho / (2 * ANCHO_MAXIMO), alto / (2 * ALTO_MAXIMO)));
                ImageReadParam opciones = lector.getDefaultReadParam();
                opciones.setSourceSubsampling(paso, paso, 0, 0);
                return lector.read(0, opciones);
            } finally {
                lector.dispose();
            }
        }
    }

    private static BufferedImage reducir(BufferedImage imagen) {
        double escala = Math.min(1, Math.min((double) ANCHO_MAXIMO / imagen.getWidth(),
                (double) ALTO_MAXIMO / imagen.getHeight()));
        int ancho = Math.max(1, (int) Math.round(imagen.getWidth() * escala));
        int alto = Math.max(1, (int) Math.round(imagen.getHeight() * escala));
        BufferedImage reducida = new BufferedImage(ancho, alto,
                imagen.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D lienzo = reducida.createGraphics();
        lienzo.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        lienzo.drawImage(imagen, 0, 0, ancho, alto, null);
        lienzo.dispose();
        return reducida;
    }

    private static SolicitudInvalidaException noSeLee() {
        return new SolicitudInvalidaException("No se pudo leer la imagen: sube el logo en PNG o JPG");
    }
}

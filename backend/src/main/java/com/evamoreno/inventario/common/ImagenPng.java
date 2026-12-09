package com.evamoreno.inventario.common;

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

/** Prepara una imagen subida desde la app (el logo del negocio o el de un banco) para imprimirla en los PDF. */
public final class ImagenPng {

    /** Una foto de celular tiene 12 a 48 megapíxeles; más que eso podría agotar la memoria del servidor. */
    private static final long PIXELES_MAXIMOS = 50_000_000;

    private ImagenPng() {
    }

    /** @return la imagen (PNG o JPG) en PNG, reducida para que no pase de ese tamaño; no se agranda */
    public static byte[] reducida(byte[] archivo, int anchoMaximo, int altoMaximo) {
        try {
            BufferedImage imagen = reducir(leer(archivo, anchoMaximo, altoMaximo), anchoMaximo, altoMaximo);
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(imagen, "png", png);
            return png.toByteArray();
        } catch (IOException | IllegalArgumentException e) { // dañada o de un tipo que Java no lee (p. ej. CMYK)
            throw noSeLee();
        }
    }

    /** Lee solo PNG y JPG. Si es muy grande, se salta píxeles al leer para no llenar la memoria. */
    private static BufferedImage leer(byte[] archivo, int anchoMaximo, int altoMaximo) throws IOException {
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
                int paso = Math.max(1, Math.max(ancho / (2 * anchoMaximo), alto / (2 * altoMaximo)));
                ImageReadParam opciones = lector.getDefaultReadParam();
                opciones.setSourceSubsampling(paso, paso, 0, 0);
                return lector.read(0, opciones);
            } finally {
                lector.dispose();
            }
        }
    }

    private static BufferedImage reducir(BufferedImage imagen, int anchoMaximo, int altoMaximo) {
        double escala = Math.min(1, Math.min((double) anchoMaximo / imagen.getWidth(),
                (double) altoMaximo / imagen.getHeight()));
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
        return new SolicitudInvalidaException("No se pudo leer la imagen: sube una en PNG o JPG");
    }
}

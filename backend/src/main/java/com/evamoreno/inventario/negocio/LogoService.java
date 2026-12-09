package com.evamoreno.inventario.negocio;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.evamoreno.inventario.common.ImagenPng;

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
                .param("imagen", ImagenPng.reducida(archivo, ANCHO_MAXIMO, ALTO_MAXIMO))
                .update();
    }

    public void quitar() {
        jdbc.sql("DELETE FROM negocio_logo").update();
    }
}

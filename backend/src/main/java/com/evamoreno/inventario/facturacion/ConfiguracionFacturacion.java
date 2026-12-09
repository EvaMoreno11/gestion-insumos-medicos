package com.evamoreno.inventario.facturacion;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.evamoreno.inventario.common.ImagenPng;
import com.evamoreno.inventario.common.RecursoNoEncontradoException;
import com.evamoreno.inventario.common.SolicitudInvalidaException;
import com.evamoreno.inventario.common.TextoBusqueda;
import com.evamoreno.inventario.facturacion.FacturacionDto.Configuracion;
import com.evamoreno.inventario.facturacion.FacturacionDto.ConfiguracionRequest;
import com.evamoreno.inventario.facturacion.FacturacionDto.Cuenta;
import com.evamoreno.inventario.facturacion.FacturacionDto.CuentaRequest;
import com.evamoreno.inventario.facturacion.FacturacionDto.Emisor;

/**
 * Los datos con los que se factura y las cuentas bancarias que salen al final de la factura. Se escriben desde la app y
 * viven en la base de datos: nunca están en el código.
 */
@Service
@Transactional
class ConfiguracionFacturacion {

    // En la hoja, el logo de un banco mide unos 2.5 x 0.7 cm
    private static final int LOGO_ANCHO = 450;
    private static final int LOGO_ALTO = 150;

    private final JdbcClient jdbc;
    private final ConexionSunat sunat;

    ConfiguracionFacturacion(JdbcClient jdbc, ConexionSunat sunat) {
        this.jdbc = jdbc;
        this.sunat = sunat;
    }

    @Transactional(readOnly = true)
    public Configuracion obtener() {
        return leer("");
    }

    /** Para la página pública de consulta: no trae nada más. */
    @Transactional(readOnly = true)
    public Emisor emisor() {
        return jdbc.sql("SELECT razon_social, ruc FROM facturacion")
                .query((rs, fila) -> new Emisor(rs.getString("razon_social"), rs.getString("ruc"))).single();
    }

    /** Además la bloquea hasta que termine la transacción: así dos facturas no toman el mismo número. */
    Configuracion bloquear() {
        return leer(" FOR UPDATE");
    }

    private Configuracion leer(String modo) {
        List<Cuenta> cuentas = jdbc.sql("""
                SELECT id, banco, numero, cci, logo IS NOT NULL AS con_logo FROM cuenta_bancaria ORDER BY id""")
                .query((rs, fila) -> new Cuenta(rs.getLong("id"), rs.getString("banco"), rs.getString("numero"),
                        rs.getString("cci"), rs.getBoolean("con_logo")))
                .list();
        return jdbc.sql("SELECT * FROM facturacion" + modo)
                .query((rs, fila) -> new Configuracion(sunat.ambiente(), sunat.certificado(), rs.getString("ruc"),
                        rs.getString("razon_social"), rs.getString("descripcion"), rs.getString("correo"),
                        rs.getString("serie_factura"), rs.getString("serie_boleta"), rs.getString("serie_nota_factura"),
                        rs.getString("serie_nota_boleta"), cuentas))
                .single();
    }

    public Configuracion guardar(ConfiguracionRequest r) {
        if (!DocumentoIdentidad.esRuc(r.ruc().strip())) {
            throw new SolicitudInvalidaException("El RUC no es válido: revisa los números");
        }
        Configuracion actual = bloquear();
        String notaFactura = r.serieNotaFactura() != null ? r.serieNotaFactura() : actual.serieNotaFactura();
        String notaBoleta = r.serieNotaBoleta() != null ? r.serieNotaBoleta() : actual.serieNotaBoleta();
        if (notaFactura.equals(r.serieFactura()) || notaBoleta.equals(r.serieBoleta())) {
            throw new SolicitudInvalidaException(
                    "Las notas de crédito necesitan su propia serie, distinta de la de las facturas y boletas");
        }
        jdbc.sql("""
                UPDATE facturacion SET ruc = :ruc, razon_social = :razonSocial, descripcion = :descripcion,
                    correo = :correo, serie_factura = :serieFactura, serie_boleta = :serieBoleta,
                    serie_nota_factura = :notaFactura, serie_nota_boleta = :notaBoleta""")
                .param("ruc", r.ruc().strip()).param("razonSocial", TextoBusqueda.limpiar(r.razonSocial()))
                .param("descripcion", limpiar(r.descripcion())).param("correo", limpiar(r.correo()))
                .param("serieFactura", r.serieFactura()).param("serieBoleta", r.serieBoleta())
                .param("notaFactura", notaFactura).param("notaBoleta", notaBoleta).update();
        return obtener();
    }

    // ------------------------------------------------------------------ cuentas bancarias

    public Configuracion agregarCuenta(CuentaRequest r) {
        jdbc.sql("INSERT INTO cuenta_bancaria (banco, numero, cci) VALUES (:banco, :numero, :cci)")
                .param("banco", TextoBusqueda.limpiar(r.banco())).param("numero", TextoBusqueda.limpiar(r.numero()))
                .param("cci", limpiar(r.cci())).update();
        return obtener();
    }

    public Configuracion cambiarCuenta(Long id, CuentaRequest r) {
        exigir(id, jdbc.sql("UPDATE cuenta_bancaria SET banco = :banco, numero = :numero, cci = :cci WHERE id = :id")
                .param("banco", TextoBusqueda.limpiar(r.banco())).param("numero", TextoBusqueda.limpiar(r.numero()))
                .param("cci", limpiar(r.cci())).param("id", id).update());
        return obtener();
    }

    public Configuracion quitarCuenta(Long id) {
        exigir(id, jdbc.sql("DELETE FROM cuenta_bancaria WHERE id = :id").param("id", id).update());
        return obtener();
    }

    /** @return el logo del banco en PNG; null si no tiene */
    @Transactional(readOnly = true)
    public byte[] logo(Long id) {
        return jdbc.sql("SELECT logo FROM cuenta_bancaria WHERE id = :id AND logo IS NOT NULL").param("id", id)
                .query((rs, fila) -> rs.getBytes("logo")).optional().orElse(null);
    }

    /** @param archivo PNG o JPG; null = quitarlo (sale el nombre del banco) */
    public Configuracion cambiarLogo(Long id, byte[] archivo) {
        exigir(id, jdbc.sql("UPDATE cuenta_bancaria SET logo = :logo WHERE id = :id")
                .param("logo", archivo == null ? null : ImagenPng.reducida(archivo, LOGO_ANCHO, LOGO_ALTO))
                .param("id", id).update());
        return obtener();
    }

    private static void exigir(Long id, int filas) {
        if (filas == 0) {
            throw new RecursoNoEncontradoException("No existe la cuenta bancaria con id " + id);
        }
    }

    static String limpiar(String texto) {
        return texto == null || texto.isBlank() ? null : TextoBusqueda.limpiar(texto);
    }
}

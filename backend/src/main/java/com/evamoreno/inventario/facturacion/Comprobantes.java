package com.evamoreno.inventario.facturacion;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.evamoreno.inventario.common.ConflictoException;
import com.evamoreno.inventario.common.RecursoNoEncontradoException;
import com.evamoreno.inventario.facturacion.ClienteSunat.Respuesta;
import com.evamoreno.inventario.facturacion.DatosComprobante.Emisor;
import com.evamoreno.inventario.facturacion.DatosComprobante.Linea;
import com.evamoreno.inventario.facturacion.DatosComprobante.Receptor;
import com.evamoreno.inventario.facturacion.FacturacionDto.Comprobante;
import com.evamoreno.inventario.facturacion.FacturacionDto.DelPedido;

/** Las facturas y boletas guardadas. Las del ambiente de pruebas no cuentan cuando se pasa a producción. */
@Repository
public class Comprobantes {

    private final JdbcClient jdbc;
    private final ConexionSunat sunat;
    private final Clock clock;

    Comprobantes(JdbcClient jdbc, ConexionSunat sunat, Clock clock) {
        this.jdbc = jdbc;
        this.sunat = sunat;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ para los pedidos

    /** @return null si la facturación está apagada */
    public DelPedido delPedido(Long pedidoId) {
        Ambiente ambiente = sunat.ambiente();
        if (ambiente == Ambiente.APAGADO) {
            return null;
        }
        return new DelPedido(ambiente, jdbc.sql("""
                SELECT id, tipo, serie, numero, emitido_en, total, estado, mensaje FROM comprobante
                WHERE pedido_id = :pedido AND ambiente = :ambiente ORDER BY id DESC LIMIT 1""")
                .param("pedido", pedidoId).param("ambiente", ambiente.name())
                .query(Comprobantes::resumen).optional().orElse(null));
    }

    /**
     * Para cambiar o facturar un pedido: no debe tener ya una factura o boleta. Además lo bloquea hasta que termine la
     * transacción, para que no se facture y se corrija a la vez. Hay que llamarlo antes de leer el pedido.
     */
    public void exigirSinFacturar(Long pedidoId) {
        jdbc.sql("SELECT id FROM pedido WHERE id = :pedido FOR UPDATE").param("pedido", pedidoId)
                .query(Long.class).optional();
        // Uno real cuenta siempre, aunque la facturación esté apagada
        jdbc.sql("""
                SELECT id, tipo, serie, numero, emitido_en, total, estado, mensaje FROM comprobante
                WHERE pedido_id = :pedido AND estado <> 'RECHAZADO' AND ambiente IN ('PRODUCCION', :ambiente) LIMIT 1""")
                .param("pedido", pedidoId).param("ambiente", sunat.ambiente().name())
                .query(Comprobantes::resumen).optional()
                .ifPresent(c -> {
                    throw new ConflictoException("La nota ya tiene la %s %s: no se puede cambiar ni volver a facturar"
                            .formatted(c.tipo().name().toLowerCase(), c.numero()));
                });
    }

    private static Comprobante resumen(ResultSet rs, int fila) throws SQLException {
        return new Comprobante(rs.getLong("id"), TipoComprobante.valueOf(rs.getString("tipo")),
                DatosComprobante.codigo(rs.getString("serie"), rs.getInt("numero")),
                rs.getObject("emitido_en", OffsetDateTime.class).toInstant(), rs.getBigDecimal("total"),
                EstadoComprobante.valueOf(rs.getString("estado")), rs.getString("mensaje"));
    }

    // ------------------------------------------------------------------ emitir

    /** El número que sigue en esa serie. Hay que tener bloqueada la configuración, para no repetirlo. */
    int siguienteNumero(String serie) {
        return jdbc.sql("""
                SELECT coalesce(max(numero), 0) + 1 FROM comprobante WHERE ambiente = :ambiente AND serie = :serie""")
                .param("ambiente", sunat.ambiente().name()).param("serie", serie)
                .query(Integer.class).single();
    }

    Long guardar(Long pedidoId, DatosComprobante d, Instant emitidoEn, String hash, byte[] xml) {
        Long id = jdbc.sql("""
                INSERT INTO comprobante (pedido_id, ambiente, tipo, serie, numero, emitido_en, vence, emisor_ruc,
                    emisor_razon_social, emisor_nombre, emisor_direccion, cliente_documento, cliente_nombre,
                    cliente_direccion, gravada, igv, total, hash, xml)
                VALUES (:pedido, :ambiente, :tipo, :serie, :numero, :emitidoEn, :vence, :emisorRuc, :emisorRazonSocial,
                    :emisorNombre, :emisorDireccion, :clienteDocumento, :clienteNombre, :clienteDireccion, :gravada, :igv,
                    :total, :hash, :xml)
                RETURNING id""")
                .param("pedido", pedidoId).param("ambiente", sunat.ambiente().name()).param("tipo", d.tipo().name())
                .param("serie", d.serie()).param("numero", d.numero())
                .param("emitidoEn", emitidoEn.atOffset(ZoneOffset.UTC)).param("vence", d.vence())
                .param("emisorRuc", d.emisor().ruc()).param("emisorRazonSocial", d.emisor().razonSocial())
                .param("emisorNombre", d.emisor().nombreComercial()).param("emisorDireccion", d.emisor().direccion())
                .param("clienteDocumento", d.receptor().documento()).param("clienteNombre", d.receptor().nombre())
                .param("clienteDireccion", d.receptor().direccion()).param("gravada", d.gravada()).param("igv", d.igv())
                .param("total", d.total()).param("hash", hash).param("xml", xml)
                .query(Long.class).single();
        int orden = 1;
        for (Linea l : d.lineas()) {
            jdbc.sql("""
                    INSERT INTO comprobante_item (comprobante_id, orden, descripcion, unidad, cantidad, precio, valor, total)
                    VALUES (:comprobante, :orden, :descripcion, :unidad, :cantidad, :precio, :valor, :total)""")
                    .param("comprobante", id).param("orden", orden++).param("descripcion", l.descripcion())
                    .param("unidad", l.unidad()).param("cantidad", l.cantidad()).param("precio", l.precio())
                    .param("valor", l.valor()).param("total", l.total()).update();
        }
        return id;
    }

    // ------------------------------------------------------------------ enviar

    /** @param intento 1 la primera vez que se envía */
    record PorEnviar(String ruc, TipoComprobante tipo, String serie, int numero, byte[] xml, int intento) {
    }

    /**
     * Anota un intento más, antes de enviar: si el servidor se apaga a mitad del envío, al volver se sabe que SUNAT
     * quizá ya lo tiene.
     *
     * @return null si ya no está por enviar, o es de otro ambiente
     */
    PorEnviar nuevoIntento(Long id) {
        return jdbc.sql("""
                UPDATE comprobante SET intentos = intentos + 1
                WHERE id = :id AND estado = 'POR_ENVIAR' AND ambiente = :ambiente
                RETURNING emisor_ruc, tipo, serie, numero, xml, intentos""")
                .param("id", id).param("ambiente", sunat.ambiente().name())
                .query((rs, fila) -> new PorEnviar(rs.getString("emisor_ruc"),
                        TipoComprobante.valueOf(rs.getString("tipo")), rs.getString("serie"), rs.getInt("numero"),
                        rs.getBytes("xml"), rs.getInt("intentos")))
                .optional().orElse(null);
    }

    void guardarRespuesta(Long id, int intento, Respuesta respuesta) {
        switch (respuesta) {
            case Respuesta.Aceptado a -> cerrar(id, intento, EstadoComprobante.ACEPTADO,
                    a.observaciones().isEmpty() ? null : String.join("\n", a.observaciones()), a.constancia());
            case Respuesta.Rechazado r -> cerrar(id, intento, EstadoComprobante.RECHAZADO, r.mensaje(), r.constancia());
            case Respuesta.SinRespuesta s -> jdbc.sql("""
                    UPDATE comprobante SET mensaje = :mensaje WHERE id = :id AND estado = 'POR_ENVIAR'""")
                    .param("mensaje", s.motivo()).param("id", id).update();
        }
    }

    /**
     * Sin constancia solo vale si nadie más lo está enviando: al publicar una versión, el servidor anterior y el nuevo
     * pueden coincidir un momento.
     */
    private void cerrar(Long id, int intento, EstadoComprobante estado, String mensaje, byte[] constancia) {
        jdbc.sql("""
                UPDATE comprobante SET estado = :estado, mensaje = :mensaje, constancia = :constancia
                WHERE id = :id AND estado = 'POR_ENVIAR' AND (:conConstancia OR intentos = :intento)""")
                .param("estado", estado.name()).param("mensaje", mensaje).param("constancia", constancia)
                .param("id", id).param("conConstancia", constancia != null).param("intento", intento).update();
    }

    List<Long> porEnviar() {
        return jdbc.sql("""
                SELECT id FROM comprobante WHERE estado = 'POR_ENVIAR' AND ambiente = :ambiente ORDER BY id""")
                .param("ambiente", sunat.ambiente().name()).query(Long.class).list();
    }

    // ------------------------------------------------------------------ ver

    Comprobante resumen(Long id) {
        return jdbc.sql("""
                SELECT id, tipo, serie, numero, emitido_en, total, estado, mensaje FROM comprobante WHERE id = :id""")
                .param("id", id).query(Comprobantes::resumen).optional().orElseThrow(() -> noExiste(id));
    }

    /** @param nota número de la nota de pedido */
    record Guardado(DatosComprobante datos, String hash, Ambiente ambiente, EstadoComprobante estado, String nota) {
    }

    Guardado obtener(Long id) {
        List<Linea> lineas = jdbc.sql("""
                SELECT descripcion, unidad, cantidad, precio, valor, total FROM comprobante_item
                WHERE comprobante_id = :id ORDER BY orden""")
                .param("id", id)
                .query((rs, fila) -> new Linea(rs.getString("descripcion"), rs.getString("unidad"),
                        rs.getInt("cantidad"), rs.getBigDecimal("precio"), rs.getBigDecimal("valor"),
                        rs.getBigDecimal("total")))
                .list();
        return jdbc.sql("""
                SELECT c.*, p.numero AS nota FROM comprobante c JOIN pedido p ON p.id = c.pedido_id WHERE c.id = :id""")
                .param("id", id)
                .query((rs, fila) -> {
                    LocalDateTime emitido = LocalDateTime.ofInstant(
                            rs.getObject("emitido_en", OffsetDateTime.class).toInstant(), clock.getZone());
                    return new Guardado(new DatosComprobante(TipoComprobante.valueOf(rs.getString("tipo")),
                            rs.getString("serie"), rs.getInt("numero"), emitido.toLocalDate(), emitido.toLocalTime(),
                            rs.getObject("vence", LocalDate.class),
                            new Emisor(rs.getString("emisor_ruc"), rs.getString("emisor_razon_social"),
                                    rs.getString("emisor_nombre"), rs.getString("emisor_direccion")),
                            new Receptor(rs.getString("cliente_documento"), rs.getString("cliente_nombre"),
                                    rs.getString("cliente_direccion")),
                            lineas, rs.getBigDecimal("gravada"), rs.getBigDecimal("igv"), rs.getBigDecimal("total")),
                            rs.getString("hash"), Ambiente.valueOf(rs.getString("ambiente")),
                            EstadoComprobante.valueOf(rs.getString("estado")), rs.getString("nota"));
                })
                .optional().orElseThrow(() -> noExiste(id));
    }

    private static RecursoNoEncontradoException noExiste(Long id) {
        return new RecursoNoEncontradoException("No existe el comprobante con id " + id);
    }
}

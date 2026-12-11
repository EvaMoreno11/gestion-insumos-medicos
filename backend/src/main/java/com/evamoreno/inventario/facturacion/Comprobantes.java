package com.evamoreno.inventario.facturacion;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.evamoreno.inventario.common.ConflictoException;
import com.evamoreno.inventario.common.Pagina;
import com.evamoreno.inventario.common.RecursoNoEncontradoException;
import com.evamoreno.inventario.common.TextoBusqueda;
import com.evamoreno.inventario.facturacion.ClienteSunat.Respuesta;
import com.evamoreno.inventario.facturacion.DatosComprobante.Emisor;
import com.evamoreno.inventario.facturacion.DatosComprobante.Linea;
import com.evamoreno.inventario.facturacion.DatosComprobante.Receptor;
import com.evamoreno.inventario.facturacion.DatosComprobante.Referencia;
import com.evamoreno.inventario.facturacion.FacturacionDto.Comprobante;
import com.evamoreno.inventario.facturacion.FacturacionDto.Consultado;
import com.evamoreno.inventario.facturacion.FacturacionDto.DelPedido;
import com.evamoreno.inventario.facturacion.FacturacionDto.EnLista;
import com.evamoreno.inventario.facturacion.FacturacionDto.Listado;

/**
 * Las facturas, boletas y notas de crédito guardadas. Las del ambiente de pruebas no cuentan cuando se pasa a
 * producción.
 */
@Repository
public class Comprobantes {

    private static final int TAMANO_MAXIMO_PAGINA = 100;
    private static final String COLUMNAS = "id, tipo, serie, numero, emitido_en, total, estado, mensaje, motivo";
    /** "F002-000012", calculado en la base. */
    private static final String CODIGO = "%1$s.serie || '-' || lpad(%1$s.numero::text, 6, '0')";
    /** Un número de comprobante escrito en la búsqueda: "F002-12", "f002 000012"... */
    static final Pattern NUMERO_BUSCADO = Pattern.compile("([FB][A-Z0-9]{3})[- ]*0*(\\d{1,8})");

    private final JdbcClient jdbc;
    private final ConexionSunat sunat;
    private final Clock clock;

    Comprobantes(JdbcClient jdbc, ConexionSunat sunat, Clock clock) {
        this.jdbc = jdbc;
        this.sunat = sunat;
        this.clock = clock;
    }

    /** Para mostrar o esconder la facturación en la app. */
    public Ambiente ambiente() {
        return sunat.ambiente();
    }

    // ------------------------------------------------------------------ para los pedidos

    /** @return null si la facturación está apagada */
    public DelPedido delPedido(Long pedidoId) {
        Ambiente ambiente = sunat.ambiente();
        if (ambiente == Ambiente.APAGADO) {
            return null;
        }
        Comprobante comprobante = jdbc.sql("SELECT " + COLUMNAS + " FROM comprobante WHERE pedido_id = :pedido"
                + " AND ambiente = :ambiente AND tipo <> 'NOTA_CREDITO' ORDER BY id DESC LIMIT 1")
                .param("pedido", pedidoId).param("ambiente", ambiente.name())
                .query(Comprobantes::resumen).optional().orElse(null);
        Comprobante nota = comprobante == null ? null
                : jdbc.sql("SELECT " + COLUMNAS + " FROM comprobante WHERE modifica_id = :id ORDER BY id DESC LIMIT 1")
                .param("id", comprobante.id()).query(Comprobantes::resumen).optional().orElse(null);
        return new DelPedido(ambiente, comprobante, nota);
    }

    /**
     * Para las listas de pedidos: de los que tienen factura o boleta válida (ni rechazada ni anulada), si SUNAT ya la
     * aceptó o está por enviar. Los que no están no se han facturado. Vacío si la facturación está apagada.
     */
    public Map<Long, EstadoComprobante> facturados(List<Long> pedidoIds) {
        Ambiente ambiente = sunat.ambiente();
        Map<Long, EstadoComprobante> estados = new HashMap<>();
        if (ambiente == Ambiente.APAGADO || pedidoIds.isEmpty()) {
            return estados;
        }
        jdbc.sql("""
                SELECT pedido_id, estado
                FROM comprobante
                WHERE pedido_id IN (:pedidos) AND tipo <> 'NOTA_CREDITO' AND estado <> 'RECHAZADO'
                  AND anulado_por IS NULL AND ambiente IN ('PRODUCCION', :ambiente)""")
                .param("pedidos", pedidoIds).param("ambiente", ambiente.name())
                .query(rs -> {
                    // En pruebas puede tener uno de prueba y uno real: cuenta el aceptado
                    estados.merge(rs.getLong("pedido_id"), EstadoComprobante.valueOf(rs.getString("estado")),
                            (uno, otro) -> uno == EstadoComprobante.ACEPTADO ? uno : otro);
                });
        return estados;
    }

    /**
     * Para cambiar o facturar un pedido: no debe tener una factura o boleta válida (sí una rechazada o anulada).
     * Además lo bloquea hasta que termine la transacción, para que no se facture, se anule y se corrija a la vez. Hay
     * que llamarlo antes de leer el pedido.
     */
    public void exigirSinFacturar(Long pedidoId) {
        bloquearPedido(pedidoId);
        // Uno real cuenta siempre, aunque la facturación esté apagada
        jdbc.sql("""
                SELECT c.tipo, %s AS codigo, (SELECT %s FROM comprobante n
                                              WHERE n.modifica_id = c.id AND n.estado = 'POR_ENVIAR') AS anulandose
                FROM comprobante c
                WHERE c.pedido_id = :pedido AND c.tipo <> 'NOTA_CREDITO' AND c.estado <> 'RECHAZADO'
                  AND c.anulado_por IS NULL AND c.ambiente IN ('PRODUCCION', :ambiente)
                LIMIT 1""".formatted(CODIGO.formatted("c"), CODIGO.formatted("n")))
                .param("pedido", pedidoId).param("ambiente", sunat.ambiente().name())
                .query((rs, fila) -> {
                    String comprobante = nombre(TipoComprobante.valueOf(rs.getString("tipo"))) + " "
                            + rs.getString("codigo");
                    String nota = rs.getString("anulandose");
                    return nota == null
                            ? "La nota ya tiene la %s: anúlala para poder corregirla o facturarla de nuevo"
                                    .formatted(comprobante)
                            : ("La %s se está anulando con la nota de crédito %s: cuando SUNAT la acepte, la nota de "
                                    + "pedido se podrá corregir y facturar de nuevo").formatted(comprobante, nota);
                })
                .optional()
                .ifPresent(mensaje -> {
                    throw new ConflictoException(mensaje);
                });
    }

    /**
     * La dirección que se puso en la última factura o boleta de los pedidos de ese local, para proponerla en la
     * siguiente: así cada local de un cliente trae la suya. Los de prueba no cuentan en producción.
     */
    public Optional<String> ultimaDireccion(Long localId) {
        return jdbc.sql("""
                SELECT c.cliente_direccion
                FROM comprobante c
                JOIN pedido p ON p.id = c.pedido_id
                WHERE p.cliente_local_id = :local AND c.tipo <> 'NOTA_CREDITO' AND c.cliente_direccion IS NOT NULL
                  AND c.ambiente IN ('PRODUCCION', :ambiente)
                ORDER BY c.emitido_en DESC, c.id DESC
                LIMIT 1""")
                .param("local", localId).param("ambiente", sunat.ambiente().name())
                .query(String.class).optional();
    }

    private void bloquearPedido(Long pedidoId) {
        jdbc.sql("SELECT id FROM pedido WHERE id = :pedido FOR UPDATE").param("pedido", pedidoId)
                .query(Long.class).optional();
    }

    private static String nombre(TipoComprobante tipo) {
        return switch (tipo) {
            case FACTURA -> "factura";
            case BOLETA -> "boleta";
            case NOTA_CREDITO -> "nota de crédito";
        };
    }

    private static Comprobante resumen(ResultSet rs, int fila) throws SQLException {
        return new Comprobante(rs.getLong("id"), TipoComprobante.valueOf(rs.getString("tipo")),
                DatosComprobante.codigo(rs.getString("serie"), rs.getInt("numero")),
                rs.getObject("emitido_en", OffsetDateTime.class).toInstant(), rs.getBigDecimal("total"),
                EstadoComprobante.valueOf(rs.getString("estado")), rs.getString("mensaje"), rs.getString("motivo"));
    }

    // ------------------------------------------------------------------ emitir

    /** El número que sigue en esa serie. Hay que tener bloqueada la configuración, para no repetirlo. */
    int siguienteNumero(String serie) {
        return jdbc.sql("""
                SELECT coalesce(max(numero), 0) + 1 FROM comprobante WHERE ambiente = :ambiente AND serie = :serie""")
                .param("ambiente", sunat.ambiente().name()).param("serie", serie)
                .query(Integer.class).single();
    }

    /**
     * Revisa que se pueda anular esa factura o boleta y bloquea su pedido, como {@link #exigirSinFacturar}.
     *
     * @return el pedido
     */
    Long exigirAnulable(Long id) {
        Long pedido = jdbc.sql("SELECT pedido_id FROM comprobante WHERE id = :id").param("id", id).query(Long.class)
                .optional().orElseThrow(() -> noExiste(id));
        bloquearPedido(pedido);
        String error = jdbc.sql("""
                SELECT c.tipo, c.estado, c.ambiente,
                       (SELECT %s FROM comprobante a WHERE a.id = c.anulado_por) AS anulada_con,
                       (SELECT %s FROM comprobante n WHERE n.modifica_id = c.id AND n.estado = 'POR_ENVIAR') AS anulandose
                FROM comprobante c WHERE c.id = :id""".formatted(CODIGO.formatted("a"), CODIGO.formatted("n")))
                .param("id", id)
                .query((rs, fila) -> {
                    TipoComprobante tipo = TipoComprobante.valueOf(rs.getString("tipo"));
                    if (tipo == TipoComprobante.NOTA_CREDITO) {
                        return "Una nota de crédito no se anula";
                    }
                    if (!rs.getString("ambiente").equals(sunat.ambiente().name())) {
                        return "Este comprobante es de otro ambiente de facturación";
                    }
                    if (rs.getString("anulada_con") != null) {
                        return "Ya está anulada con la nota de crédito " + rs.getString("anulada_con");
                    }
                    if (rs.getString("anulandose") != null) {
                        return "Ya se está anulando con la nota de crédito " + rs.getString("anulandose")
                                + ": espera a que SUNAT la acepte";
                    }
                    return switch (EstadoComprobante.valueOf(rs.getString("estado"))) {
                        case ACEPTADO -> "";
                        case POR_ENVIAR -> "SUNAT todavía no la acepta: envíala y después anúlala";
                        case RECHAZADO -> "SUNAT la rechazó: no tiene validez y no hace falta anularla";
                    };
                })
                .single();
        if (!error.isEmpty()) {
            throw new ConflictoException(error);
        }
        return pedido;
    }

    Long guardar(Long pedidoId, DatosComprobante d, Instant emitidoEn, String hash, byte[] xml) {
        return guardar(pedidoId, d, emitidoEn, hash, xml, null);
    }

    /** @param modifica la factura o boleta que anula, si es una nota de crédito */
    Long guardar(Long pedidoId, DatosComprobante d, Instant emitidoEn, String hash, byte[] xml, Long modifica) {
        Long id = jdbc.sql("""
                INSERT INTO comprobante (pedido_id, ambiente, tipo, serie, numero, emitido_en, vence, emisor_ruc,
                    emisor_razon_social, emisor_nombre, emisor_direccion, cliente_documento, cliente_nombre,
                    cliente_direccion, cliente_local, gravada, igv, total, hash, xml, modifica_id, motivo)
                VALUES (:pedido, :ambiente, :tipo, :serie, :numero, :emitidoEn, :vence, :emisorRuc, :emisorRazonSocial,
                    :emisorNombre, :emisorDireccion, :clienteDocumento, :clienteNombre, :clienteDireccion,
                    :clienteLocal, :gravada, :igv, :total, :hash, :xml, :modifica, :motivo)
                RETURNING id""")
                .param("pedido", pedidoId).param("ambiente", sunat.ambiente().name()).param("tipo", d.tipo().name())
                .param("serie", d.serie()).param("numero", d.numero())
                .param("emitidoEn", emitidoEn.atOffset(ZoneOffset.UTC)).param("vence", d.vence())
                .param("emisorRuc", d.emisor().ruc()).param("emisorRazonSocial", d.emisor().razonSocial())
                .param("emisorNombre", d.emisor().nombreComercial()).param("emisorDireccion", d.emisor().direccion())
                .param("clienteDocumento", d.receptor().documento()).param("clienteNombre", d.receptor().nombre())
                .param("clienteDireccion", d.receptor().direccion()).param("clienteLocal", d.receptor().local())
                .param("gravada", d.gravada()).param("igv", d.igv())
                .param("total", d.total()).param("hash", hash).param("xml", xml).param("modifica", modifica)
                .param("motivo", d.referencia() == null ? null : d.referencia().motivo())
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
     * pueden coincidir un momento. Si es una nota de crédito aceptada, en el mismo paso deja anulada su factura.
     */
    private void cerrar(Long id, int intento, EstadoComprobante estado, String mensaje, byte[] constancia) {
        jdbc.sql("""
                WITH cerrado AS (
                    UPDATE comprobante SET estado = :estado, mensaje = :mensaje, constancia = :constancia
                    WHERE id = :id AND estado = 'POR_ENVIAR' AND (:conConstancia OR intentos = :intento)
                    RETURNING id, modifica_id, estado)
                UPDATE comprobante c SET anulado_por = cerrado.id FROM cerrado
                WHERE c.id = cerrado.modifica_id AND cerrado.estado = 'ACEPTADO'""")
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
        return jdbc.sql("SELECT " + COLUMNAS + " FROM comprobante WHERE id = :id")
                .param("id", id).query(Comprobantes::resumen).optional().orElseThrow(() -> noExiste(id));
    }

    /**
     * @param nota       número de la nota de pedido
     * @param constancia la respuesta de SUNAT (CDR); null si todavía no responde
     */
    record Guardado(DatosComprobante datos, String hash, Ambiente ambiente, EstadoComprobante estado, String nota,
            byte[] xml, byte[] constancia) {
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
                SELECT c.*, p.numero AS nota, m.tipo AS m_tipo, m.serie AS m_serie, m.numero AS m_numero,
                       m.emitido_en AS m_emitido
                FROM comprobante c JOIN pedido p ON p.id = c.pedido_id LEFT JOIN comprobante m ON m.id = c.modifica_id
                WHERE c.id = :id""")
                .param("id", id)
                .query((rs, fila) -> {
                    LocalDateTime emitido = local(rs.getObject("emitido_en", OffsetDateTime.class));
                    Referencia referencia = rs.getString("m_tipo") == null ? null
                            : new Referencia(TipoComprobante.valueOf(rs.getString("m_tipo")),
                                    DatosComprobante.codigo(rs.getString("m_serie"), rs.getInt("m_numero")),
                                    local(rs.getObject("m_emitido", OffsetDateTime.class)).toLocalDate(),
                                    rs.getString("motivo"));
                    return new Guardado(new DatosComprobante(TipoComprobante.valueOf(rs.getString("tipo")),
                            rs.getString("serie"), rs.getInt("numero"), emitido.toLocalDate(), emitido.toLocalTime(),
                            rs.getObject("vence", LocalDate.class),
                            new Emisor(rs.getString("emisor_ruc"), rs.getString("emisor_razon_social"),
                                    rs.getString("emisor_nombre"), rs.getString("emisor_direccion")),
                            new Receptor(rs.getString("cliente_documento"), rs.getString("cliente_nombre"),
                                    rs.getString("cliente_direccion"), rs.getString("cliente_local")),
                            lineas, rs.getBigDecimal("gravada"), rs.getBigDecimal("igv"), rs.getBigDecimal("total"),
                            referencia),
                            rs.getString("hash"), Ambiente.valueOf(rs.getString("ambiente")),
                            EstadoComprobante.valueOf(rs.getString("estado")), rs.getString("nota"),
                            rs.getBytes("xml"), rs.getBytes("constancia"));
                })
                .optional().orElseThrow(() -> noExiste(id));
    }

    private LocalDateTime local(OffsetDateTime momento) {
        return LocalDateTime.ofInstant(momento.toInstant(), clock.getZone());
    }

    // ------------------------------------------------------------------ consulta pública

    /**
     * El comprobante que coincide en los 4 datos. Los reales siempre; los de prueba solo mientras se factura en
     * pruebas. Los rechazados no valen: no se encuentran.
     *
     * @param documento "" si es una boleta sin documento
     */
    Optional<Long> buscar(String serie, int numero, LocalDate fecha, BigDecimal total, String documento) {
        return jdbc.sql("""
                SELECT id FROM comprobante
                WHERE serie = :serie AND numero = :numero AND total = :total
                  AND coalesce(cliente_documento, '') = :documento
                  AND emitido_en >= :inicio AND emitido_en < :fin
                  AND estado <> 'RECHAZADO' AND ambiente IN ('PRODUCCION', :ambiente)
                ORDER BY ambiente = 'PRODUCCION' DESC
                LIMIT 1""")
                .param("serie", serie).param("numero", numero).param("total", total).param("documento", documento)
                .param("inicio", inicioDelDia(fecha)).param("fin", inicioDelDia(fecha.plusDays(1)))
                .param("ambiente", sunat.ambiente().name())
                .query(Long.class).optional();
    }

    Consultado consultado(Long id) {
        return jdbc.sql("""
                SELECT c.tipo, c.serie, c.numero, c.ambiente, c.emitido_en, c.cliente_documento, c.cliente_nombre,
                       c.total, c.estado, a.emitido_en AS anulado_el, %s AS anulado_con, %s AS modifica
                FROM comprobante c
                LEFT JOIN comprobante a ON a.id = c.anulado_por
                LEFT JOIN comprobante m ON m.id = c.modifica_id
                WHERE c.id = :id""".formatted(CODIGO.formatted("a"), CODIGO.formatted("m")))
                .param("id", id)
                .query((rs, fila) -> {
                    OffsetDateTime anuladoEl = rs.getObject("anulado_el", OffsetDateTime.class);
                    return new Consultado(TipoComprobante.valueOf(rs.getString("tipo")),
                            DatosComprobante.codigo(rs.getString("serie"), rs.getInt("numero")),
                            Ambiente.valueOf(rs.getString("ambiente")),
                            local(rs.getObject("emitido_en", OffsetDateTime.class)).toLocalDate(),
                            rs.getString("cliente_documento"), rs.getString("cliente_nombre"),
                            rs.getBigDecimal("total"), EstadoComprobante.valueOf(rs.getString("estado")),
                            rs.getString("anulado_con"), anuladoEl == null ? null : local(anuladoEl).toLocalDate(),
                            rs.getString("modifica"));
                })
                .optional().orElseThrow(() -> noExiste(id));
    }

    // ------------------------------------------------------------------ pantalla Facturas

    /**
     * Los comprobantes del ambiente actual emitidos entre esas fechas, del más reciente al más antiguo, y cuánto
     * suman: las notas de crédito restan y los rechazados no cuentan.
     *
     * @param buscar cliente (como figura en el comprobante o en la app), RUC o DNI, o número
     */
    Listado listar(LocalDate desde, LocalDate hasta, String buscar, int pagina, int tamano) {
        Map<String, Object> params = new HashMap<>();
        String where = filtro(desde, hasta, buscar, params);
        record Suma(BigDecimal total, BigDecimal igv, long cantidad) {
        }
        Suma suma = jdbc.sql("""
                SELECT coalesce(sum(CASE WHEN c.estado = 'RECHAZADO' THEN 0
                                         WHEN c.tipo = 'NOTA_CREDITO' THEN -c.total ELSE c.total END), 0) AS total,
                       coalesce(sum(CASE WHEN c.estado = 'RECHAZADO' THEN 0
                                         WHEN c.tipo = 'NOTA_CREDITO' THEN -c.igv ELSE c.igv END), 0) AS igv,
                       count(*) AS cantidad
                """ + TABLAS + where)
                .params(params)
                .query((rs, fila) -> new Suma(rs.getBigDecimal("total"), rs.getBigDecimal("igv"), rs.getLong("cantidad")))
                .single();

        int tamanoPagina = Math.clamp(tamano, 1, TAMANO_MAXIMO_PAGINA);
        int numeroPagina = Math.max(pagina, 0);
        params.put("limite", tamanoPagina);
        params.put("salto", (long) numeroPagina * tamanoPagina);
        List<EnLista> contenido = jdbc.sql(FILA + TABLAS + where
                + "\nORDER BY c.emitido_en DESC, c.id DESC LIMIT :limite OFFSET :salto")
                .params(params).query(Comprobantes::enLista).list();
        return new Listado(sunat.ambiente(), suma.total(), suma.igv(), new Pagina<>(contenido, numeroPagina,
                tamanoPagina, suma.cantidad(), (int) ((suma.cantidad() + tamanoPagina - 1) / tamanoPagina)));
    }

    /** Todos los del periodo, del más antiguo al más reciente: para descargarlos. */
    List<EnLista> todos(LocalDate desde, LocalDate hasta) {
        Map<String, Object> params = new HashMap<>();
        return jdbc.sql(FILA + TABLAS + filtro(desde, hasta, null, params) + "\nORDER BY c.emitido_en, c.id")
                .params(params).query(Comprobantes::enLista).list();
    }

    private static final String FILA = """
            SELECT c.id, c.pedido_id, c.tipo, c.serie, c.numero, c.emitido_en, c.cliente_documento, c.cliente_nombre,
                   c.gravada, c.igv, c.total, c.estado, c.motivo, p.numero AS nota,
                   (SELECT %s FROM comprobante a WHERE a.id = c.anulado_por) AS anulado_con,
                   (SELECT %s FROM comprobante m WHERE m.id = c.modifica_id) AS modifica
            """.formatted(CODIGO.formatted("a"), CODIGO.formatted("m"));

    private static final String TABLAS = """
            FROM comprobante c
            JOIN pedido p ON p.id = c.pedido_id
            JOIN cliente cl ON cl.id = p.cliente_id
            """;

    private String filtro(LocalDate desde, LocalDate hasta, String buscar, Map<String, Object> params) {
        StringBuilder where = new StringBuilder("WHERE c.ambiente = :ambiente");
        params.put("ambiente", sunat.ambiente().name());
        if (desde != null) {
            where.append(" AND c.emitido_en >= :inicio");
            params.put("inicio", inicioDelDia(desde));
        }
        if (hasta != null) {
            where.append(" AND c.emitido_en < :fin");
            params.put("fin", inicioDelDia(hasta.plusDays(1)));
        }
        Matcher numero = NUMERO_BUSCADO.matcher(buscar == null ? "" : buscar.strip().toUpperCase());
        if (numero.matches()) {
            where.append(" AND c.serie = :serie AND c.numero = :numero");
            params.put("serie", numero.group(1));
            params.put("numero", Integer.parseInt(numero.group(2)));
            return where.toString();
        }
        List<String> tokens = TextoBusqueda.tokens(buscar);
        for (int i = 0; i < tokens.size(); i++) {
            where.append((" AND (cl.texto_busqueda LIKE :p%1$d"
                    + " OR translate(lower(c.cliente_nombre), 'áéíóúüñ', 'aeiouun') LIKE :t%1$d"
                    + " OR c.cliente_documento LIKE :t%1$d OR lower(%2$s) LIKE :t%1$d)")
                    .formatted(i, CODIGO.formatted("c")));
            params.put("p" + i, "% " + tokens.get(i) + "%"); // inicio de una palabra
            params.put("t" + i, "%" + tokens.get(i) + "%");
        }
        return where.toString();
    }

    private OffsetDateTime inicioDelDia(LocalDate dia) {
        return dia.atStartOfDay(clock.getZone()).toOffsetDateTime();
    }

    private static EnLista enLista(ResultSet rs, int fila) throws SQLException {
        return new EnLista(rs.getLong("id"), rs.getLong("pedido_id"), TipoComprobante.valueOf(rs.getString("tipo")),
                DatosComprobante.codigo(rs.getString("serie"), rs.getInt("numero")),
                rs.getObject("emitido_en", OffsetDateTime.class).toInstant(), rs.getString("cliente_documento"),
                rs.getString("cliente_nombre"), rs.getBigDecimal("gravada"), rs.getBigDecimal("igv"),
                rs.getBigDecimal("total"), EstadoComprobante.valueOf(rs.getString("estado")),
                rs.getString("anulado_con"), rs.getString("modifica"), rs.getString("motivo"), rs.getString("nota"));
    }

    private static RecursoNoEncontradoException noExiste(Long id) {
        return new RecursoNoEncontradoException("No existe el comprobante con id " + id);
    }
}

package com.evamoreno.inventario.facturacion;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.w3c.dom.Document;

import com.evamoreno.inventario.cliente.Cliente;
import com.evamoreno.inventario.cliente.ClienteRepository;
import com.evamoreno.inventario.common.ConflictoException;
import com.evamoreno.inventario.common.SolicitudInvalidaException;
import com.evamoreno.inventario.common.TextoBusqueda;
import com.evamoreno.inventario.facturacion.DatosComprobante.Emisor;
import com.evamoreno.inventario.facturacion.DatosComprobante.Linea;
import com.evamoreno.inventario.facturacion.DatosComprobante.Receptor;
import com.evamoreno.inventario.facturacion.DatosComprobante.Referencia;
import com.evamoreno.inventario.facturacion.FacturacionDto.AnularRequest;
import com.evamoreno.inventario.facturacion.FacturacionDto.Comprobante;
import com.evamoreno.inventario.facturacion.FacturacionDto.Configuracion;
import com.evamoreno.inventario.facturacion.FacturacionDto.EmitirRequest;
import com.evamoreno.inventario.facturacion.FacturacionDto.EnLista;
import com.evamoreno.inventario.facturacion.FacturacionDto.Listado;
import com.evamoreno.inventario.facturacion.FacturacionDto.Propuesta;
import com.evamoreno.inventario.facturacion.FacturacionDto.VistaPreviaRequest;
import com.evamoreno.inventario.negocio.LogoService;
import com.evamoreno.inventario.negocio.NegocioDto;
import com.evamoreno.inventario.negocio.NegocioService;
import com.evamoreno.inventario.pedido.PedidoService;
import com.evamoreno.inventario.pedido.VentaFacturable;

/**
 * Emite la factura o boleta de un pedido despachado: siempre completo, una por nota. Primero la guarda firmada y con su
 * número, y recién después la envía a SUNAT, fuera de la transacción: si SUNAT está caído, no se pierde nada. Lo mismo
 * con la nota de crédito que la anula.
 */
@Service
class FacturacionService {

    /** Desde este monto, una boleta necesita el documento del cliente. */
    private static final BigDecimal BOLETA_SIN_DOCUMENTO = new BigDecimal("700");
    private static final String SIN_NOMBRE = "CLIENTES VARIOS";

    private final PedidoService pedidos;
    private final ClienteRepository clientes;
    private final ConfiguracionFacturacion configuracion;
    private final NegocioService negocio;
    private final LogoService logo;
    private final Comprobantes comprobantes;
    private final EnvioDeComprobantes envio;
    private final ConexionSunat sunat;
    private final TransactionTemplate transaccion;
    private final Clock clock;
    private final String urlPublica;

    FacturacionService(PedidoService pedidos, ClienteRepository clientes, ConfiguracionFacturacion configuracion,
            NegocioService negocio, LogoService logo, Comprobantes comprobantes, EnvioDeComprobantes envio,
            ConexionSunat sunat, TransactionTemplate transaccion, Clock clock,
            @Value("${app.url-publica:}") String urlPublica) {
        this.pedidos = pedidos;
        this.clientes = clientes;
        this.configuracion = configuracion;
        this.negocio = negocio;
        this.logo = logo;
        this.comprobantes = comprobantes;
        this.envio = envio;
        this.sunat = sunat;
        this.transaccion = transaccion;
        this.clock = clock;
        this.urlPublica = urlPublica.strip().replaceAll("/+$", "");
    }

    /** Lo que se muestra para revisar antes de emitir. */
    Propuesta propuesta(Long pedidoId) {
        exigirEncendida();
        return transaccion.execute(t -> {
            comprobantes.exigirSinFacturar(pedidoId);
            VentaFacturable venta = pedidos.ventaFacturable(pedidoId);
            Cliente cliente = venta.cliente();
            String documento = cliente.getRucDni();
            boolean credito = !venta.pagada() && venta.vence() != null && venta.vence().isAfter(LocalDate.now(clock));
            List<Linea> lineas = lineas(venta);
            DesgloseIgv igv = DesgloseIgv.de(lineas.stream().map(Linea::total).toList());
            return new Propuesta(sunat.ambiente(), venta.numero(),
                    DocumentoIdentidad.esDni(documento) ? TipoComprobante.BOLETA : TipoComprobante.FACTURA, documento,
                    cliente.getRazonSocial() != null ? cliente.getRazonSocial() : cliente.getNombre(),
                    comprobantes.ultimaDireccion(venta.localId()).orElse(venta.direccionLocal()), venta.local(),
                    credito ? venta.vence() : null, credito ? venta.plazoDias() : null,
                    lineas.stream().map(l -> new FacturacionDto.Linea(l.descripcion(), l.unidad(), l.cantidad(),
                            l.precio(), l.total())).toList(),
                    igv.gravada(), igv.igv(), igv.gravada().add(igv.igv()));
        });
    }

    Comprobante emitir(Long pedidoId, EmitirRequest r) {
        exigirEncendida();
        FirmaDigital firma = sunat.firma();
        Long id = transaccion.execute(t -> guardar(pedidoId, r, firma));
        return enviar(id);
    }

    /** Lo envía si todavía no tiene respuesta de SUNAT. */
    Comprobante enviar(Long id) {
        envio.enviar(id);
        return comprobantes.resumen(id);
    }

    /**
     * Cómo saldría la factura o boleta con lo elegido en la pantalla, en PDF y con "VISTA PREVIA": no se guarda, no
     * usa número ni se envía a SUNAT. Revisa lo mismo que al emitir, para avisar antes lo que falta.
     */
    Pdf vistaPrevia(Long pedidoId, VistaPreviaRequest r) {
        exigirEncendida();
        exigirFacturaOBoleta(r.tipo());
        Impresion impresion = impresion();
        Comprobantes.Guardado previa = transaccion.execute(t -> {
            comprobantes.exigirSinFacturar(pedidoId);
            VentaFacturable venta = pedidos.ventaFacturable(pedidoId);
            DatosComprobante datos = armar(venta, impresion.conf(), r.comoEmision(), clock.instant(), serie -> 0);
            return new Comprobantes.Guardado(datos, null, sunat.ambiente(), null, venta.numero(), null, null);
        });
        return new Pdf("vista-previa-" + previa.nota() + ".pdf", impresion.vistaPrevia(previa));
    }

    private Long guardar(Long pedidoId, EmitirRequest r, FirmaDigital firma) {
        exigirFacturaOBoleta(r.tipo());
        comprobantes.exigirSinFacturar(pedidoId);
        VentaFacturable venta = pedidos.ventaFacturable(pedidoId);
        Instant ahora = clock.instant();
        DatosComprobante datos = armar(venta, configuracion.bloquear(), r, ahora, comprobantes::siguienteNumero);
        Document xml = ComprobanteXml.generar(datos);
        String hash = firma.firmar(xml);
        recordar(venta.cliente(), datos.receptor());
        return comprobantes.guardar(pedidoId, datos, ahora, hash, Xml.escribir(xml));
    }

    private static void exigirFacturaOBoleta(TipoComprobante tipo) {
        if (tipo == TipoComprobante.NOTA_CREDITO) {
            throw new SolicitudInvalidaException("Elige factura o boleta");
        }
    }

    /**
     * La factura o boleta de la venta con lo elegido en la pantalla, revisada como la pide SUNAT.
     *
     * @param r      si trae el total que se revisó y el pedido cambió desde entonces, no se arma
     * @param numero el siguiente de la serie (en la vista previa, 0: todavía no tiene)
     */
    private DatosComprobante armar(VentaFacturable venta, Configuracion conf, EmitirRequest r, Instant ahora,
            ToIntFunction<String> numero) {
        if (conf.ruc() == null) {
            throw new ConflictoException("Primero completa los datos de Facturación en Configuración");
        }
        List<Linea> sinIgv = lineas(venta);
        List<BigDecimal> totales = sinIgv.stream().map(Linea::total).toList();
        DesgloseIgv igv = DesgloseIgv.de(totales);
        BigDecimal total = igv.gravada().add(igv.igv());
        if (r.total() != null && total.compareTo(r.total()) != 0) {
            throw new ConflictoException("El pedido cambió mientras lo revisabas: vuelve a entrar a Facturar");
        }
        LocalDateTime fecha = LocalDateTime.ofInstant(ahora, clock.getZone());
        Receptor receptor = receptor(r, total, conf.ruc(), venta.variosLocales() ? venta.local() : null);
        LocalDate vence = r.tipo() == TipoComprobante.FACTURA ? r.vence() : null;
        if (vence != null && !vence.isAfter(fecha.toLocalDate())) {
            throw new SolicitudInvalidaException("El vencimiento del crédito debe ser después de hoy");
        }
        NegocioDto datosDelNegocio = negocio.obtener();
        String serie = r.tipo() == TipoComprobante.FACTURA ? conf.serieFactura() : conf.serieBoleta();
        List<Linea> lineas = new ArrayList<>();
        for (int i = 0; i < sinIgv.size(); i++) {
            Linea l = sinIgv.get(i);
            lineas.add(new Linea(l.descripcion(), l.unidad(), l.cantidad(), l.precio(), igv.valores().get(i), l.total()));
        }
        return new DatosComprobante(r.tipo(), serie, numero.applyAsInt(serie), fecha.toLocalDate(),
                fecha.toLocalTime(), vence,
                new Emisor(conf.ruc(), conf.razonSocial(), datosDelNegocio.nombre(), datosDelNegocio.direccion()),
                receptor, lineas, igv.gravada(), igv.igv(), total);
    }

    /** @param local el del pedido, si el cliente tiene más de uno */
    private static Receptor receptor(EmitirRequest r, BigDecimal total, String rucDelNegocio, String local) {
        String documento = ConfiguracionFacturacion.limpiar(r.documento());
        String nombre = ConfiguracionFacturacion.limpiar(r.nombre());
        boolean conRuc = DocumentoIdentidad.esRuc(documento);
        if (r.tipo() == TipoComprobante.FACTURA && !conRuc) {
            throw new SolicitudInvalidaException(documento == null ? "Para una factura hace falta el RUC del cliente"
                    : "El RUC del cliente no es válido: revisa los números");
        }
        if (documento != null && !conRuc && !DocumentoIdentidad.esDni(documento)) {
            throw new SolicitudInvalidaException("El RUC o DNI del cliente no es válido: revisa los números");
        }
        if (documento == null && total.compareTo(BOLETA_SIN_DOCUMENTO) > 0) {
            throw new SolicitudInvalidaException("Una boleta de más de S/ 700 necesita el DNI del cliente");
        }
        if (documento != null && nombre == null) {
            throw new SolicitudInvalidaException("Falta el nombre o la razón social del cliente");
        }
        return new Receptor(documento, nombre == null ? SIN_NOMBRE : nombre,
                ConfiguracionFacturacion.limpiar(r.direccion()), local);
    }

    /** Para la próxima factura. Si se usó un documento distinto del que tiene el cliente, no se toca el suyo. */
    private void recordar(Cliente cliente, Receptor receptor) {
        String documento = receptor.documento();
        boolean esElSuyo = Objects.equals(documento, cliente.getRucDni());
        if (documento != null && (esElSuyo || cliente.getRucDni() == null && clientes.findByRucDni(documento).isEmpty())) {
            cliente.recordarParaFacturar(documento, receptor.nombre());
        }
    }

    // ------------------------------------------------------------------ anular

    /**
     * Anula una factura o boleta aceptada con una nota de crédito por el total, con las mismas líneas. Cuando SUNAT la
     * acepta, la nota de pedido se puede corregir y facturar de nuevo.
     *
     * @return la nota de crédito
     */
    Comprobante anular(Long id, AnularRequest r) {
        exigirEncendida();
        String motivo = ConfiguracionFacturacion.limpiar(r.motivo());
        if (motivo == null) {
            throw new SolicitudInvalidaException("Escribe el motivo");
        }
        FirmaDigital firma = sunat.firma();
        Long nota = transaccion.execute(t -> guardarNota(id, motivo, firma));
        return enviar(nota);
    }

    private Long guardarNota(Long id, String motivo, FirmaDigital firma) {
        Long pedido = comprobantes.exigirAnulable(id);
        DatosComprobante anulado = comprobantes.obtener(id).datos();
        Configuracion conf = configuracion.bloquear();
        String serie = anulado.tipo() == TipoComprobante.FACTURA ? conf.serieNotaFactura() : conf.serieNotaBoleta();
        Instant ahora = clock.instant();
        LocalDateTime fecha = LocalDateTime.ofInstant(ahora, clock.getZone());
        // Lo mismo que la factura, con su mismo emisor y cliente
        DatosComprobante datos = new DatosComprobante(TipoComprobante.NOTA_CREDITO, serie,
                comprobantes.siguienteNumero(serie), fecha.toLocalDate(), fecha.toLocalTime(), null, anulado.emisor(),
                anulado.receptor(), anulado.lineas(), anulado.gravada(), anulado.igv(), anulado.total(),
                new Referencia(anulado.tipo(), anulado.codigo(), anulado.fecha(), motivo));
        Document xml = ComprobanteXml.generar(datos);
        String hash = firma.firmar(xml);
        return comprobantes.guardar(pedido, datos, ahora, hash, Xml.escribir(xml), id);
    }

    // ------------------------------------------------------------------ pantalla Facturas

    Listado listar(LocalDate desde, LocalDate hasta, String buscar, int pagina, int tamano) {
        exigirEncendida();
        exigirFechas(desde, hasta);
        return comprobantes.listar(desde, hasta, buscar, pagina, tamano);
    }

    /**
     * Un .zip con el registro de ventas en Excel y, de cada comprobante, su XML, la constancia de SUNAT y el PDF (el
     * rechazado no tiene PDF porque no vale). Los arma uno por uno, para no ocupar mucha memoria.
     */
    void descargar(LocalDate desde, LocalDate hasta, OutputStream salida) throws IOException {
        List<EnLista> todos = comprobantes.todos(desde, hasta);
        Impresion impresion = impresion();
        try (ZipOutputStream zip = new ZipOutputStream(salida)) {
            archivo(zip, "Registro de ventas.xlsx", RegistroDeVentas.excel(todos, desde, hasta, sunat.ambiente(),
                    clock.getZone()));
            for (EnLista c : todos) {
                Comprobantes.Guardado g = comprobantes.obtener(c.id());
                String nombre = g.datos().nombreArchivo();
                archivo(zip, "XML/" + nombre + ".xml", g.xml());
                if (g.constancia() != null) {
                    archivo(zip, "Constancias/R-" + nombre + ".xml", g.constancia());
                }
                if (g.estado() != EstadoComprobante.RECHAZADO) {
                    archivo(zip, "PDF/" + nombre + ".pdf", impresion.pdf(g));
                }
            }
        }
    }

    /** Revisa lo que se pide antes de empezar a mandar el archivo: después ya no se puede responder con un error. */
    void exigirDescarga(LocalDate desde, LocalDate hasta) {
        exigirEncendida();
        if (desde == null || hasta == null) {
            throw new SolicitudInvalidaException("Elige las fechas");
        }
        exigirFechas(desde, hasta);
    }

    private static void exigirFechas(LocalDate desde, LocalDate hasta) {
        if (desde != null && hasta != null && desde.isAfter(hasta)) {
            throw new SolicitudInvalidaException("La fecha «desde» es posterior a la fecha «hasta»");
        }
    }

    private static void archivo(ZipOutputStream zip, String nombre, byte[] contenido) throws IOException {
        zip.putNextEntry(new ZipEntry(nombre));
        zip.write(contenido);
        zip.closeEntry();
    }

    // ------------------------------------------------------------------ líneas

    /** Las líneas de la nota; el valor sin IGV se calcula después, con todas juntas. */
    private static List<Linea> lineas(VentaFacturable venta) {
        if (venta.lineas().isEmpty()) {
            throw new ConflictoException("El pedido no tiene productos");
        }
        return venta.lineas().stream().map(l -> {
            if (l.precio() == null || l.precio().signum() <= 0) {
                throw new ConflictoException("\"" + l.descripcion() + "\" no tiene precio: corrige el pedido para facturarlo");
            }
            String unidad = l.unidad() != null ? l.unidad() : Unidades.dePresentacion(l.presentacion());
            return new Linea(descripcion(l, unidad), unidad, l.cantidad(), l.precio(), null,
                    l.precio().multiply(BigDecimal.valueOf(l.cantidad())));
        }).toList();
    }

    /** "GUANTES DE NITRILO TALLA M, Caja x 100, Marca" y, en otro renglón, "LOTE: GN-2201 VCTO: 06/2029". */
    private static String descripcion(VentaFacturable.Linea l, String unidad) {
        boolean repetida = l.presentacion() != null
                && TextoBusqueda.normalizar(l.presentacion()).equals(TextoBusqueda.normalizar(unidad));
        String producto = Stream.of(l.descripcion(), repetida ? null : l.presentacion(), l.marca())
                .filter(t -> t != null && !t.isBlank()).collect(Collectors.joining(", "));
        String lote = Stream.of(l.lote() == null ? null : "LOTE: " + l.lote(),
                l.vencimiento() == null ? null : "VCTO: " + l.vencimiento())
                .filter(Objects::nonNull).collect(Collectors.joining(" "));
        return lote.isEmpty() ? producto : producto + "\n" + lote;
    }

    // ------------------------------------------------------------------ PDF

    record Pdf(String nombre, byte[] contenido) {
    }

    Pdf pdf(Long id) {
        Comprobantes.Guardado c = comprobantes.obtener(id);
        if (c.estado() == EstadoComprobante.RECHAZADO) {
            throw new ConflictoException("SUNAT rechazó este comprobante: no tiene validez");
        }
        return new Pdf(c.datos().nombreArchivo() + ".pdf", impresion().pdf(c));
    }

    /** Lo que se repite en todos los PDF: se lee una vez, aunque se impriman muchos. */
    private record Impresion(Configuracion conf, String telefono, byte[] logo, List<FacturaPdf.CuentaImpresa> cuentas,
            String consulta) {

        byte[] pdf(Comprobantes.Guardado c) {
            return FacturaPdf.generar(c, conf, telefono, logo, cuentas, consulta);
        }

        byte[] vistaPrevia(Comprobantes.Guardado c) {
            return FacturaPdf.vistaPrevia(c, conf, telefono, logo, cuentas);
        }
    }

    private Impresion impresion() {
        Configuracion conf = configuracion.obtener();
        List<FacturaPdf.CuentaImpresa> cuentas = conf.cuentas().stream()
                .map(cuenta -> new FacturaPdf.CuentaImpresa(cuenta, cuenta.conLogo() ? configuracion.logo(cuenta.id()) : null))
                .toList();
        return new Impresion(conf, negocio.obtener().telefono(), logo.obtener(), cuentas, paginaDeConsulta());
    }

    /**
     * La página pública donde el cliente consulta su comprobante: la dirección pública de la app (en Render, la de
     * onrender.com) + /consulta. Si no está configurada, la dirección por la que se abrió la app; null fuera de una
     * petición.
     */
    private String paginaDeConsulta() {
        if (!urlPublica.isEmpty()) {
            return urlPublica + "/consulta";
        }
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes)) {
            return null;
        }
        return ServletUriComponentsBuilder.fromCurrentContextPath().path("/consulta").toUriString();
    }

    private void exigirEncendida() {
        if (sunat.ambiente() == Ambiente.APAGADO) {
            throw new ConflictoException("La facturación está apagada");
        }
    }
}

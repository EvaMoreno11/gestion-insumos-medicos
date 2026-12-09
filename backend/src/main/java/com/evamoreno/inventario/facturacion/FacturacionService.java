package com.evamoreno.inventario.facturacion;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.w3c.dom.Document;

import com.evamoreno.inventario.cliente.Cliente;
import com.evamoreno.inventario.cliente.ClienteRepository;
import com.evamoreno.inventario.common.ConflictoException;
import com.evamoreno.inventario.common.SolicitudInvalidaException;
import com.evamoreno.inventario.common.TextoBusqueda;
import com.evamoreno.inventario.facturacion.DatosComprobante.Emisor;
import com.evamoreno.inventario.facturacion.DatosComprobante.Linea;
import com.evamoreno.inventario.facturacion.DatosComprobante.Receptor;
import com.evamoreno.inventario.facturacion.FacturacionDto.Comprobante;
import com.evamoreno.inventario.facturacion.FacturacionDto.Configuracion;
import com.evamoreno.inventario.facturacion.FacturacionDto.EmitirRequest;
import com.evamoreno.inventario.facturacion.FacturacionDto.Propuesta;
import com.evamoreno.inventario.negocio.LogoService;
import com.evamoreno.inventario.negocio.NegocioDto;
import com.evamoreno.inventario.negocio.NegocioService;
import com.evamoreno.inventario.pedido.PedidoService;
import com.evamoreno.inventario.pedido.VentaFacturable;

/**
 * Emite la factura o boleta de un pedido despachado: siempre completo, una por nota. Primero la guarda firmada y con su
 * número, y recién después la envía a SUNAT, fuera de la transacción: si SUNAT está caído, no se pierde nada.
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

    FacturacionService(PedidoService pedidos, ClienteRepository clientes, ConfiguracionFacturacion configuracion,
            NegocioService negocio, LogoService logo, Comprobantes comprobantes, EnvioDeComprobantes envio,
            ConexionSunat sunat, TransactionTemplate transaccion, Clock clock) {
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
                    cliente.getRazonSocial() != null ? cliente.getDireccionFiscal() : venta.direccionLocal(),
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

    private Long guardar(Long pedidoId, EmitirRequest r, FirmaDigital firma) {
        comprobantes.exigirSinFacturar(pedidoId);
        VentaFacturable venta = pedidos.ventaFacturable(pedidoId);
        Configuracion conf = configuracion.bloquear();
        if (conf.ruc() == null) {
            throw new ConflictoException("Primero completa los datos de Facturación en Configuración");
        }
        List<Linea> sinIgv = lineas(venta);
        List<BigDecimal> totales = sinIgv.stream().map(Linea::total).toList();
        DesgloseIgv igv = DesgloseIgv.de(totales);
        BigDecimal total = igv.gravada().add(igv.igv());
        if (total.compareTo(r.total()) != 0) {
            throw new ConflictoException("El pedido cambió mientras lo revisabas: vuelve a entrar a Facturar");
        }
        Instant ahora = clock.instant();
        LocalDateTime fecha = LocalDateTime.ofInstant(ahora, clock.getZone());
        Receptor receptor = receptor(r, total, conf.ruc());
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
        DatosComprobante datos = new DatosComprobante(r.tipo(), serie, comprobantes.siguienteNumero(serie),
                fecha.toLocalDate(), fecha.toLocalTime(), vence,
                new Emisor(conf.ruc(), conf.razonSocial(), datosDelNegocio.nombre(), datosDelNegocio.direccion()),
                receptor, lineas, igv.gravada(), igv.igv(), total);

        Document xml = ComprobanteXml.generar(datos);
        String hash = firma.firmar(xml);
        recordar(venta.cliente(), receptor);
        return comprobantes.guardar(pedidoId, datos, ahora, hash, Xml.escribir(xml));
    }

    private static Receptor receptor(EmitirRequest r, BigDecimal total, String rucDelNegocio) {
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
        return new Receptor(documento, nombre == null ? SIN_NOMBRE : nombre, ConfiguracionFacturacion.limpiar(r.direccion()));
    }

    /** Para la próxima factura. Si se usó un documento distinto del que tiene el cliente, no se toca el suyo. */
    private void recordar(Cliente cliente, Receptor receptor) {
        String documento = receptor.documento();
        boolean esElSuyo = Objects.equals(documento, cliente.getRucDni());
        if (documento != null && (esElSuyo || cliente.getRucDni() == null && clientes.findByRucDni(documento).isEmpty())) {
            cliente.recordarParaFacturar(documento, receptor.nombre(), receptor.direccion());
        }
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
        Configuracion conf = configuracion.obtener();
        List<FacturaPdf.CuentaImpresa> cuentas = conf.cuentas().stream()
                .map(cuenta -> new FacturaPdf.CuentaImpresa(cuenta, cuenta.conLogo() ? configuracion.logo(cuenta.id()) : null))
                .toList();
        return new Pdf(c.datos().nombreArchivo() + ".pdf", FacturaPdf.generar(c, conf, negocio.obtener().telefono(),
                logo.obtener(), cuentas));
    }

    private void exigirEncendida() {
        if (sunat.ambiente() == Ambiente.APAGADO) {
            throw new ConflictoException("La facturación está apagada");
        }
    }
}

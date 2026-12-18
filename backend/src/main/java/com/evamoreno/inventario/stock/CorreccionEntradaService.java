package com.evamoreno.inventario.stock;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.evamoreno.inventario.common.ConflictoException;
import com.evamoreno.inventario.common.RecursoNoEncontradoException;
import com.evamoreno.inventario.common.SolicitudInvalidaException;
import com.evamoreno.inventario.producto.Producto;

/**
 * Corrige o elimina una entrada (compra) que se registró mal. A diferencia de un ajuste, cambia la compra misma: el
 * stock, las compras del Resumen y, si fue la última, el costo del producto. La ganancia de lo que ya se vendió no
 * cambia. La carga inicial desde Excel no se toca aquí (se corrige en el lote).
 */
@Service
@Transactional
public class CorreccionEntradaService {

    private final MovimientoService movimientoService;
    private final MovimientoRepository movimientos;
    private final LoteRepository lotes;

    public CorreccionEntradaService(MovimientoService movimientoService, MovimientoRepository movimientos,
            LoteRepository lotes) {
        this.movimientoService = movimientoService;
        this.movimientos = movimientos;
        this.lotes = lotes;
    }

    @Transactional(readOnly = true)
    public EntradaDetalle detalle(Long id) {
        Movimiento entrada = movimientos.findById(id).filter(CorreccionEntradaService::esCompra)
                .orElseThrow(() -> noExiste(id));
        return detalle(entrada);
    }

    public EntradaDetalle corregir(Long id, EdicionEntradaRequest r) {
        Movimiento entrada = bloquear(id);
        Lote lote = entrada.getLote();
        if (r.costo() == null && entrada.getCostoUnitario() != null) {
            throw new SolicitudInvalidaException("El costo es obligatorio");
        }
        List<Movimiento> historial = movimientos.findByLoteIdOrderById(lote.getId());
        int yaSalieron = RecuentoDeLote.yaSalieron(entrada, historial);
        if (r.cantidad() < yaSalieron) {
            throw new ConflictoException("De esta entrada ya salieron %d: la cantidad no puede ser menor"
                    .formatted(yaSalieron));
        }

        String numeroLote = MovimientoService.normalizarNumeroLote(r.numeroLote());
        LocalDate vencimiento = Vencimientos.finDeMes(r.fechaVencimiento());
        Lote otro = movimientoService.otroLoteConEseNumero(lote, numeroLote, r.unir());
        boolean cambiaNumero = !Objects.equals(numeroLote, lote.getNumeroLote());

        if (cambiaNumero && otrasEntradas(entrada, historial) > 0) {
            // El lote tiene otras compras: solo esta estaba mal, así que solo sus unidades pasan al otro número
            if (yaSalieron > 0) {
                throw new ConflictoException(("De esta entrada ya salieron %d y el lote %s tiene otras compras: "
                        + "para cambiar el número, corrige el lote desde el producto")
                        .formatted(yaSalieron, MovimientoService.nombre(lote)));
            }
            Lote destino = otro != null ? otro : lotes.save(new Lote(lote.getProducto(), numeroLote, vencimiento));
            destino.corregir(numeroLote, vencimiento);
            lote.fijarCantidad(lote.getCantidadActual() - entrada.getCantidad());
            destino.fijarCantidad(destino.getCantidadActual() + r.cantidad());
            corregirCantidadYCosto(entrada, r.cantidad(), r.costo());
            entrada.pasarAlLote(destino);
            rehacer(lote);
            rehacer(destino);
            return detalle(entrada);
        }

        if (r.cantidad() != entrada.getCantidad() || !mismoCosto(r.costo(), entrada.getCostoUnitario())) {
            lote.fijarCantidad(lote.getCantidadActual() + r.cantidad() - entrada.getCantidad());
            corregirCantidadYCosto(entrada, r.cantidad(), r.costo());
            rehacer(lote);
        }
        movimientoService.renombrarOUnir(lote, otro, numeroLote, vencimiento);
        return detalle(entrada);
    }

    /** Elimina la entrada: sus unidades salen del stock y su monto, de las compras. Si ya salió alguna, 409. */
    public void eliminar(Long id) {
        Movimiento entrada = bloquear(id);
        Lote lote = entrada.getLote();
        List<Movimiento> historial = movimientos.findByLoteIdOrderById(lote.getId());
        int yaSalieron = RecuentoDeLote.yaSalieron(entrada, historial);
        if (yaSalieron > 0) {
            throw new ConflictoException("No se puede eliminar: de esta entrada ya salieron %d. Corrige la cantidad"
                    .formatted(yaSalieron));
        }
        if (dioElCosto(entrada)) {
            compraAnterior(entrada).ifPresent(
                    anterior -> lote.getProducto().setCosto(anterior.getCostoUnitario()));
        }
        lote.fijarCantidad(lote.getCantidadActual() - entrada.getCantidad());
        movimientos.delete(entrada);
        if (historial.size() == 1) {
            lotes.delete(lote); // solo existía por esta entrada
        } else {
            rehacer(lote);
        }
    }

    // ------------------------------------------------------------------ piezas

    private EntradaDetalle detalle(Movimiento entrada) {
        List<Movimiento> historial = movimientos.findByLoteIdOrderById(entrada.getLote().getId());
        return EntradaDetalle.de(entrada, RecuentoDeLote.yaSalieron(entrada, historial),
                otrasEntradas(entrada, historial), dioElCosto(entrada) && compraAnterior(entrada).isEmpty());
    }

    /** La entrada, con su lote bloqueado hasta que termine la transacción (nadie más saca unidades mientras tanto). */
    private Movimiento bloquear(Long id) {
        Long loteId = movimientos.loteDe(id).orElseThrow(() -> noExiste(id));
        lotes.buscarBloqueado(loteId);
        return movimientos.findById(id).filter(CorreccionEntradaService::esCompra).orElseThrow(() -> noExiste(id));
    }

    private void corregirCantidadYCosto(Movimiento entrada, int cantidad, BigDecimal costo) {
        if (!mismoCosto(costo, entrada.getCostoUnitario()) && dioElCosto(entrada)) {
            entrada.getLote().getProducto().setCosto(costo); // con él se calculan los precios de los pedidos nuevos
        }
        entrada.corregir(cantidad, costo);
    }

    private void rehacer(Lote lote) {
        RecuentoDeLote.rehacer(lote, movimientos.findByLoteIdOrderById(lote.getId()));
    }

    /**
     * ¿El costo del producto es el de esta entrada? Sí, si es la última compra con costo y después no se cambió a
     * mano en el producto.
     */
    private boolean dioElCosto(Movimiento entrada) {
        Producto producto = entrada.getLote().getProducto();
        return mismoCosto(producto.getCosto(), entrada.getCostoUnitario())
                && otrasComprasConCosto(entrada).stream().allMatch(m -> m.getId() < entrada.getId());
    }

    private Optional<Movimiento> compraAnterior(Movimiento entrada) {
        return otrasComprasConCosto(entrada).stream().filter(m -> m.getId() < entrada.getId()).findFirst();
    }

    /** De la más reciente a la más antigua. */
    private List<Movimiento> otrasComprasConCosto(Movimiento entrada) {
        return movimientos.entradasConCosto(entrada.getLote().getProducto().getId()).stream()
                .filter(m -> !m.getId().equals(entrada.getId())).toList();
    }

    private static int otrasEntradas(Movimiento entrada, List<Movimiento> historial) {
        return (int) historial.stream()
                .filter(m -> m.getTipo() == TipoMovimiento.ENTRADA && !m.getId().equals(entrada.getId())).count();
    }

    private static boolean mismoCosto(BigDecimal uno, BigDecimal otro) {
        return uno == null || otro == null ? uno == otro : uno.compareTo(otro) == 0;
    }

    private static boolean esCompra(Movimiento m) {
        return m.getTipo() == TipoMovimiento.ENTRADA && !m.isInicial();
    }

    private static RecursoNoEncontradoException noExiste(Long id) {
        return new RecursoNoEncontradoException("No existe la entrada con id " + id);
    }
}

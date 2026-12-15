package com.evamoreno.inventario.pedido;

import java.net.URI;
import java.time.LocalDate;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import com.evamoreno.inventario.common.Pagina;
import com.evamoreno.inventario.pedido.PedidoDto.ActualizarRequest;
import com.evamoreno.inventario.pedido.PedidoDto.CorreccionRequest;
import com.evamoreno.inventario.pedido.PedidoDto.CrearRequest;
import com.evamoreno.inventario.pedido.PedidoDto.DespacharRequest;
import com.evamoreno.inventario.pedido.PedidoDto.Detalle;
import com.evamoreno.inventario.pedido.PedidoDto.ItemActualizarRequest;
import com.evamoreno.inventario.pedido.PedidoDto.ItemRequest;
import com.evamoreno.inventario.pedido.PedidoDto.LotesElegidosRequest;
import com.evamoreno.inventario.pedido.PedidoDto.Numeracion;
import com.evamoreno.inventario.pedido.PedidoDto.NumeracionRequest;
import com.evamoreno.inventario.pedido.PedidoDto.OpcionesDeLotes;
import com.evamoreno.inventario.pedido.PedidoDto.PagoRequest;
import com.evamoreno.inventario.pedido.PedidoDto.PlazoRequest;
import com.evamoreno.inventario.pedido.PedidoDto.PorComprar;
import com.evamoreno.inventario.pedido.PedidoDto.Resumen;
import com.evamoreno.inventario.pedido.PedidoDto.VincularProductoRequest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/pedidos")
@Tag(name = "Pedidos", description = "Pedidos por cliente: borrador con faltantes, despacho por lotes y nota de pedido")
public class PedidoController {

    private static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final PedidoService service;
    private final DespachadosService despachados;

    public PedidoController(PedidoService service, DespachadosService despachados) {
        this.service = service;
        this.despachados = despachados;
    }

    // ------------------------------------------------------------------ consultas

    @GetMapping
    @Operation(summary = "Listar pedidos (del más reciente al más antiguo)")
    public Pagina<Resumen> listar(
            @Parameter(description = "BORRADOR, DESPACHADO o ANULADO") @RequestParam(required = false) EstadoPedido estado,
            @RequestParam(required = false) Long clienteId,
            @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "20") int tamano) {
        return service.listar(estado, clienteId, pagina, tamano);
    }

    @GetMapping("/despachados")
    @Operation(summary = "Pedidos despachados, del más reciente al más antiguo según la fecha de despacho",
            description = "Busca por nombre del cliente o de su local, o por N° de nota, en un rango de fechas "
                    + "opcional (sin fechas: todo el historial). Trae cuántos pedidos y cuánto suma cada día.")
    public PedidoDto.Despachados despachados(@RequestParam(required = false) String buscar,
            @Parameter(description = "Primer día, inclusive (aaaa-mm-dd)") @RequestParam(required = false) LocalDate desde,
            @Parameter(description = "Último día, inclusive (aaaa-mm-dd)") @RequestParam(required = false) LocalDate hasta,
            @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "50") int tamano) {
        return despachados.buscar(buscar, desde, hasta, pagina, tamano);
    }

    @GetMapping("/{id}/precio-sugerido")
    @Operation(summary = "Precio que se propone para un producto en este pedido",
            description = "El precio especial que ya se le dio a ese cliente (el último escrito a mano), o costo + "
                    + "porcentaje si no tiene.")
    public PedidoDto.PrecioSugerido precioSugerido(@PathVariable Long id, @RequestParam Long productoId) {
        return service.precioSugerido(id, productoId);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Ver un pedido con sus ítems, su total y lo que falta")
    public Detalle obtener(@PathVariable Long id) {
        return service.obtener(id);
    }

    @GetMapping("/por-comprar")
    @Operation(summary = "Lista \"Por comprar\"",
            description = "Lo que falta de cada producto sumando todos los pedidos pendientes, con los pedidos que lo "
                    + "esperan, y los ítems a mano que aún no están en el catálogo.")
    public PorComprar porComprar() {
        return service.porComprar();
    }

    // ------------------------------------------------------------------ cabecera

    @PostMapping
    @Operation(summary = "Crear un pedido (borrador)",
            description = "Usa el porcentaje del cliente. Si el cliente aún no tiene uno, hay que enviarlo y se le "
                    + "guarda. Si el cliente tiene varios locales, hay que indicar el local.")
    public ResponseEntity<Detalle> crear(@Valid @RequestBody CrearRequest request) {
        Detalle creado = service.crear(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(creado.id()).toUri();
        return ResponseEntity.created(location).body(creado);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Cambiar el local, el porcentaje o la nota de un borrador",
            description = "Al cambiar el porcentaje se recalculan los precios que no se escribieron a mano.")
    public Detalle actualizar(@PathVariable Long id, @Valid @RequestBody ActualizarRequest request) {
        return service.actualizar(id, request);
    }

    @PostMapping("/{id}/despachar")
    @Operation(summary = "Despachar el pedido",
            description = "Exige que todo tenga precio. Descuenta los lotes (primero el que vence antes) y, si es "
                    + "una nota de pedido, le asigna su número (\"Solo tabla\" no consume la numeración). "
                    + "Si faltan unidades, solo se despacha con entregarLoDisponible = true: se entrega lo que hay "
                    + "y lo que falta pasa a un pedido nuevo (saldo). Si algo falla, no cambia nada.")
    public Detalle despachar(@PathVariable Long id, @RequestBody(required = false) DespacharRequest request) {
        return service.despachar(id, request != null && Boolean.TRUE.equals(request.entregarLoDisponible()));
    }

    @PostMapping("/{id}/unir")
    @Operation(summary = "Unir a su nota lo que ya hay de un saldo",
            description = "Las unidades disponibles del saldo pasan a la nota original como una corrección (salen de "
                    + "los lotes, la nota conserva su número y queda en su historial). Lo que todavía falta sigue en el "
                    + "saldo; si pasa todo, el saldo se borra. Devuelve la nota original.")
    public Detalle unirSaldo(@PathVariable Long id) {
        return service.unirSaldo(id);
    }

    @PostMapping("/{id}/primero")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Pasar un pedido pendiente al primer lugar de la fila",
            description = "Se queda primero con el stock que necesita; los demás pendientes muestran lo que les falte.")
    public void atenderPrimero(@PathVariable Long id) {
        service.atenderPrimero(id);
    }

    @PostMapping("/{id}/bajar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Bajar un pedido pendiente un lugar en la fila",
            description = "El que le seguía pasa antes y se queda primero con el stock. Si ya es el último, no cambia "
                    + "nada.")
    public void bajarUnLugar(@PathVariable Long id) {
        service.bajarUnLugar(id);
    }

    @PostMapping("/{id}/anular")
    @Operation(summary = "Anular un borrador (libera el stock que tenía separado)")
    public Detalle anular(@PathVariable Long id) {
        return service.anular(id);
    }

    // ------------------------------------------------------------------ corrección

    @PostMapping("/{id}/correcciones")
    @Operation(summary = "Corregir un pedido despachado",
            description = "Cambiar cantidades (0 = quitar), precios, o agregar ítems, con un motivo opcional. Lo "
                    + "devuelto vuelve al lote del que salió (si salió de varios, se indica a cuál); lo agregado "
                    + "sale por FEFO. Con 'reparto' se elige de qué lotes salen las unidades de un ítem. Todo se "
                    + "aplica junto o nada, y queda en el historial del pedido.")
    public Detalle corregir(@PathVariable Long id, @Valid @RequestBody CorreccionRequest request) {
        return service.corregir(id, request);
    }

    // ------------------------------------------------------------------ cobro

    @PutMapping("/{id}/plazo")
    @Operation(summary = "Anotar cómo paga el cliente un pedido despachado",
            description = "plazoDias: 0 = contado; N = crédito a N días desde el despacho; vacío = sin anotar. "
                    + "El plazo queda como el habitual del cliente para sus próximos pedidos.")
    public Detalle definirPlazo(@PathVariable Long id, @Valid @RequestBody PlazoRequest request) {
        return service.definirPlazo(id, request.plazoDias());
    }

    @PostMapping("/{id}/pagos")
    @Operation(summary = "Registrar un pago (total o parcial) de un pedido despachado")
    public Detalle registrarPago(@PathVariable Long id, @Valid @RequestBody PagoRequest request) {
        return service.registrarPago(id, request);
    }

    @DeleteMapping("/{id}/pagos/{pagoId}")
    @Operation(summary = "Eliminar un pago mal registrado")
    public Detalle eliminarPago(@PathVariable Long id, @PathVariable Long pagoId) {
        return service.eliminarPago(id, pagoId);
    }

    // ------------------------------------------------------------------ ítems

    @PostMapping("/{id}/items")
    @Operation(summary = "Agregar un ítem",
            description = "Con productoId, del catálogo (precio = costo + porcentaje, salvo que se envíe uno). "
                    + "Sin productoId, ítem a mano con su descripción. Devuelve el pedido con el total actualizado.")
    public Detalle agregarItem(@PathVariable Long id, @Valid @RequestBody ItemRequest request) {
        return service.agregarItem(id, request);
    }

    @PutMapping("/{id}/items/{itemId}")
    @Operation(summary = "Cambiar la cantidad o el precio de un ítem")
    public Detalle actualizarItem(@PathVariable Long id, @PathVariable Long itemId,
            @Valid @RequestBody ItemActualizarRequest request) {
        return service.actualizarItem(id, itemId, request);
    }

    @DeleteMapping("/{id}/items/{itemId}")
    @Operation(summary = "Quitar un ítem")
    public Detalle eliminarItem(@PathVariable Long id, @PathVariable Long itemId) {
        return service.eliminarItem(id, itemId);
    }

    @PutMapping("/{id}/items/{itemId}/producto")
    @Operation(summary = "Convertir un ítem escrito a mano en un producto del inventario",
            description = "Por ejemplo, después de registrar el producto. Conserva la cantidad y el precio; "
                    + "si no tenía precio, se calcula (costo + porcentaje).")
    public Detalle vincularProducto(@PathVariable Long id, @PathVariable Long itemId,
            @Valid @RequestBody VincularProductoRequest request) {
        return service.vincularProducto(id, itemId, request.productoId());
    }

    @GetMapping("/{id}/items/{itemId}/lotes")
    @Operation(summary = "Ver entre qué lotes se puede elegir para un ítem pendiente",
            description = "Cuántas unidades le tocan en la fila (los lotes elegidos deben sumar eso) y cuántas puede "
                    + "usar de cada lote.")
    public OpcionesDeLotes opcionesDeLotes(@PathVariable Long id, @PathVariable Long itemId) {
        return service.opcionesDeLotes(id, itemId);
    }

    @PutMapping("/{id}/items/{itemId}/lotes")
    @Operation(summary = "Elegir a mano de qué lotes sale un ítem pendiente",
            description = "Por ejemplo, todo de un lote. Se ve en el pedido y en la hoja para alistar, y al despachar "
                    + "salen esos lotes. Si después cambia la cantidad del ítem o ya no hay esas unidades, vuelve a "
                    + "lo automático.")
    public Detalle elegirLotes(@PathVariable Long id, @PathVariable Long itemId,
            @Valid @RequestBody LotesElegidosRequest request) {
        return service.elegirLotes(id, itemId, request);
    }

    @DeleteMapping("/{id}/items/{itemId}/lotes")
    @Operation(summary = "Volver a lo automático: primero el lote que vence antes")
    public Detalle lotesAutomaticos(@PathVariable Long id, @PathVariable Long itemId) {
        return service.lotesAutomaticos(id, itemId);
    }

    // ------------------------------------------------------------------ nota de pedido

    @GetMapping("/{id}/nota.pdf")
    @Operation(summary = "Descargar la nota de pedido en PDF",
            description = "Para imprimir o enviar al cliente. En un borrador sale sin número ni lotes.")
    public ResponseEntity<byte[]> notaPdf(@PathVariable Long id) {
        NotaPedido nota = service.nota(id);
        return archivo(NotaPedidoPdf.generar(nota), MediaType.APPLICATION_PDF, nota.nombreArchivo() + ".pdf");
    }

    @GetMapping("/{id}/nota.xlsx")
    @Operation(summary = "Descargar la nota de pedido en Excel",
            description = "El mismo contenido que el PDF, para tenerlo a la mano al facturar.")
    public ResponseEntity<byte[]> notaExcel(@PathVariable Long id) {
        NotaPedido nota = service.nota(id);
        return archivo(NotaPedidoExcel.generar(nota), XLSX, nota.nombreArchivo() + ".xlsx");
    }

    @GetMapping("/{id}/cotizacion.pdf")
    @Operation(summary = "Descargar la cotización de un pedido pendiente en PDF",
            description = "Para el cliente: una fila por producto con la cantidad pedida y su precio. Lleva el lote "
                    + "que vence antes de los que tiene separados; si no hay, el último lote que se compró "
                    + "(si no está vencido).")
    public ResponseEntity<byte[]> cotizacionPdf(@PathVariable Long id) {
        NotaPedido nota = service.cotizacion(id);
        return archivo(NotaPedidoPdf.generar(nota), MediaType.APPLICATION_PDF, nota.nombreArchivo() + ".pdf");
    }

    @GetMapping("/{id}/alistar.pdf")
    @Operation(summary = "Descargar la hoja para alistar un pedido pendiente en PDF",
            description = "Para sacar la mercadería antes de despachar: una fila por lote (los mismos que saldrán "
                    + "al despachar) y una fila \"FALTA\" con lo que todavía no hay. Sin precios.")
    public ResponseEntity<byte[]> alistarPdf(@PathVariable Long id) {
        NotaPedido nota = service.alistar(id);
        return archivo(NotaPedidoPdf.generar(nota), MediaType.APPLICATION_PDF, nota.nombreArchivo() + ".pdf");
    }

    /** El PDF se abre en el navegador (para verlo e imprimirlo); el Excel se descarga. */
    private static ResponseEntity<byte[]> archivo(byte[] contenido, MediaType tipo, String nombre) {
        ContentDisposition.Builder disposicion = MediaType.APPLICATION_PDF.equals(tipo)
                ? ContentDisposition.inline()
                : ContentDisposition.attachment();
        return ResponseEntity.ok()
                .contentType(tipo)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposicion.filename(nombre).build().toString())
                .body(contenido);
    }

    // ------------------------------------------------------------------ numeración

    @GetMapping("/numeracion")
    @Operation(summary = "Ver qué número tendrá la próxima nota de pedido")
    public Numeracion numeracion() {
        return service.numeracion();
    }

    @PutMapping("/numeracion")
    @Operation(summary = "Fijar el número de la próxima nota de pedido",
            description = "A partir de ahí, cada despacho suma 1.")
    public Numeracion configurarNumeracion(@Valid @RequestBody NumeracionRequest request) {
        return service.configurarNumeracion(request);
    }
}

package com.evamoreno.inventario.facturacion;

import java.io.IOException;
import java.time.LocalDate;

import org.springframework.http.CacheControl;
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
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.evamoreno.inventario.facturacion.FacturacionDto.AnularRequest;
import com.evamoreno.inventario.facturacion.FacturacionDto.Comprobante;
import com.evamoreno.inventario.facturacion.FacturacionDto.Configuracion;
import com.evamoreno.inventario.facturacion.FacturacionDto.ConfiguracionRequest;
import com.evamoreno.inventario.facturacion.FacturacionDto.CuentaRequest;
import com.evamoreno.inventario.facturacion.FacturacionDto.EmitirRequest;
import com.evamoreno.inventario.facturacion.FacturacionDto.Listado;
import com.evamoreno.inventario.facturacion.FacturacionDto.Propuesta;
import com.evamoreno.inventario.facturacion.FacturacionDto.VistaPreviaRequest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/facturacion")
@Tag(name = "Facturación", description = "Facturas, boletas y notas de crédito electrónicas, enviadas directo a SUNAT")
class FacturacionController {

    private final FacturacionService service;
    private final ConfiguracionFacturacion configuracion;

    FacturacionController(FacturacionService service, ConfiguracionFacturacion configuracion) {
        this.service = service;
        this.configuracion = configuracion;
    }

    // ------------------------------------------------------------------ comprobantes

    @GetMapping("/pedidos/{id}")
    @Operation(summary = "Ver cómo saldría la factura o boleta de un pedido despachado, antes de emitirla")
    public Propuesta propuesta(@PathVariable Long id) {
        return service.propuesta(id);
    }

    @GetMapping("/pedidos/{id}/vista-previa")
    @Operation(summary = "Ver en PDF cómo saldría la factura o boleta con lo elegido, antes de emitirla",
            description = "No se guarda, no usa número ni se envía a SUNAT. Revisa lo mismo que al emitir.")
    public ResponseEntity<byte[]> vistaPrevia(@PathVariable Long id, @Valid VistaPreviaRequest datos) {
        return pdf(service.vistaPrevia(id, datos), CacheControl.noStore());
    }

    @PostMapping("/pedidos/{id}")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Emitir la factura o boleta de un pedido y enviarla a SUNAT",
            description = "Si SUNAT no responde, queda POR_ENVIAR y la app la vuelve a enviar sola.")
    public Comprobante emitir(@PathVariable Long id, @Valid @RequestBody EmitirRequest datos) {
        return service.emitir(id, datos);
    }

    @PostMapping("/comprobantes/{id}/enviar")
    @Operation(summary = "Enviar ahora un comprobante que sigue sin respuesta de SUNAT")
    public Comprobante enviar(@PathVariable Long id) {
        return service.enviar(id);
    }

    @PostMapping("/comprobantes/{id}/anular")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Anular una factura o boleta aceptada con una nota de crédito por el total",
            description = "Devuelve la nota de crédito. Cuando SUNAT la acepta, la nota de pedido se puede corregir y "
                    + "facturar de nuevo.")
    public Comprobante anular(@PathVariable Long id, @Valid @RequestBody AnularRequest datos) {
        return service.anular(id, datos);
    }

    @GetMapping("/comprobantes")
    @Operation(summary = "Comprobantes emitidos, del más reciente al más antiguo",
            description = "Busca por cliente, RUC o DNI, o número. Trae cuánto suman: las notas de crédito restan y los "
                    + "rechazados no cuentan.")
    public Listado listar(
            @Parameter(description = "Primer día, inclusive (aaaa-mm-dd)") @RequestParam(required = false) LocalDate desde,
            @Parameter(description = "Último día, inclusive (aaaa-mm-dd)") @RequestParam(required = false) LocalDate hasta,
            @RequestParam(required = false) String buscar,
            @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "50") int tamano) {
        return service.listar(desde, hasta, buscar, pagina, tamano);
    }

    @GetMapping("/comprobantes/descarga")
    @Operation(summary = "Descargar los comprobantes de un periodo (.zip)",
            description = "Trae el registro de ventas en Excel y, de cada comprobante, su PDF, su XML y la constancia de "
                    + "SUNAT.")
    public void descargar(@RequestParam LocalDate desde, @RequestParam LocalDate hasta, HttpServletResponse respuesta)
            throws IOException {
        service.exigirDescarga(desde, hasta);
        String nombre = "comprobantes-" + desde + (desde.equals(hasta) ? "" : "-al-" + hasta) + ".zip";
        respuesta.setContentType("application/zip");
        respuesta.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(nombre).build().toString());
        service.descargar(desde, hasta, respuesta.getOutputStream()); // se arma mientras se envía
    }

    @GetMapping("/comprobantes/{id}/pdf")
    @Operation(summary = "Ver la factura, boleta o nota de crédito en PDF")
    public ResponseEntity<byte[]> pdf(@PathVariable Long id) {
        return pdf(service.pdf(id), CacheControl.empty());
    }

    private static ResponseEntity<byte[]> pdf(FacturacionService.Pdf pdf, CacheControl cache) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(cache)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(pdf.nombre()).build().toString())
                .body(pdf.contenido());
    }

    // ------------------------------------------------------------------ configuración

    @GetMapping
    @Operation(summary = "Ver los datos de facturación y las cuentas bancarias")
    public Configuracion obtener() {
        return configuracion.obtener();
    }

    @PutMapping
    @Operation(summary = "Cambiar los datos de facturación")
    public Configuracion guardar(@Valid @RequestBody ConfiguracionRequest datos) {
        return configuracion.guardar(datos);
    }

    @PostMapping("/cuentas")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Agregar una cuenta bancaria", description = "Salen al final de la factura")
    public Configuracion agregarCuenta(@Valid @RequestBody CuentaRequest datos) {
        return configuracion.agregarCuenta(datos);
    }

    @PutMapping("/cuentas/{id}")
    @Operation(summary = "Cambiar una cuenta bancaria")
    public Configuracion cambiarCuenta(@PathVariable Long id, @Valid @RequestBody CuentaRequest datos) {
        return configuracion.cambiarCuenta(id, datos);
    }

    @DeleteMapping("/cuentas/{id}")
    @Operation(summary = "Quitar una cuenta bancaria")
    public Configuracion quitarCuenta(@PathVariable Long id) {
        return configuracion.quitarCuenta(id);
    }

    @GetMapping("/cuentas/{id}/logo")
    @Operation(summary = "Ver el logo del banco (PNG)", description = "204 si no tiene")
    public ResponseEntity<byte[]> logo(@PathVariable Long id) {
        byte[] imagen = configuracion.logo(id);
        return imagen == null ? ResponseEntity.noContent().build()
                : ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore()).body(imagen);
    }

    @PostMapping(value = "/cuentas/{id}/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Subir o cambiar el logo del banco (PNG o JPG)")
    public Configuracion subirLogo(@PathVariable Long id, @RequestPart("archivo") MultipartFile archivo)
            throws IOException {
        return configuracion.cambiarLogo(id, archivo.getBytes());
    }

    @DeleteMapping("/cuentas/{id}/logo")
    @Operation(summary = "Quitar el logo del banco", description = "En la factura sale el nombre del banco")
    public Configuracion quitarLogo(@PathVariable Long id) {
        return configuracion.cambiarLogo(id, null);
    }
}

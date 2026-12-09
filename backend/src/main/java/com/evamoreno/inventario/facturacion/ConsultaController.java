package com.evamoreno.inventario.facturacion;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.evamoreno.inventario.facturacion.FacturacionDto.Consultado;
import com.evamoreno.inventario.facturacion.FacturacionDto.DatosConsulta;
import com.evamoreno.inventario.facturacion.FacturacionDto.Emisor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;

/** Pública: no pide haber iniciado sesión (ver SeguridadConfig). */
@RestController
@RequestMapping("/api/consulta")
@Tag(name = "Consulta de comprobantes", description = "Pública: el cliente ve y descarga su comprobante sin cuenta")
class ConsultaController {

    private final ConsultaPublica consulta;

    ConsultaController(ConsultaPublica consulta) {
        this.consulta = consulta;
    }

    @GetMapping
    @Operation(summary = "Quién emite los comprobantes (razón social y RUC)")
    public Emisor emisor() {
        return consulta.emisor();
    }

    @GetMapping("/comprobante")
    @Operation(summary = "Buscar un comprobante con su número, fecha de emisión, total y el RUC o DNI del cliente",
            description = "404 si algún dato no coincide, sin decir cuál; 429 tras muchos intentos fallidos.")
    public ResponseEntity<Consultado> consultar(DatosConsulta datos, HttpServletRequest peticion) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(consulta.consultar(datos, peticion.getRemoteAddr()));
    }

    @GetMapping("/comprobante/pdf")
    @Operation(summary = "Descargar el PDF del comprobante", description = "Con los mismos 4 datos")
    public ResponseEntity<byte[]> pdf(DatosConsulta datos, HttpServletRequest peticion) {
        FacturacionService.Pdf pdf = consulta.pdf(datos, peticion.getRemoteAddr());
        return archivo(pdf.nombre(), MediaType.APPLICATION_PDF, pdf.contenido());
    }

    @GetMapping("/comprobante/xml")
    @Operation(summary = "Descargar el XML firmado del comprobante", description = "Con los mismos 4 datos")
    public ResponseEntity<byte[]> xml(DatosConsulta datos, HttpServletRequest peticion) {
        ConsultaPublica.Archivo xml = consulta.xml(datos, peticion.getRemoteAddr());
        return archivo(xml.nombre(), MediaType.APPLICATION_XML, xml.contenido());
    }

    private static ResponseEntity<byte[]> archivo(String nombre, MediaType tipo, byte[] contenido) {
        return ResponseEntity.ok().contentType(tipo).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(nombre).build()
                        .toString())
                .body(contenido);
    }
}

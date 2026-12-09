package com.evamoreno.inventario.negocio;

import java.io.IOException;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/negocio")
@Tag(name = "Negocio", description = "Datos del negocio que aparecen en el encabezado de la nota de pedido")
public class NegocioController {

    private final NegocioService service;
    private final LogoService logo;

    public NegocioController(NegocioService service, LogoService logo) {
        this.service = service;
        this.logo = logo;
    }

    @GetMapping
    @Operation(summary = "Ver los datos del negocio")
    public NegocioDto obtener() {
        return service.obtener();
    }

    @PutMapping
    @Operation(summary = "Cambiar los datos del negocio")
    public NegocioDto actualizar(@Valid @RequestBody NegocioDto datos) {
        return service.actualizar(datos);
    }

    @GetMapping("/logo")
    @Operation(summary = "Ver el logo (PNG)", description = "204 si no hay logo")
    public ResponseEntity<byte[]> logo() {
        byte[] imagen = logo.obtener();
        return imagen == null ? ResponseEntity.noContent().build()
                : ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore()).body(imagen);
    }

    @PostMapping(value = "/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Subir o cambiar el logo (PNG o JPG)",
            description = "Sale en el PDF de la nota de pedido, la cotización y el catálogo")
    public void subirLogo(@RequestPart("archivo") MultipartFile archivo) throws IOException {
        logo.guardar(archivo.getBytes());
    }

    @DeleteMapping("/logo")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Quitar el logo")
    public void quitarLogo() {
        logo.quitar();
    }
}

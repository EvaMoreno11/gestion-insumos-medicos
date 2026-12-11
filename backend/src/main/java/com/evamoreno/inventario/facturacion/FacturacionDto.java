package com.evamoreno.inventario.facturacion;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.evamoreno.inventario.common.Pagina;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Peticiones y respuestas de facturación. */
public final class FacturacionDto {

    private FacturacionDto() {
    }

    // ------------------------------------------------------------------ configuración

    /** @param certificado hasta cuándo vale el certificado digital; null si la facturación está apagada */
    public record Configuracion(Ambiente ambiente, Certificado certificado, String ruc, String razonSocial,
            String descripcion, String correo, String serieFactura, String serieBoleta, String serieNotaFactura,
            String serieNotaBoleta, List<Cuenta> cuentas) {
    }

    /**
     * @param vence    el último día en que vale (dura 3 años); null si no se pudo abrir
     * @param problema por qué no se pudo abrir: falta, o la contraseña no es la suya
     */
    public record Certificado(LocalDate vence, String problema) {
    }

    public record ConfiguracionRequest(
            @Schema(example = "20000000001")
            @NotBlank(message = "El RUC es obligatorio")
            String ruc,

            @Schema(description = "Como figura en la ficha RUC", example = "EMPRESA DEMO S.A.C.")
            @NotBlank(message = "La razón social es obligatoria")
            @Size(max = 200, message = "Máximo 200 caracteres")
            String razonSocial,

            @Schema(description = "A qué se dedica el negocio. Solo sale en la factura")
            @Size(max = 300, message = "Máximo 300 caracteres")
            String descripcion,

            @Email(message = "No es un correo válido")
            @Size(max = 100, message = "Máximo 100 caracteres")
            String correo,

            @Schema(example = "F002")
            @NotNull(message = "La serie es obligatoria")
            @Pattern(regexp = "F[A-Z0-9]{3}", message = "Empieza con F y tiene 4 letras o números, p. ej. F002")
            String serieFactura,

            @Schema(example = "B002")
            @NotNull(message = "La serie es obligatoria")
            @Pattern(regexp = "B[A-Z0-9]{3}", message = "Empieza con B y tiene 4 letras o números, p. ej. B002")
            String serieBoleta,

            @Schema(description = "Notas de crédito que anulan una factura; si no se envía, no cambia", example = "FC02")
            @Pattern(regexp = "F[A-Z0-9]{3}", message = "Empieza con F y tiene 4 letras o números, p. ej. FC02")
            String serieNotaFactura,

            @Schema(description = "Notas de crédito que anulan una boleta; si no se envía, no cambia", example = "BC02")
            @Pattern(regexp = "B[A-Z0-9]{3}", message = "Empieza con B y tiene 4 letras o números, p. ej. BC02")
            String serieNotaBoleta) {
    }

    /** @param conLogo si tiene el logo del banco; si no, en la factura sale su nombre */
    public record Cuenta(Long id, String banco, String numero, String cci, boolean conLogo) {
    }

    public record CuentaRequest(
            @Schema(example = "Banco Demo")
            @NotBlank(message = "El banco es obligatorio")
            @Size(max = 40, message = "Máximo 40 caracteres")
            String banco,

            @Schema(example = "000-0000000-0-01")
            @NotBlank(message = "El número de cuenta es obligatorio")
            @Size(max = 30, message = "Máximo 30 caracteres")
            String numero,

            @Schema(example = "002-000-000000000001-01")
            @Size(max = 30, message = "Máximo 30 caracteres")
            String cci) {
    }

    // ------------------------------------------------------------------ comprobantes

    /**
     * @param numero  "F002-000012"
     * @param mensaje si se aceptó, las observaciones de SUNAT (null si no hay); si no, por qué no se envió o se rechazó
     * @param motivo  solo en una nota de crédito: por qué se anuló
     */
    public record Comprobante(Long id, TipoComprobante tipo, String numero, Instant emitidoEn, BigDecimal total,
            EstadoComprobante estado, String mensaje, String motivo) {
    }

    /**
     * La facturación de un pedido despachado con nota.
     *
     * @param comprobante su factura o boleta (la última, si SUNAT rechazó alguna o se anuló); null si no se ha
     *                    facturado
     * @param notaCredito la última que anula {@code comprobante}; si SUNAT la aceptó, el comprobante está anulado y el
     *                    pedido se puede corregir y facturar de nuevo
     */
    public record DelPedido(Ambiente ambiente, Comprobante comprobante, Comprobante notaCredito) {
    }

    public record AnularRequest(
            @Schema(description = "Sale en la nota de crédito", example = "El cliente devolvió el pedido")
            @NotBlank(message = "Escribe el motivo")
            @Size(max = 250, message = "Máximo 250 caracteres")
            String motivo) {
    }

    /**
     * Un comprobante en la pantalla Facturas.
     *
     * @param documento  RUC o DNI del cliente; null si es una boleta sin documento
     * @param anuladoCon la nota de crédito aceptada que lo anula
     * @param modifica   en una nota de crédito, la factura o boleta que anula
     * @param nota       número de la nota de pedido
     */
    public record EnLista(Long id, Long pedidoId, TipoComprobante tipo, String numero, Instant emitidoEn,
            String documento, String cliente, BigDecimal gravada, BigDecimal igv, BigDecimal total,
            EstadoComprobante estado, String anuladoCon, String modifica, String motivo, String nota) {
    }

    /**
     * Los comprobantes de un periodo.
     *
     * @param total lo facturado: las notas de crédito restan y los rechazados no cuentan
     */
    public record Listado(Ambiente ambiente, BigDecimal total, BigDecimal igv, Pagina<EnLista> comprobantes) {
    }

    /**
     * Lo que se propone para facturar un pedido.
     *
     * @param documento RUC o DNI del cliente; null si no lo tiene
     * @param direccion la de la última factura o boleta del local del pedido; si no tiene, la del local
     * @param local     nombre del local del pedido; null si no tiene
     * @param vence     hasta cuándo tiene crédito; null si paga al contado, ya pagó o el plazo ya pasó
     * @param plazoDias días de crédito del pedido, si tiene {@code vence}
     */
    public record Propuesta(Ambiente ambiente, String nota, TipoComprobante tipo, String documento, String nombre,
            String direccion, String local, LocalDate vence, Integer plazoDias, List<Linea> lineas, BigDecimal gravada,
            BigDecimal igv, BigDecimal total) {
    }

    // ------------------------------------------------------------------ consulta pública

    /** Quién emite: sale arriba en la página de consulta. Null si aún no se llenan los datos de facturación. */
    public record Emisor(String razonSocial, String ruc) {
    }

    /**
     * Los 4 datos que el cliente copia de su comprobante para verlo y descargarlo. Se reciben como texto para responder
     * con un mensaje claro si algo está mal escrito.
     *
     * @param numero    "F002-000123"
     * @param fecha     de emisión (aaaa-mm-dd)
     * @param total     "398.00"
     * @param documento RUC o DNI del cliente; vacío si es una boleta sin documento
     */
    public record DatosConsulta(String numero, String fecha, String total, String documento) {
    }

    /**
     * Lo que ve el cliente de su comprobante.
     *
     * @param ambiente   PRUEBAS si es de prueba (sin valor legal)
     * @param fecha      día de emisión
     * @param documento  RUC o DNI del cliente; null si es una boleta sin documento
     * @param anuladoCon la nota de crédito aceptada que lo anula, y {@code anuladoEl} su fecha
     * @param modifica   en una nota de crédito, la factura o boleta que anula
     */
    public record Consultado(TipoComprobante tipo, String numero, Ambiente ambiente, LocalDate fecha,
            String documento, String cliente, BigDecimal total, EstadoComprobante estado, String anuladoCon,
            LocalDate anuladoEl, String modifica) {
    }

    /** @param descripcion el producto y, en otro renglón, su lote */
    public record Linea(String descripcion, String unidad, int cantidad, BigDecimal precio, BigDecimal total) {
    }

    /** @param vence null = al contado (la boleta siempre) */
    public record EmitirRequest(
            @NotNull(message = "Elige factura o boleta")
            TipoComprobante tipo,

            @Schema(description = "RUC para una factura; RUC, DNI o vacío para una boleta", example = "20000000001")
            @Size(max = 11, message = "Máximo 11 dígitos")
            String documento,

            @Schema(description = "Razón social o nombre", example = "BOTICA EL EJEMPLO S.A.C.")
            @Size(max = 200, message = "Máximo 200 caracteres")
            String nombre,

            @Size(max = 200, message = "Máximo 200 caracteres")
            String direccion,

            LocalDate vence,

            @Schema(description = "El total que se revisó en la pantalla: si el pedido cambió mientras tanto, no se emite")
            @NotNull(message = "Falta el total")
            BigDecimal total) {
    }

    /** Lo elegido en la pantalla Facturar, para ver cómo saldría: lo mismo que {@link EmitirRequest}, sin el total. */
    public record VistaPreviaRequest(
            @NotNull(message = "Elige factura o boleta")
            TipoComprobante tipo,

            @Size(max = 11, message = "Máximo 11 dígitos")
            String documento,

            @Size(max = 200, message = "Máximo 200 caracteres")
            String nombre,

            @Size(max = 200, message = "Máximo 200 caracteres")
            String direccion,

            LocalDate vence) {

        EmitirRequest comoEmision() {
            return new EmitirRequest(tipo, documento, nombre, direccion, vence, null);
        }
    }
}

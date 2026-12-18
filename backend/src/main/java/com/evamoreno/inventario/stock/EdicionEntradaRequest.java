package com.evamoreno.inventario.stock;

import java.math.BigDecimal;
import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Corrección de una entrada (compra) mal registrada: lote, vencimiento, cantidad y costo.
 *
 * @param costo obligatorio, salvo en las entradas antiguas que se registraron sin costo
 * @param unir  confirma que, si ya hay otro lote de este producto con ese número, se unan (si no viene, es false)
 */
public record EdicionEntradaRequest(
        @Schema(description = "Vacío si el producto no tiene lote", example = "L230415")
        @Size(max = 50, message = "Máximo 50 caracteres")
        @Pattern(regexp = "^[\\sA-Za-z0-9./-]*$", message = "Solo letras, números, puntos, barras y guiones")
        String numeroLote,

        @Schema(description = "Vacío si no vence. Solo cuentan el mes y el año", example = "2027-03-31")
        LocalDate fechaVencimiento,

        @Schema(description = "Unidades que entraron en esa compra", example = "12")
        @NotNull(message = "La cantidad es obligatoria")
        @Positive(message = "Debe ser mayor que 0")
        @Max(value = 1_000_000, message = "Cantidad demasiado grande")
        Integer cantidad,

        @Schema(description = "Costo de compra por unidad", example = "8.50")
        @DecimalMin(value = "0", message = "Debe ser 0 o más")
        @DecimalMax(value = "1000000", message = "Costo demasiado grande")
        @Digits(integer = 8, fraction = 4, message = "Máximo 4 decimales")
        BigDecimal costo,

        Boolean unir) {
}

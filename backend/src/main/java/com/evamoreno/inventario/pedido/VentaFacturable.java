package com.evamoreno.inventario.pedido;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import com.evamoreno.inventario.cliente.Cliente;

/**
 * Un pedido despachado, con lo que hace falta para facturarlo.
 *
 * @param numero         número de la nota
 * @param localId        el local al que se entregó
 * @param local          su nombre; null si no tiene
 * @param direccionLocal su dirección
 * @param variosLocales  true si el cliente tiene más de un local
 * @param plazoDias      null = sin anotar; 0 = contado
 * @param vence          cuándo termina el crédito; null si no tiene
 */
public record VentaFacturable(String numero, Cliente cliente, Long localId, String local, String direccionLocal,
        boolean variosLocales, Integer plazoDias, LocalDate vence, boolean pagada, List<Linea> lineas) {

    /**
     * Una línea por lote, como en la nota.
     *
     * @param unidad      en qué se cuenta el producto ("Caja"); null si es un ítem escrito a mano
     * @param vencimiento mes y año (03/2027) o null
     */
    public record Linea(String descripcion, String presentacion, String marca, String unidad, String lote,
            String vencimiento, int cantidad, BigDecimal precio) {
    }
}

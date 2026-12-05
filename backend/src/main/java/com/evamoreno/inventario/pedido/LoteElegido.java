package com.evamoreno.inventario.pedido;

import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * Cuántas unidades de un ítem pendiente salen de un lote, elegido a mano con "Cambiar lotes" (ver
 * {@link PlanDeLotes}).
 */
@Embeddable
public class LoteElegido {

    @Column(name = "lote_id", nullable = false)
    private Long loteId;

    @Column(nullable = false)
    private int cantidad;

    protected LoteElegido() {
        // requerido por JPA
    }

    LoteElegido(Long loteId, int cantidad) {
        this.loteId = loteId;
        this.cantidad = cantidad;
    }

    public Long getLoteId() {
        return loteId;
    }

    public int getCantidad() {
        return cantidad;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof LoteElegido otro && Objects.equals(loteId, otro.loteId) && cantidad == otro.cantidad;
    }

    @Override
    public int hashCode() {
        return Objects.hash(loteId, cantidad);
    }
}

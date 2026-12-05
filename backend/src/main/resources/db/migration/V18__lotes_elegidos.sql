-- =====================================================================
-- V18: Lotes elegidos a mano en un pedido pendiente
--
-- Mientras un pedido está pendiente, cada ítem muestra de qué lotes saldría (se calcula: primero el que
-- vence antes, según su lugar en la fila). Con "Cambiar lotes" se puede elegir a mano, por ejemplo,
-- que salga todo de un lote: aquí se guarda esa elección (cuántas unidades de cada lote). Al despachar
-- salen esos lotes. Si la elección deja de servir (cambió la cantidad del ítem o ya no hay esas
-- unidades), el pedido vuelve a lo automático. Si se borra el ítem o el lote, la elección se borra.
-- Solo se agrega una tabla: no cambia nada de lo que ya existe.
-- =====================================================================

CREATE TABLE pedido_item_lote (
    pedido_item_id  BIGINT   NOT NULL REFERENCES pedido_item (id) ON DELETE CASCADE,
    lote_id         BIGINT   NOT NULL REFERENCES lote (id) ON DELETE CASCADE,
    cantidad        INTEGER  NOT NULL,

    CONSTRAINT pk_pedido_item_lote PRIMARY KEY (pedido_item_id, lote_id),
    CONSTRAINT ck_pedido_item_lote_cantidad CHECK (cantidad > 0)
);

CREATE INDEX ix_pedido_item_lote_lote ON pedido_item_lote (lote_id);

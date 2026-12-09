-- =====================================================================
-- V21: Anular facturas y boletas con una nota de crédito
--
-- La nota de crédito es un comprobante más (tipo NOTA_CREDITO), del mismo pedido, que apunta a la factura o boleta
-- que anula (modifica_id). Cuando SUNAT la acepta, la factura queda anulada (anulado_por) y la nota de pedido se
-- puede corregir y facturar de nuevo.
--
-- No borra ni cambia datos: agrega columnas, y amplía dos reglas para que admitan las notas de crédito.
-- =====================================================================

-- Series propias de las notas de crédito: F… si anulan una factura, B… si anulan una boleta
ALTER TABLE facturacion ADD COLUMN serie_nota_factura VARCHAR(4) NOT NULL DEFAULT 'FC02';
ALTER TABLE facturacion ADD COLUMN serie_nota_boleta VARCHAR(4) NOT NULL DEFAULT 'BC02';
ALTER TABLE facturacion ADD CONSTRAINT ck_facturacion_series_nota CHECK (
    serie_nota_factura ~ '^F[A-Z0-9]{3}$' AND serie_nota_boleta ~ '^B[A-Z0-9]{3}$'
    AND serie_nota_factura <> serie_factura AND serie_nota_boleta <> serie_boleta);

ALTER TABLE comprobante ALTER COLUMN tipo TYPE VARCHAR(12);
ALTER TABLE comprobante DROP CONSTRAINT ck_comprobante_tipo;
ALTER TABLE comprobante ADD CONSTRAINT ck_comprobante_tipo CHECK (tipo IN ('FACTURA', 'BOLETA', 'NOTA_CREDITO'));

ALTER TABLE comprobante ADD COLUMN modifica_id BIGINT REFERENCES comprobante (id); -- la factura o boleta que anula
ALTER TABLE comprobante ADD COLUMN motivo VARCHAR(250);                             -- sale en la nota de crédito
ALTER TABLE comprobante ADD COLUMN anulado_por BIGINT REFERENCES comprobante (id);  -- la nota de crédito aceptada
ALTER TABLE comprobante ADD CONSTRAINT ck_comprobante_nota CHECK (
    (tipo = 'NOTA_CREDITO') = (modifica_id IS NOT NULL) AND (modifica_id IS NULL OR motivo IS NOT NULL));

-- Un pedido tiene una sola factura o boleta válida: ya no cuenta la que SUNAT rechazó ni la que se anuló
CREATE UNIQUE INDEX uk_comprobante_pedido_vigente ON comprobante (ambiente, pedido_id)
    WHERE tipo <> 'NOTA_CREDITO' AND estado <> 'RECHAZADO' AND anulado_por IS NULL;
DROP INDEX uk_comprobante_pedido;

-- Una factura se anula con una sola nota de crédito (si SUNAT la rechaza, se puede emitir otra)
CREATE UNIQUE INDEX uk_comprobante_nota_vigente ON comprobante (modifica_id) WHERE estado <> 'RECHAZADO';

-- La pantalla Facturas busca por fecha de emisión
CREATE INDEX ix_comprobante_emitido ON comprobante (ambiente, emitido_en);

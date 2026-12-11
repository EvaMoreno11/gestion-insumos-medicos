-- =====================================================================
-- V22: El local del pedido en la factura o boleta
--
-- Si el cliente tiene más de un local, el PDF dice a cuál se entregó. Se guarda al emitir, como el resto de lo
-- impreso, para que el PDF no cambie si después se renombra el local o el cliente agrega otro. No va a SUNAT.
--
-- No borra ni cambia datos: agrega una columna (vacía en los comprobantes que ya existen).
-- =====================================================================

ALTER TABLE comprobante ADD COLUMN cliente_local VARCHAR(80);

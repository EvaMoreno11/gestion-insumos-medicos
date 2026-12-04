-- =====================================================================
-- V17: Turno de atención de los pedidos pendientes
--
-- Los pedidos pendientes se reparten el stock en fila: por defecto, el más antiguo primero (el número
-- del pedido original; un saldo conserva el de su original). Con la flecha ⬆ un pedido pasa al primer
-- lugar: "turno" guarda ese nuevo lugar (menor = antes). null = su lugar por antigüedad.
-- =====================================================================

ALTER TABLE pedido ADD COLUMN turno BIGINT;

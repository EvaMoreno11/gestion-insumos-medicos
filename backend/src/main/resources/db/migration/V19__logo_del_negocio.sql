-- =====================================================================
-- V19: Logo del negocio
--
-- Se sube desde Configuración y sale en la nota de pedido, la cotización y el catálogo (PDF).
-- Va en su propia tabla (una sola fila, o ninguna si no hay logo) para no leer la imagen cada vez
-- que se piden los datos del negocio. Solo se agrega una tabla: no cambia nada de lo que ya existe.
-- =====================================================================

CREATE TABLE negocio_logo (
    id              SMALLINT     NOT NULL DEFAULT 1,
    imagen          BYTEA        NOT NULL, -- PNG, ya reducido para imprimir
    actualizado_en  TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT pk_negocio_logo PRIMARY KEY (id),
    CONSTRAINT ck_negocio_logo_unico CHECK (id = 1)
);

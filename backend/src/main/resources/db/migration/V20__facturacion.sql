-- =====================================================================
-- V20: Facturas y boletas electrónicas (SUNAT)
--
-- facturacion: los datos con los que se emite (una sola fila). Se escriben en Configuración.
-- cuenta_bancaria: salen al final de la factura, con el logo del banco si se sube.
-- cliente.razon_social y direccion_fiscal: lo que va en su factura (su nombre en la app puede ser otro).
--   Se guardan al facturarle y se proponen la siguiente vez.
-- comprobante: cada factura o boleta emitida, con el XML firmado y la constancia de SUNAT. Lleva copia de
--   todo lo que se imprime: si después cambia el producto o el cliente, la factura no cambia.
--
-- El certificado digital y las claves de SUNAT NO están aquí: van en variables de entorno.
-- Solo se agregan tablas y columnas vacías: no cambia nada de lo que ya existe.
-- =====================================================================

CREATE TABLE facturacion (
    id             SMALLINT     NOT NULL DEFAULT 1,
    ruc            VARCHAR(11),
    razon_social   VARCHAR(200),
    descripcion    VARCHAR(300), -- a qué se dedica el negocio; solo sale en la factura
    correo         VARCHAR(100),
    serie_factura  VARCHAR(4)   NOT NULL DEFAULT 'F002',
    serie_boleta   VARCHAR(4)   NOT NULL DEFAULT 'B002',

    CONSTRAINT pk_facturacion PRIMARY KEY (id),
    CONSTRAINT ck_facturacion_unica CHECK (id = 1),
    CONSTRAINT ck_facturacion_series CHECK (serie_factura ~ '^F[A-Z0-9]{3}$' AND serie_boleta ~ '^B[A-Z0-9]{3}$')
);
INSERT INTO facturacion DEFAULT VALUES;

CREATE TABLE cuenta_bancaria (
    id      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    banco   VARCHAR(40) NOT NULL,
    numero  VARCHAR(30) NOT NULL,
    cci     VARCHAR(30),
    logo    BYTEA -- PNG, ya reducido para imprimir
);

ALTER TABLE cliente ADD COLUMN razon_social VARCHAR(200);
ALTER TABLE cliente ADD COLUMN direccion_fiscal VARCHAR(200);

CREATE TABLE comprobante (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    pedido_id           BIGINT         NOT NULL REFERENCES pedido (id),
    ambiente            VARCHAR(10)    NOT NULL, -- los de PRUEBAS no tienen valor legal
    tipo                VARCHAR(7)     NOT NULL,
    serie               VARCHAR(4)     NOT NULL,
    numero              INTEGER        NOT NULL,
    emitido_en          TIMESTAMPTZ    NOT NULL,
    vence               DATE,                    -- NULL = al contado

    emisor_ruc          VARCHAR(11)    NOT NULL,
    emisor_razon_social VARCHAR(200)   NOT NULL,
    emisor_nombre       VARCHAR(120)   NOT NULL,
    emisor_direccion    VARCHAR(200),
    cliente_documento   VARCHAR(11),             -- NULL = boleta sin documento
    cliente_nombre      VARCHAR(200)   NOT NULL,
    cliente_direccion   VARCHAR(200),

    gravada             NUMERIC(12, 2) NOT NULL,
    igv                 NUMERIC(12, 2) NOT NULL,
    total               NUMERIC(12, 2) NOT NULL,

    estado              VARCHAR(10)    NOT NULL DEFAULT 'POR_ENVIAR',
    intentos            INTEGER        NOT NULL DEFAULT 0,
    mensaje             TEXT,                    -- lo último que respondió SUNAT
    hash                VARCHAR(100)   NOT NULL,
    xml                 BYTEA          NOT NULL,
    constancia          BYTEA,                   -- la respuesta firmada por SUNAT (CDR)

    CONSTRAINT uk_comprobante_numero UNIQUE (ambiente, serie, numero),
    CONSTRAINT ck_comprobante_ambiente CHECK (ambiente IN ('PRUEBAS', 'PRODUCCION')),
    CONSTRAINT ck_comprobante_tipo CHECK (tipo IN ('FACTURA', 'BOLETA')),
    CONSTRAINT ck_comprobante_estado CHECK (estado IN ('POR_ENVIAR', 'ACEPTADO', 'RECHAZADO')),
    CONSTRAINT ck_comprobante_total CHECK (gravada + igv = total AND total > 0)
);
-- Un pedido tiene una sola factura o boleta válida; si SUNAT la rechazó, se puede emitir otra
CREATE UNIQUE INDEX uk_comprobante_pedido ON comprobante (ambiente, pedido_id) WHERE estado <> 'RECHAZADO';
CREATE INDEX ix_comprobante_pedido ON comprobante (pedido_id);

CREATE TABLE comprobante_item (
    comprobante_id  BIGINT         NOT NULL REFERENCES comprobante (id) ON DELETE CASCADE,
    orden           INTEGER        NOT NULL,
    descripcion     VARCHAR(500)   NOT NULL, -- incluye el lote y el vencimiento
    unidad          VARCHAR(40)    NOT NULL,
    cantidad        INTEGER        NOT NULL,
    precio          NUMERIC(12, 2) NOT NULL, -- con IGV
    valor           NUMERIC(12, 2) NOT NULL, -- de toda la línea, sin IGV
    total           NUMERIC(12, 2) NOT NULL, -- de toda la línea, con IGV

    CONSTRAINT pk_comprobante_item PRIMARY KEY (comprobante_id, orden)
);

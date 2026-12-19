# Modelo de datos

El esquema se crea con migraciones de Flyway en [`backend/src/main/resources/db/migration`](../backend/src/main/resources/db/migration).

## Fase 1: Catálogo

```mermaid
erDiagram
    CATEGORIA ||--o{ PRODUCTO : agrupa
    PRODUCTO ||--o{ PRODUCTO_CODIGO_BARRAS : tiene

    CATEGORIA {
        bigint id PK
        varchar nombre "único, sin importar mayúsculas"
    }
    PRODUCTO {
        bigint id PK
        varchar codigo "único; automático si no se indica (JER-00001)"
        varchar nombre "tipo + medidas, sin la marca"
        varchar marca
        varchar presentacion "Caja x 100, Paquete x 10..."
        varchar unidad_medida "en qué se cuenta el stock"
        int stock_minimo "para alertas; 0 = sin mínimo, no avisa"
        boolean activo "no se borra: se desactiva"
        bigint categoria_id FK
        varchar texto_busqueda "normalizado para el buscador"
        varchar clave_unica "nombre|marca|presentación normalizados, único"
        timestamptz creado_en
        timestamptz actualizado_en
    }
    PRODUCTO_CODIGO_BARRAS {
        bigint id PK
        bigint producto_id FK
        varchar codigo "único: un código = un producto"
    }
```

### Decisiones

- **Cada marca o presentación es un producto distinto.** "Jeringa 5 ml · Marca A · Caja x 100" y "Jeringa 5 ml · Marca B · Caja x 100" son dos productos, porque los clientes piden marcas y el precio cambia.
- **Sin duplicados escritos de otra forma.** La columna `clave_unica` guarda nombre, marca y presentación *normalizados*, así que "Gasa estéril 10x10 cm" y "GASA ESTERIL 10 x 10 CM" se detectan como el mismo producto.
- **Un producto puede tener varios códigos de barras.** Por ejemplo, si el proveedor cambia el empaque. El código de barras identifica el producto, **no el lote**.
- **Los productos no se eliminan, se desactivan.** Más adelante tendrán historial de movimientos y pedidos.

### Cómo funciona el buscador

Al guardar un producto se calcula `texto_busqueda`: el código, el nombre, la marca y la presentación en minúsculas y sin tildes, con los números separados de las letras ("5ml" → "5 ml"). La búsqueda aplica la misma normalización y exige que **todas** las palabras coincidan:

| Se busca | Regla | Ejemplo |
|---|---|---|
| Palabra normal | Coincide con el **inicio** de una palabra | `jer` → **jer**inga |
| Número o letra suelta | Debe ser la palabra **completa** | `5` → "5 ml", pero no "x 50"; `m` → "talla M", pero no "Marca" |

En **Entradas registradas** se usa la misma regla para el producto, y además se busca por N° de lote: basta una parte del número, sin importar guiones ni espacios (`zb123` encuentra el lote "ZB-123").

## Fase 2: Stock por lote

```mermaid
erDiagram
    PRODUCTO ||--o{ LOTE : tiene
    LOTE ||--o{ MOVIMIENTO : registra

    LOTE {
        bigint id PK
        bigint producto_id FK
        varchar numero_lote "opcional; único por producto (en mayúsculas)"
        date fecha_vencimiento "opcional"
        int cantidad_actual ">= 0"
        numeric costo_promedio "promedio ponderado de sus entradas"
        timestamptz fecha_ingreso
    }
    MOVIMIENTO {
        bigint id PK
        bigint lote_id FK
        varchar tipo "ENTRADA | SALIDA | AJUSTE"
        int cantidad "positiva; en AJUSTE lleva signo"
        int stock_resultante "cantidad del lote después del movimiento"
        numeric costo_unitario "ENTRADA: costo de compra; SALIDA y AJUSTE: costo del lote"
        varchar nota
        timestamptz fecha
    }
```

### Reglas

- **Stock de un producto = suma de sus lotes.** Solo cuenta como *disponible* lo que no está vencido.
- **El vencimiento es por mes y año.** Un lote que vence en 03/2027 se puede usar durante todo marzo, así que la fecha se guarda siempre como el último día de su mes, sin importar el día con el que llegue.
- **FEFO:** una salida toma primero del lote que vence antes y los lotes sin vencimiento van al final. Si no alcanza el stock, **no sale nada** (409).
- **Lotes del mismo mes: partir lo menos posible.** Entre lotes que vencen el mismo mes da igual cuál sale, así que si uno alcanza solo, sale todo de ese (el más chico que alcance) y si ninguno alcanza se empieza por el más grande. Con 3 sueltas y una caja de 100: un pedido de 100 se lleva la caja entera, uno de 2 sale de las sueltas y uno de 102 lleva la caja y 2 sueltas.
- **Los lotes vencidos nunca se despachan.** Para sacarlos del inventario se registra un **ajuste** a 0 ("baja por vencimiento").
- **Un número de lote no se repite en el mismo producto.** Si llega una entrada con el mismo número y otra fecha de vencimiento, se rechaza (409), porque una de las dos es un error de digitación. La respuesta trae los datos del lote (`loteRegistrado`: su fecha, cuándo entró y cuánto queda) para elegir la correcta: con `"corregirVencimiento": true` se corrige la del lote y se registra la entrada. A las unidades sin número no se les ofrece, porque no se sabe si son la misma mercadería. Solo puede haber un lote "sin número" por producto (`UNIQUE NULLS NOT DISTINCT`).
- **Corregir un lote** (`PUT /api/lotes/{id}`): el número y el vencimiento se corrigen sin movimiento, porque eran un error; las notas ya despachadas leen el lote, así que muestran el dato corregido. Si cambia la cantidad, queda un **ajuste**. Si el número nuevo ya es de otro lote del producto, los dos eran el mismo: se unen en ese otro, que suma las unidades y pondera el costo, y el historial del lote corregido pasa a él (es la única vez que un movimiento cambia de lote). Si el otro lote tiene unidades, se pide confirmar con `"unir": true`.
- **Corregir una entrada** (`PUT /api/movimientos/entradas/{id}`): si una compra se registró mal, se corrige el mismo movimiento, sin un ajuste que haga creer que hubo una pérdida. Con los datos nuevos se vuelve a recorrer el historial del lote (`RecuentoDeLote`) para rehacer su costo promedio y cuánto quedaba después de cada movimiento. **El costo anotado en las salidas no se toca**, así la ganancia de lo ya vendido no cambia: solo lo que se venda después sale con el promedio nuevo. La cantidad no puede quedar por debajo de lo que ya salió de esa entrada (409). El vencimiento es del lote, así que se corrige para todas sus compras; si se cambia el número y el lote tiene otras compras, solo las unidades de esta entrada pasan al otro número.
- **Eliminar una entrada** (`DELETE`): solo si ninguna de sus unidades salió (409 si no). Se borra el movimiento y, si era lo único del lote, también el lote. Al corregir o eliminar la última compra, el costo del producto se corrige o vuelve al de la compra anterior, salvo que se haya cambiado a mano después. Las entradas de la carga inicial no se corrigen aquí, sino en su lote.
- **Cada entrada (compra) lleva su costo.** Es obligatorio y pasa a ser el costo del producto: el último costo de compra, con el que se calculan los precios de los pedidos nuevos. Los pedidos ya armados no cambian, porque cada línea guarda su precio.
- **Costo promedio por lote.** Si un lote recibe unidades a distintos costos, su costo es el promedio ponderado: 10 a S/ 5.00 + 10 a S/ 5.50 = 20 a S/ 5.25. Las salidas no cambian el promedio, y si el lote se vació, la siguiente entrada empieza con su propio costo.
- **Cada salida guarda cuánto costó.** Las salidas y los ajustes registran el costo promedio del lote en ese momento. Así se puede calcular la ganancia de cada pedido (venta − costo de lo entregado). Los costos y los precios incluyen IGV.
- **La cantidad de un lote solo cambia mediante un movimiento.** Los métodos que la modifican son *package-private* y solo los usan `MovimientoService` y `CorreccionEntradaService`, así no hay cambios de stock sin historial.
- **Concurrencia:** las salidas bloquean los lotes que van a usar (`SELECT … FOR UPDATE`). Si dos personas despachan a la vez, la segunda espera a la primera y no se descuentan las mismas unidades dos veces.

### Importación desde Excel

`POST /api/importacion/inventario` lee la hoja **Inventario** de la [plantilla](plantilla_inventario.xlsx), con una fila por lote:

1. **Valida cada fila:** columnas obligatorias, números enteros, costo y vencimiento (`mm/aaaa`; si trae día, se ignora).
2. **Crea lo que falta:** categorías (reconocidas sin importar tildes) y productos (reconocidos por código o por nombre, marca y presentación).
3. **Registra una entrada** por cada fila con cantidad, con el costo de la fila (o el de otra fila del mismo producto), y guarda el **costo** del producto si la fila lo trae. Los productos sin stock pueden venir sin costo: lo toman con su primera entrada. Una fila sin lote, sin vencimiento y sin cantidad es un producto que hoy no tiene stock: se registra sin lotes (cantidad 0). Si la fila trae lote o vencimiento, la cantidad es obligatoria. El costo es del producto, no del lote: dos filas del mismo producto con costos distintos son un error.
4. **Todo o nada:** todo ocurre en una transacción. Si una sola fila tiene error, no se guarda ninguna y el reporte indica fila y motivo.
5. **`soloValidar=true`** (el valor por defecto) ejecuta los mismos pasos y al final deshace todo. Así la vista previa detecta exactamente los mismos problemas que la importación real.

## Precios y clientes

```mermaid
erDiagram
    CLIENTE ||--|{ CLIENTE_LOCAL : "entrega en"
    PRODUCTO {
        numeric costo "costo de compra (opcional)"
    }
    CATEGORIA_PRECIO {
        bigint id PK
        varchar letra "A, B, C... (única)"
        numeric porcentaje "10, 15, 20... (único)"
    }
    CLIENTE {
        bigint id PK
        varchar nombre "único sin importar tildes ni mayúsculas"
        varchar ruc_dni "opcional; único si existe"
        numeric porcentaje "opcional: incremento sobre el costo"
        varchar observaciones
        boolean activo
    }
    CLIENTE_LOCAL {
        bigint id PK
        bigint cliente_id FK
        varchar nombre "p. ej. el nombre de la botica; opcional si es el único local"
        varchar direccion
        varchar contacto
        varchar telefono
        varchar texto_busqueda "nombre y contacto normalizados"
    }
```

### Reglas

- **Precio de venta = costo × (1 + porcentaje del cliente)**, redondeado a 2 decimales (`HALF_UP`). Ejemplo: costo 4.80 y 15 % → 5.52.
- **El porcentaje se guarda en el cliente como número.** Las categorías de precio solo le ponen una letra a un porcentaje (A = 12 %) para mostrarlo de forma discreta en la app. Un cliente con un porcentaje que no corresponde a ninguna letra, por ejemplo 12.5, es válido.
- **Las categorías son una tabla**, no un valor fijo en el código: se puede agregar una D o cambiar un porcentaje sin programar.
- **El costo, el porcentaje y la letra son datos internos**: no aparecerán en la nota de pedido que recibe el cliente.
- **Un cliente sin porcentaje** es válido: la app lo pedirá en su primer pedido.
- **Todo cliente tiene al menos un local.** Si tiene varios, cada uno necesita un nombre distinto; así el pedido siempre se registra para un punto de entrega con su dirección y su contacto.
- **Los clientes no se eliminan, se desactivan**, igual que los productos.
- **Buscador de clientes.** Encuentra por razón social, RUC o DNI, nombre del local o contacto, con las mismas reglas que el de productos: sin tildes ni mayúsculas, por inicio de palabra, y cada palabra puede estar en cualquiera de esos datos. Muchas boticas tienen un RUC a nombre de una persona, así que buscar "santa rosa" encuentra al cliente por su local "Botica Santa Rosa". Cada resultado indica qué locales coincidieron (`localesEncontrados`), pero el local del pedido siempre se elige a mano.

### Importación de clientes

`POST /api/importacion/clientes` lee la hoja **Clientes** de la [plantilla](plantilla_clientes.xlsx), con **una fila por local**: las filas con el mismo nombre forman un solo cliente. El RUC y el porcentaje son del cliente, así que no pueden diferir entre sus filas. Funciona igual que la de inventario: valida primero, todo o nada, y los clientes que ya existen no se modifican.

## Fase 3: Pedidos

```mermaid
erDiagram
    CLIENTE ||--o{ PEDIDO : hace
    CLIENTE_LOCAL ||--o{ PEDIDO : "se entrega en"
    PEDIDO ||--o{ PEDIDO_ITEM : contiene
    PRODUCTO ||--o{ PEDIDO_ITEM : "se pide en"
    PEDIDO_ITEM ||--o{ MOVIMIENTO : "sale en"
    PEDIDO_ITEM ||--o{ PEDIDO_ITEM_LOTE : "lotes elegidos a mano"
    LOTE ||--o{ PEDIDO_ITEM_LOTE : "elegido en"
    PEDIDO |o--o{ PEDIDO : "lo que faltó pasa a un saldo"

    PEDIDO {
        bigint id PK
        bigint cliente_id FK
        bigint cliente_local_id FK
        numeric porcentaje "copia del porcentaje del cliente, editable"
        varchar estado "BORRADOR | DESPACHADO | ANULADO"
        varchar numero "0001-007323; se asigna al despachar (no en Solo tabla)"
        varchar nota "observaciones internas"
        varchar documento "NOTA | SOLO_TABLA"
        bigint origen_id FK "pedido original, si es un saldo"
        timestamptz despachado_en
    }
    PEDIDO_ITEM {
        bigint id PK
        bigint pedido_id FK
        bigint producto_id FK "NULL = ítem agregado a mano"
        varchar descripcion "copia del nombre del producto"
        varchar presentacion
        varchar marca
        int cantidad "> 0; puede superar el stock"
        numeric precio_unitario "NULL = falta definirlo"
        boolean precio_manual "true = lo escribió el usuario"
    }
    PEDIDO_ITEM_LOTE {
        bigint pedido_item_id PK, FK "se borra con el ítem"
        bigint lote_id PK, FK "se borra con el lote"
        int cantidad "> 0"
    }
    NUMERACION_NOTA {
        varchar serie
        bigint siguiente
    }
    NEGOCIO {
        varchar nombre
        varchar direccion
        varchar telefono
    }
```

### Ciclo de vida

```mermaid
stateDiagram-v2
    [*] --> BORRADOR: crear
    BORRADOR --> BORRADOR: agregar, cambiar o quitar ítems
    BORRADOR --> DESPACHADO: despachar (completo y con precios)
    BORRADOR --> DESPACHADO: entregar lo que hay (lo que falta pasa a un saldo nuevo en BORRADOR)
    BORRADOR --> ANULADO: anular
    DESPACHADO --> [*]
    ANULADO --> [*]
```

### Reglas

- **El precio se guarda en el pedido.** Al agregar un ítem se calcula (costo + porcentaje del pedido) y queda escrito en la línea. Cambiar después el costo del producto o el porcentaje del cliente no altera los pedidos ya hechos.
- **Precio a mano.** Cualquier línea admite un precio escrito por el usuario (`precio_manual`). Al cambiar el porcentaje del pedido se recalculan solo los precios automáticos.
- **Primer pedido de un cliente.** Si el cliente aún no tiene porcentaje, hay que indicarlo al crear el pedido y se le guarda para los siguientes.
- **Se puede pedir más de lo que hay.** El total se calcula con la cantidad pedida y el ítem indica cuánto falta. El pedido queda en borrador hasta que llegue la mercadería.
- **Prioridad por orden de llegada.** El stock disponible se reparte entre los borradores del más antiguo al más nuevo (`RepartoDeStock`). Con 10 unidades, si el primer pedido pide 8 y el segundo 6, el primero está completo y al segundo le faltan 4. Es un cálculo, no una reserva física: el stock real solo baja al despachar. El orden se cambia con las flechas de Pendientes: ⤒ pasa un pedido al primer lugar (`turno` = el primero − 1) y ⬇ lo cambia de lugar con el que le sigue (la fila se numera de nuevo desde el primer lugar, sin empates y sin pasar del id más alto, así los nuevos siguen entrando al final).
- **El inventario muestra lo separado.** Cada producto informa `stockDisponible`, `stockSeparado` (lo que esperan los borradores) y `stockLibre`. El inventario conoce ese dato mediante la interfaz `StockComprometido`, que implementa el módulo de pedidos: así `producto` no depende de `pedido`.
- **Ítems a mano.** Un ítem sin `producto_id` es algo que aún no está en el catálogo: aparece en la nota y en "Por comprar", pero no mueve stock.
- **Despachar es todo o nada.** Exige ítems y precios. En una sola transacción toma el número de nota (bloqueando la fila de numeración), genera las salidas de los lotes que el pedido mostraba (ver abajo), vinculadas a cada ítem, y marca el pedido como despachado. Si algo falla, no cambia nada.
- **Entrega parcial.** Si faltan unidades, solo se despacha cuando se confirma (`entregarLoDisponible`). Lo que falta de cada ítem pasa a un pedido nuevo, el **saldo**, en la misma transacción: mismo cliente, local, porcentaje, observaciones, documento y precios (también los escritos a mano). El pedido despachado queda solo con lo entregado, así que su nota y su total son exactamente lo que recibe el cliente. Si no hay nada que entregar, no se despacha.
- **El saldo conserva la prioridad.** `origen_id` apunta al pedido original (todos los saldos de un pedido apuntan al mismo), y el stock se reparte ordenando por `coalesce(origen_id, id)`: el saldo recibe la mercadería antes que los pedidos que llegaron después del original.
- **Entrega por partes, solo para uso interno.** El detalle del pedido trae el `grupo` (original y saldos) con lo pedido, lo entregado, lo pendiente y lo anulado. Nada de eso sale en la nota.
- **Solo tabla.** Un pedido `SOLO_TABLA` se entrega con un documento que tiene únicamente la tabla de productos y el total: sin nombre del negocio, cliente, fecha ni número. Se elige al crear el pedido y se puede cambiar mientras sea borrador. Descuenta el inventario como cualquier pedido, no consume la numeración de las notas y en el kárdex queda como "Pedido N (solo tabla)".
- **Ítem a mano → producto.** `PUT /items/{itemId}/producto` convierte un ítem escrito a mano en un producto del catálogo. La línea toma el nombre, la presentación y la marca del producto; conserva la cantidad y el precio (si no tenía precio, se calcula).
- **Los lotes no se guardan en el pedido pendiente: se calculan.** Cada ítem muestra de qué lotes saldría según su lugar en la fila (`PlanDeLotes`: FEFO con lo que dejan los pedidos de antes, como `RepartoDeStock` pero lote por lote), así que si llegan lotes nuevos el cálculo cambia solo. Al despachar se calcula igual con los lotes bloqueados y salen exactamente esos, aunque el pedido se despache fuera de turno: no se lleva los lotes que la fila le daba a otro. Cada ítem trae además `variosLotes`: true si el producto tiene guardado más de un lote con unidades (los vencidos cuentan, porque igual están en el almacén); la app pinta entonces de violeta sus etiquetas de lote para avisar que hay que buscar el que dicen.
- **Lotes elegidos a mano** ("Cambiar lotes", `PUT /items/{itemId}/lotes`, tabla `pedido_item_lote`). La fila sigue decidiendo *cuántas* unidades le tocan a cada ítem; la elección solo cambia *de qué lotes*. Por eso debe sumar justo lo que le toca y no puede usar lo que otro pedido eligió a mano. Al calcular, los elegidos se quedan primero con sus lotes y los automáticos se reparten lo que queda, en el orden de la fila (ninguno pierde unidades: solo pueden pasar a otro lote). La elección se borra si cambia la cantidad del ítem, al despachar o con `DELETE /items/{itemId}/lotes`; y se ignora (vuelve a lo automático) si ya no sirve, por ejemplo, porque esas unidades salieron por otro lado o el lote venció.
- **Un pedido despachado no se modifica.** Solo los borradores se editan o se anulan.

### Nota de pedido

`GET /api/pedidos/{id}/nota.pdf` y `/nota.xlsx` generan el mismo documento (`NotaPedido`) en dos formatos. Cuando un ítem salió de varios lotes hay **una fila por lote**. No incluye costo, porcentaje ni categoría del cliente. Los datos del encabezado (nombre, dirección y teléfono del negocio) se guardan en la tabla `negocio` y se editan por API: no están en el código.

El **logo** va aparte, en `negocio_logo` (una sola fila con la imagen), porque Render no guarda archivos entre publicaciones. Al subirlo se reduce a 900 × 450 px como máximo y se guarda en PNG. Sale en el PDF de la nota, la cotización y el catálogo; no en "Solo tabla", "Para alistar" ni los Excel. Si no hay logo, el documento sale igual, sin él.

Todos los PDF comparten el estilo de `EstiloPdf` (blanco y negro, líneas finas, recuadros redondeados), y los Excel siguen el mismo. Como los documentos se generan al abrirlos, un pedido ya despachado también sale con el logo y el estilo actuales.

Un pedido pendiente no tiene nota, sino dos PDF con el mismo diseño:

- `GET /api/pedidos/{id}/alistar.pdf`, **Para alistar** (uso interno): una fila por lote que le toca (los mismos que saldrán al despachar), una fila con **FALTA** en la columna Lote por lo que todavía no hay, y los ítems a mano con su cantidad y sin lote. No lleva precios ni total, y siempre lleva el encabezado.
- `GET /api/pedidos/{id}/cotizacion.pdf`, **Cotización** (para el cliente): una fila por producto, con la cantidad pedida aunque falte una parte, su precio y el total. El lote es el que vence antes de los que tiene separados; si no tiene unidades, el último lote que se compró (`ultimoComprado`), salvo que esté vencido. Va en blanco si el producto nunca tuvo lote o es un ítem a mano. Si el pedido es "Solo tabla", la cotización también va sin encabezado.

## Corregir un pedido despachado

Un pedido despachado no se edita como un borrador, pero se puede **corregir** (`POST /api/pedidos/{id}/correcciones`), con un motivo opcional (si no se escribe, queda "Cambio de lote" cuando solo se cambiaron lotes, o "Corrección"):

- **Bajar una cantidad o quitar un ítem** es una devolución: las unidades vuelven **al lote del que salieron**, con un movimiento `DEVOLUCION` vinculado al ítem y con el costo con que habían salido. Si el ítem salió de varios lotes, hay que indicar a cuál vuelve cada unidad.
- **Subir una cantidad o agregar un ítem** saca las unidades del inventario por FEFO, como un despacho.
- **Cambiar un precio** solo cambia el total.
- **Cambiar de qué lotes salió un ítem** (`reparto`): se indica cuánto sale de cada lote y debe sumar la cantidad del ítem. A los lotes que dan menos les vuelven unidades (`DEVOLUCION`, con el costo con que salieron) y de los que dan más salen (`SALIDA`). El lote elegido debe ser del producto, no estar vencido y tener las unidades. Por ejemplo, si salieron 3 sueltas y 97 de una caja abierta, se puede dejar que salga entera la caja sellada. La ganancia pasa a usar el costo del lote que salió de verdad.
- Todo se aplica junto o nada. La nota conserva su número y sale con lo entregado de verdad (salidas menos devoluciones, por lote). Un ítem quitado queda con cantidad 0, porque sus movimientos siguen vinculados a él, y no sale en la nota.
- Cada corrección queda en `pedido_correccion` (fecha, motivo, una línea por cambio, total anterior y nuevo).
- Ventas, ganancia (el costo de lo vendido descuenta lo devuelto) y cobranzas se recalculan. Si el cliente ya había pagado más que el total corregido, el cobro queda **a favor del cliente** (`A_FAVOR`) y aparece en Cobranzas → "A favor".

## Cobranzas

```mermaid
erDiagram
    PEDIDO ||--o{ PAGO : recibe
    PEDIDO {
        int plazo_dias "NULL = sin anotar; 0 = contado; N = crédito a N días"
    }
    CLIENTE {
        int plazo_dias "plazo habitual"
    }
    PAGO {
        bigint id PK
        bigint pedido_id FK
        date fecha
        numeric monto "> 0"
        varchar medio "EFECTIVO | YAPE | PLIN | TRANSFERENCIA"
        varchar nota
    }
```

### Reglas

- **Despachar no pregunta por el pago.** Un pedido despachado queda por cobrar por su total. El plazo y los pagos se anotan después, cuando se sabe.
- **Estado del cobro**, calculado (no se guarda): `PAGADO` si no falta nada; `SIN_PLAZO` si se debe y nadie anotó cómo paga; `POR_COBRAR` si tiene plazo y no venció; `VENCIDO` si pasó la fecha (día del despacho + plazo) y aún se debe. Un pedido sin plazo nunca vence solo: queda listado hasta que lo anoten.
- **Plazo habitual.** Al anotar el plazo de un pedido, queda guardado en el cliente, y sus próximos pedidos lo toman al despacharse. Se puede cambiar en cada pedido y en la ficha del cliente.
- **Pagos.** Un pedido admite varios pagos parciales; ninguno puede superar lo que falta ni tener fecha futura. Un pago mal registrado se borra.
- **Cada nota se cobra por separado**, también las de una entrega parcial (el saldo es otro pedido, con su propio cobro).
- **Solo para uso interno.** Nada de esto aparece en la nota ni en la tabla que recibe el cliente.

## Pagos a proveedores

Solo un control de lo que se les debe por las compras que **no** se pagan al contado. No se relaciona con las entradas de mercadería ni cambia el Resumen, porque las compras ya se cuentan con las entradas (V15, solo tablas nuevas).

```mermaid
erDiagram
    PROVEEDOR ||--o{ DEUDA_PROVEEDOR : tiene
    DEUDA_PROVEEDOR ||--o{ PAGO_PROVEEDOR : recibe
    PROVEEDOR {
        bigint id PK
        varchar nombre
        varchar nombre_comparable "único: sin tildes ni mayúsculas"
    }
    DEUDA_PROVEEDOR {
        bigint id PK
        bigint proveedor_id FK
        date fecha "día de la compra"
        numeric monto
        varchar nota "opcional, p. ej. N° de factura"
    }
    PAGO_PROVEEDOR {
        bigint id PK
        bigint deuda_id FK
        date fecha
        numeric monto
        varchar medio "EFECTIVO, YAPE, PLIN o TRANSFERENCIA"
        varchar nota
    }
```

- **El proveedor se crea al anotar la deuda**, con solo el nombre. Si ya existe escrito con otras tildes o mayúsculas, se usa el mismo (`nombre_comparable`).
- **Pagos en partes.** Una deuda admite varios pagos; ninguno puede superar lo que falta ni tener fecha futura. Un pago mal anotado se borra.
- **Por pagar** (primero la más antigua) y **Pagadas** (primero la que se terminó de pagar hace menos). El estado se calcula: pagada = no falta nada.
- **Corregir:** se cambia proveedor, fecha, monto o nota (el monto no puede quedar debajo de lo ya pagado). Solo se borra una deuda sin pagos.

## Agregados a mano en Por comprar

Un recordatorio para comprar un producto aunque ningún pedido lo espere (V16, solo una tabla nueva).

```mermaid
erDiagram
    PRODUCTO ||--o| RECORDATORIO_COMPRA : "agregado a mano"
    RECORDATORIO_COMPRA {
        bigint id PK
        bigint producto_id FK "único: uno por producto"
        int cantidad "opcional, > 0"
        varchar nota "opcional"
        timestamptz creado_en
    }
```

- **Uno por producto.** Agregarlo otra vez cambia la cantidad y la nota.
- **Se junta con lo que falta para pedidos.** Si el producto ya falta para un pedido pendiente, "Por comprar" lo muestra una sola vez: comprar = lo que falta + la cantidad agregada.
- **Se quita solo** al registrar una entrada de ese producto (no con la carga inicial del Excel), o a mano. Quitarlo no toca lo que falta para los pedidos.

## Resumen ejecutivo

`GET /api/resumen` y `/api/resumen/detalles` calculan todo con SQL agregado, sin tablas nuevas. Los montos incluyen IGV.

- **Ventas:** pedidos despachados en el periodo, con nota o "Solo tabla". Cada entrega cuenta, también la de un saldo.
- **Ganancia bruta:** ventas menos lo que costó lo entregado (el `costo_unitario` de las salidas de cada ítem). Las líneas sin costo conocido no entran: ítems escritos a mano o salidas de lotes sin costo. Su monto se informa aparte, para que el margen no salga inflado.
- **Cobrado:** vender no es cobrar. La tarjeta "Cobrado" suma los pagos recibidos en el periodo (de ventas de ese periodo o de anteriores) y muestra lo que se debe hoy y lo vencido. "Ventas" indica además cuánto de lo vendido en el periodo ya se cobró. La ganancia sigue calculándose sobre lo vendido.
- **Compras:** entradas registradas en la app (cantidad × costo). Las entradas del **inventario inicial** (`movimiento.inicial`, las que vienen de importar el Excel) no cuentan: son el stock con el que se empezó, no compras de ese mes.
- **Comparación:** "este mes" (del 1 a hoy) se compara con los mismos días del mes pasado; "el mes pasado", con el mes anterior completo; "este año", con los mismos días del año pasado; un rango, con uno de igual largo justo antes.
- **Más detalles:** top 10 de productos del periodo; todos los clientes que compraron, con su ganancia y margen (la pantalla muestra 10 y ordena por ventas o por ganancia); clientes con compras que no tienen pedidos hace más de 60 días; valor del inventario vigente (stock × costo promedio de cada lote) y de lo vencido, con los productos que tienen lotes vigentes sin costo (`sinCosto`: no suman, y así se sabe cuáles son); productos con stock desde hace más de 90 días y sin ventas en ese tiempo; y lo pendiente por entregar (borradores y saldos).
- **La ganancia empieza con los costos.** Solo se conoce para lo vendido desde que cada entrada guarda su costo, o sea, desde la importación del inventario.

## Facturas y boletas electrónicas (SUNAT)

```mermaid
erDiagram
    PEDIDO ||--o{ COMPROBANTE : "se factura en"
    COMPROBANTE ||--|{ COMPROBANTE_ITEM : tiene
    COMPROBANTE |o--o{ COMPROBANTE : "se anula con (nota de crédito)"
    FACTURACION {
        varchar ruc
        varchar razon_social
        varchar descripcion "solo sale en la factura"
        varchar serie_factura "F002"
        varchar serie_boleta "B002"
        varchar serie_nota_factura "FC02"
        varchar serie_nota_boleta "BC02"
    }
    CUENTA_BANCARIA {
        varchar banco
        varchar numero
        varchar cci
        bytea logo "PNG del banco, opcional"
    }
    COMPROBANTE {
        varchar ambiente "PRUEBAS o PRODUCCION"
        varchar tipo "FACTURA, BOLETA o NOTA_CREDITO"
        varchar serie
        int numero "único por ambiente y serie"
        date vence "NULL = al contado"
        varchar cliente_documento "NULL = boleta sin documento"
        varchar cliente_local "si el cliente tiene más de un local: a cuál se entregó"
        numeric gravada
        numeric igv
        numeric total
        varchar estado "POR_ENVIAR, ACEPTADO o RECHAZADO"
        bytea xml "firmado"
        bytea constancia "CDR de SUNAT"
        bigint modifica_id FK "nota de crédito: lo que anula"
        varchar motivo "nota de crédito: por qué"
        bigint anulado_por FK "la nota de crédito aceptada que lo anula"
    }
    COMPROBANTE_ITEM {
        varchar descripcion "con LOTE y VCTO"
        varchar unidad "código de SUNAT"
        numeric cantidad
        numeric precio "con IGV"
    }
```

La app emite directo a SUNAT, sin intermediarios: arma el XML (UBL 2.1), lo firma con el certificado digital y lo envía. El certificado, su contraseña y el usuario SOL van en variables de entorno, nunca en la base ni en el código ([cómo configurarlo](despliegue.md#7-facturación-electrónica-sunat)).

- **Ambiente.** `SUNAT_AMBIENTE` decide: `APAGADO` (por defecto: no se ve nada de facturación), `PRUEBAS` (el servidor de pruebas de SUNAT, con un certificado de prueba que trae la app; el PDF dice "PRUEBA - SIN VALOR LEGAL") o `PRODUCCION`. Los comprobantes de prueba quedan guardados, pero no cuentan en producción.
- **Una nota, una factura.** Se factura un pedido despachado con nota (no "Solo tabla"), siempre completo, con el número de la serie que sigue. La propuesta sale del pedido: boleta si el cliente tiene DNI y factura si tiene RUC; la razón social que se usó la vez anterior con ese cliente; la dirección que se escribió en la última factura o boleta del local del pedido o, si ese local aún no tiene, la del local (así, cada local de un cliente trae la suya; la columna `cliente.direccion_fiscal` ya no se usa); crédito si el pedido no está pagado y su plazo vence después de hoy. Se ve a qué local va el pedido, y todo se puede cambiar antes de emitir. Una boleta sin DNI solo se emite hasta S/ 700.
- **Vista previa.** Con lo elegido en la pantalla se arma el mismo comprobante y se revisa igual que al emitir (avisa, por ejemplo, si falta el RUC), pero no se guarda, no usa número, no se firma ni se envía, y no cambia los datos del cliente. El PDF dice arriba "VISTA PREVIA - TODAVÍA NO SE ENVIÓ A SUNAT" y, en lugar del número, "F002 - N.º al emitir"; no lleva QR ni código de firma. En la PC se abre en otra pestaña y, si hay un error, se avisa en la app.
- **En las listas de pedidos** cada despachado dice si tiene factura o boleta válida (ni rechazada ni anulada con una nota de crédito aceptada): "Facturado" si SUNAT la aceptó y "Por enviar a SUNAT" si todavía no. Las boletas también dicen "Facturado". Sin etiqueta, falta facturarlo; con la facturación apagada no sale nada.
- **Copia de lo impreso.** El comprobante guarda los datos del negocio, del cliente y cada línea tal como salieron. Si después cambia un producto o un cliente, la factura no cambia.
- **Montos.** Los precios incluyen IGV (18 %). El valor de venta y el IGV se calculan del total, redondeados para que siempre sumen exacto. Las unidades que SUNAT no conoce se envían como `NIU` (unidad).
- **Emitir y enviar son dos pasos.** Emitir guarda el comprobante firmado (`POR_ENVIAR`) en una transacción que bloquea el pedido, así dos toques seguidos no sacan dos facturas. Después se envía. Si SUNAT no responde, queda por enviar y la app reintenta sola (a los 1, 2, 5, 15 y 30 minutos, y después cada hora; también un minuto después de arrancar), o se envía con "Enviar ahora". Lo pendiente se busca en la base solo cuando hay algo que reintentar, para que Neon pueda dormir. Si SUNAT ya lo había recibido, la app pide su constancia en vez de mandarlo otra vez.
- **Respuesta.** Aceptado (con o sin observaciones) o rechazado, con el mensaje de SUNAT. Un rechazado no tiene valor: el pedido se puede facturar de nuevo con otro número.
- **Una nota facturada ya no se corrige** ni se le une un saldo, porque la factura dejaría de coincidir. Para corregirla, primero se anula la factura.
- **Anular es emitir una nota de crédito** (tipo 07, motivo 01 "Anulación de la operación") por el total, con las mismas líneas, el motivo que se escribe y la referencia a la factura o boleta. Va en su propia serie: `FC02` para facturas y `BC02` para boletas (se cambian en Configuración y deben ser distintas de las de facturas y boletas). Solo se anula lo que SUNAT ya aceptó, una sola vez: un índice único impide dos notas de crédito vigentes para el mismo comprobante, aunque se toque dos veces a la vez.
- **Anulada recién cuando SUNAT acepta.** Mientras la nota de crédito está por enviar, la factura sigue valiendo y la nota de pedido sigue sin poder corregirse. Al aceptarla, la factura queda marcada `anulado_por` en la misma sentencia que guarda la respuesta; desde ahí la nota de pedido se corrige y se factura de nuevo con otro número. Si SUNAT rechaza la nota de crédito, no vale y se puede emitir otra.
- **Corregir una nota facturada** propone hacer todo de una vez ("Anular y corregir"): emite la nota de crédito y, si SUNAT la acepta, abre la corrección. No hay notas de crédito parciales: la nota de pedido y su factura siempre coinciden.
- **Facturas** (en el menú, solo con la facturación encendida): lo emitido en el mes, el mes pasado o entre dos fechas, del ambiente actual, con lo facturado y su IGV (las notas de crédito restan y los rechazados no cuentan). Busca por cliente, RUC o DNI, o por número (`F002-12`). "Descargar" arma un .zip para el contador con el registro de ventas en Excel y el PDF, el XML firmado y la constancia de SUNAT de cada comprobante; se escribe directo en la respuesta, uno por uno, para no ocupar memoria.
- **El PDF** se genera al abrirlo, con el precio de cada producto sin IGV (el valor unitario redondeado a céntimos: a SUNAT va con 10 decimales) y con IGV, el QR y el código hash que pide SUNAT, el monto en letras, las cuotas si es a crédito y las cuentas bancarias con el logo de cada banco. Si el cliente tiene más de un local, dice a cuál se entregó ("Local: …", también en su nota de crédito); se guarda al emitir y no va a SUNAT. Debajo de "Representación impresa…" dice dónde consultarlo: la dirección pública de la app (en Render, la suya; con un dominio propio, `APP_URL_PUBLICA`) + `/consulta`.
- **Consulta pública** (`/consulta`, sin cuenta): SUNAT pide que el cliente pueda ver y descargar su comprobante en una página web durante un año. Lo encuentra con 4 datos que solo tiene quien lo recibió: número, fecha de emisión, total y su RUC o DNI (vacío si la boleta salió sin documento). El número se escribe como en la consulta de SUNAT, en dos campos: serie (F002) y número sin los ceros (1); si pega el número completo (F002-000001), la página lo separa sola. Ve si SUNAT lo aceptó o si está anulado (con qué nota de crédito y cuándo) y descarga el PDF y el XML firmado. Si algo no coincide, no dice qué. Tras 10 consultas sin resultado en 15 minutos, esa conexión (su dirección IP) espera; con 200 fallos de todos juntos, esperan todos. Se cuentan en memoria: al reiniciar el servidor empiezan de cero. Los rechazados no se encuentran. Se ven siempre los de producción, aunque la facturación se apague; los de prueba, solo mientras se factura en pruebas. El resto de la app sigue pidiendo la contraseña.
- **Certificado digital.** Dura 3 años. En **Configuración → Facturación** se ve hasta cuándo vale; un mes antes sale un aviso para pedir uno nuevo, y otro si ya venció o no se pudo abrir (falta, o la contraseña no es la suya).

## Fase 5: Inicio de sesión

```mermaid
erDiagram
    USUARIO {
        bigint id PK
        varchar usuario "único sin distinguir mayúsculas"
        varchar clave_hash "BCrypt, con prefijo {bcrypt}"
        boolean activo
        int intentos_fallidos
        timestamptz bloqueado_hasta
        timestamptz ultimo_ingreso
    }
```

### Reglas

- **Toda la API pide sesión**, salvo `/api/health` y las rutas de entrada (`/api/auth/estado`, `/login`, `/configurar`). La documentación Swagger también.
- **Primera cuenta.** Si la tabla está vacía, la app pide crear la cuenta (`POST /api/auth/configurar`). Después esa ruta responde `409`: las siguientes cuentas no se pueden crear desde fuera. Si el servidor define `APP_CODIGO_CONFIGURACION`, crear la primera cuenta exige ese código, para que nadie se adelante al publicarla.
- **Contraseñas.** Mínimo 8 caracteres. Se guardan con BCrypt, nunca en texto plano. El mensaje de error es siempre "Usuario o contraseña incorrectos", sin revelar si el usuario existe.
- **Bloqueo.** Tras 5 intentos fallidos la cuenta se bloquea 15 minutos (`429`).
- **Sesión.** Cookie `JSESSIONID` (`HttpOnly`, `SameSite=Lax`) que vence tras 12 horas sin uso. Con "Recordarme" se agrega la cookie `recordar`, firmada con `APP_CLAVE_RECORDAR`, que dura 30 días. Cambiar la contraseña invalida las cookies `recordar` de los demás dispositivos.
- **CSRF.** Toda operación que cambia datos debe reenviar en la cabecera `X-XSRF-TOKEN` el token de la cookie `XSRF-TOKEN`. El frontend lo hace en `src/api/http.ts`.
- **Permisos.** Todas las cuentas tienen los mismos. La tabla admite más usuarios para el futuro.

## Próximas fases

- **Fase 5 (segunda parte):** publicación en internet.

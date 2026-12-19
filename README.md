# Gestión de Insumos Médicos · Inventario y Pedidos

[![CI](https://github.com/EvaMoreno11/gestion-insumos-medicos/actions/workflows/ci.yml/badge.svg)](https://github.com/EvaMoreno11/gestion-insumos-medicos/actions/workflows/ci.yml)

Aplicación web *mobile-first* para gestionar el inventario y los pedidos de un pequeño negocio de distribución de insumos médicos (jeringas, agujas, guantes, gasas, etc.).

Nace de un problema real: al recibir un pedido por llamada o WhatsApp, el repartidor no siempre sabe si tiene el producto en stock, ni de qué lote o con qué fecha de vencimiento. Luego el pedido se formaliza a mano en Excel.

## Capturas

Con los datos de demostración (productos y clientes inventados).

| Inicio | Inventario | Producto | Pedido |
|:---:|:---:|:---:|:---:|
| <img src="docs/capturas/inicio.png" width="200" alt="Inicio con accesos a cada sección"> | <img src="docs/capturas/inventario.png" width="200" alt="Inventario con buscador y stock"> | <img src="docs/capturas/producto.png" width="200" alt="Ficha del producto con sus lotes y precios"> | <img src="docs/capturas/pedido.png" width="200" alt="Pedido con disponibilidad, costo y ganancia"> |

| Nota en PDF | Cobranzas | Menú ☰ | Alertas |
|:---:|:---:|:---:|:---:|
| <img src="docs/capturas/nota-pdf.png" width="200" alt="Vista previa de la nota de pedido en PDF"> | <img src="docs/capturas/cobranzas.png" width="200" alt="Cobranzas vencidas y por cobrar"> | <img src="docs/capturas/menu.png" width="200" alt="Menú desplegable con los contadores de cada sección"> | <img src="docs/capturas/alertas.png" width="200" alt="Alertas de stock bajo"> |

**En la PC**

<img src="docs/capturas/pc-inicio.png" width="820" alt="Inicio en la PC: el resumen con el gráfico de ventas por mes y los avisos">

<img src="docs/capturas/pc-pedido.png" width="820" alt="Pedido en la PC, en dos columnas">

## Funcionalidades

**Disponibles**
- Catálogo de productos por categoría, marca y presentación, con uno o más códigos de barras.
- **Categorías** administrables desde la app: se crean al registrar un producto (botón "+ Nueva") o en Productos → Categorías, donde se renombran y se eliminan las que no tienen productos. Cada una muestra cuántos productos tiene, y no se repiten nombres aunque cambien las mayúsculas o las tildes ("ALGODON" = "Algodón").
- Código interno automático por categoría (`JER-00001`, `GUA-00002`…) o manual.
- Detección de duplicados aunque estén escritos distinto ("Gasa estéril 10x10" = "GASA ESTERIL 10 x 10").
- Buscador "¿tengo esto?" que no distingue mayúsculas ni tildes: `jer 5ml` encuentra "Jeringa 5 ml…" ([cómo funciona](docs/modelo-datos.md#cómo-funciona-el-buscador)).
- Búsqueda por código de barras.
- Stock **por lote** con fecha de vencimiento. Las salidas usan **FEFO** (*First Expired, First Out*): primero sale el lote que vence antes. Los lotes vencidos nunca se despachan. Entre lotes que vencen el mismo mes se parte lo menos posible: si uno alcanza solo, sale todo de ese (el más chico que alcance), así no se abre una caja cerrada cuando bastan las sueltas, y un pedido de una caja entera se lleva la caja.
- **Corregir un lote** mal registrado, en la app o en el Excel importado: número, vencimiento y cantidad. El cambio de cantidad queda como ajuste en el historial, con su motivo. Si el número nuevo ya es de otro lote del producto, la app avisa y los une en uno solo, sumando las unidades. Las notas ya despachadas muestran el lote corregido.
- Entradas (compras) con su **costo** y un botón para reutilizar el lote de la última compra, salidas y ajustes con historial (kárdex). El producto toma el último costo de compra y cada lote guarda su costo promedio, así se sabe cuánto costó lo vendido. Las salidas simultáneas no pueden usar las mismas unidades, porque los lotes se bloquean con `SELECT … FOR UPDATE`.
- **Costo por docena o paquete:** si se compra por paquete y se registra por unidad, en el costo se escribe la división (`30÷12`) con el botón **÷** que está al lado del campo (el teclado numérico del celular no lo tiene). Debajo se ve el resultado ("= S/ 2.50 por unidad"), que se guarda con 4 decimales para que el total cuadre con la boleta: 25 ÷ 12 = 2.0833, y 12 unidades suman S/ 25.00.
- **Entradas registradas por día** (pestaña de Registrar entrada): al entrar se ven las de los últimos 7 días, separadas por día con cuántas entradas y cuánto suma cada uno. De cada día se ven las 3 primeras y "Ver N más de este día" despliega el resto, así los días anteriores quedan cerca. Se busca por producto o por N° de lote en todo el historial, y con **Elegir fechas** se ve cualquier periodo, igual que en los despachados. No incluye la carga inicial del Excel, igual que las compras del Resumen.
- **El mismo lote con dos vencimientos:** si llega un lote que ya está registrado con otra fecha, la app dice cuándo entró y cuántas unidades le quedan, y pregunta qué fecha dice la caja. Con un toque corrige la anterior y guarda la entrada, o la guarda con la fecha que ya tenía.
- **Editar o eliminar una entrada** que se registró mal (tocándola en Entradas registradas): se corrige el lote, el vencimiento, la cantidad y el costo, y cambia la compra misma: el stock, las compras del Resumen y, si fue la última, el costo del producto. La ganancia de lo ya vendido no cambia; lo que se venda después sale con el costo corregido. Si una parte ya salió, no se puede eliminar ni dejar en menos de lo que salió.
- Semáforo de stock (agotado, bajo, normal) en el buscador.
- **En el celular, deslizar la pantalla cierra el teclado** (hacia arriba o hacia abajo, en toda la app), igual que el ✓ del teclado: la cantidad, el precio o el costo que se estaba escribiendo se guarda y el total se actualiza. La lista de resultados del buscador se queda a la vista para tocar el producto.
- **Descargar inventario y catálogo** (desde Consultar inventario): el inventario completo en Excel, con todos los productos aunque no tengan stock, sus costos y una hoja de lotes (uso interno); y el catálogo para clientes en PDF o Excel, por categoría, sin precios o con la lista de precios de un cliente (costo + su porcentaje). El catálogo incluye solo los productos con stock mínimo.
- **Corregir un pedido despachado** (devoluciones, entregas de más o de menos, precios): se cambian cantidades, precios e ítems, con un motivo opcional. Cada línea muestra su monto (también la de un producto agregado) y se actualiza mientras se escribe. Lo devuelto vuelve al lote del que salió (si salió de varios, la app pregunta a cuál), lo agregado sale del inventario, con **Cambiar lotes** se elige de qué lotes sale cada producto ("Todo de este" o repartido entre varios), la nota mantiene su número y queda un historial de correcciones. Un producto quitado deja de verse en el pedido y en Corregir (queda en el historial: "5 → 0 (quitado)"); si se vuelve a agregar, regresa su línea. Si el cliente ya había pagado más que el nuevo total, se muestra su saldo a favor.
- **Cobranzas:** cada pedido despachado queda por cobrar. Después se anota el plazo (contado o crédito a N días, que queda como el habitual del cliente) y los pagos parciales o totales (efectivo, Yape, Plin o transferencia). La pantalla separa lo vencido, lo que está por cobrar y lo que aún no tiene plazo, y el inicio avisa cuántos clientes tienen cobros vencidos. La pestaña **Pagados** muestra las notas ya pagadas completas (primero las que se terminaron de pagar hace menos, con la fecha y cómo pagaron) y tiene un buscador por cliente, local o N° de nota. En el celular, las pestañas van en dos filas.
- **Proveedores:** un control de lo que se les debe por las compras que no se pagan al contado. Se anota la deuda (el proveedor se crea con solo escribir su nombre), y luego "Registrar pago" (en partes) o "Pagó todo". Tiene pestañas Por pagar (primero la más antigua) y Pagadas, y el inicio avisa cuántas deudas faltan pagar. No cambia el Resumen: las compras ya se cuentan con las entradas.
- **El inicio es el resumen del negocio:** ventas, ganancia bruta con margen, lo cobrado y compras del periodo (este mes, el mes pasado, este año o un rango de fechas), comparados con el periodo anterior; un gráfico de ventas de los últimos 12 meses; lo que espera atención (pedidos pendientes, alertas, por comprar, cobros vencidos y deudas con proveedores); y los detalles: productos más vendidos, mejores clientes, clientes que dejaron de comprar, valor del inventario (si un producto con stock no tiene costo, dice cuál es y en qué lote), productos sin movimiento, vencido sin vender (con lo **dado de baja por vencido** en el periodo) y pendiente por entregar. El **ojo** de la barra oculta los montos (`S/ •••`) por si alguien más ve la pantalla, y se recuerda en el dispositivo. Las direcciones viejas `/resumen` y `/resumen/detalles` llevan al inicio.
- **Volver al mismo lugar:** al regresar de un detalle (con ‹, el atrás del navegador o deslizando en el iPhone), la pantalla anterior queda donde estaba: hasta dónde se había bajado, lo abierto con "Ver más" o "Ver todos", el día desplegado y la búsqueda, con los datos al día. Al entrar por el menú se empieza arriba.
- **Modo oscuro** ("azul noche"): al principio sigue lo que tenga el celular o la PC; la **luna** (o el **sol**) al lado del ojo, en el inicio, pasa a oscuro (o a claro) y se recuerda en el dispositivo. Se pone antes de dibujar la pantalla, sin destello blanco al abrir. El PDF y el Excel no cambian: siempre salen en blanco.
- **Navegación:** barra superior blanca y delgada. En el celular, el botón **☰** abre el menú desde cualquier sección (las pantallas de detalle tienen "atrás"); en la PC, la barra lateral se abre (iconos y nombres) o se cierra (solo iconos) con ☰ y se recuerda. El menú y la barra lateral se abren y se cierran deslizándose (sin animación si el dispositivo pide reducir el movimiento). Los botones "+ Nuevo…" del pie de las listas son blancos con borde gris y, en la PC, van centrados. El menú muestra contadores: pedidos pendientes, por comprar, clientes con cobros vencidos (en rojo), deudas con proveedores y alertas.
- Pantalla de **Alertas** con tres pestañas: productos con stock igual o menor a su mínimo, filtrables por categoría (para saber qué comprar; los que no tienen mínimo no avisan, por ejemplo si están descontinuados; primero los que salieron en más pedidos en los últimos 3 meses y, al final, los que no se vendieron), lotes que vencen en el próximo año y lotes vencidos con unidades. En Stock bajo, cada producto tiene "🛒 Agregar a Por comprar": de un toque lo agrega sin cantidad y el botón pasa a "✓ En Por comprar" (también si ya estaba por un pedido). En Consultar inventario va el mismo botón, más chico ("🛒 Agregar" → "✓ Agregado"), y en la PC como columna "Por comprar" de la tabla. En Vencidos, cada lote tiene **"Dar de baja"**: lo deja en 0 con un ajuste "Baja por vencido", que queda en el historial del producto.
- **Historial de cada producto** (en su ficha; en la PC, en la columna derecha): todo lo que le pasó, de lo más reciente a lo más antiguo y separado por día: entradas con su costo, salidas y devoluciones con su N° de nota y cliente (abren el pedido), ajustes con su motivo y bajas por vencido, cada uno con cuánto quedó en su lote.
- **Importar desde Excel** (Configuración → Importar desde Excel): el inventario con la [plantilla de inventario](docs/plantilla_inventario.xlsx) y los clientes con la [plantilla de clientes](docs/plantilla_clientes.xlsx). Primero se valida sin guardar nada y se ve el reporte de errores por fila; la importación es todo o nada.
- Vencimientos por mes y año: un lote que vence en 03/2027 se puede usar durante todo marzo.
- **Precios por cliente:** cada producto guarda su costo y cada cliente un porcentaje. Precio = costo + porcentaje, redondeado a 2 decimales. Si a un cliente se le puso a mano un precio especial para un producto, sus pedidos siguientes, sus correcciones y su lista de precios usan ese precio (el más reciente) en vez del calculado.
- **Categorías de precio** internas (A = 12 %, B = 15 %, C = 20 %, ampliables) que nunca se muestran al cliente.
- **Clientes** con uno o varios locales de entrega. Se buscan por razón social, RUC, nombre del local (p. ej. el de la botica) o contacto.
- **Medallas de los clientes:** 🥇 oro, 🥈 plata o 🥉 bronce según lo que dejaron (la ganancia) en los últimos 12 meses, con proporciones fijas entre los que compraron en ese tiempo: oro el 20 % que más dejó, plata el 30 % siguiente y bronce el resto. Un 💤 se suma a la medalla si el cliente no compra hace más de 60 días ("No compra hace 74 días"). Quien no compró en el año no tiene medalla. La pantalla de Clientes los numera a todos (1, 2, 3…, también a los que no tienen compras) y, al buscar, cada uno conserva su número. La lista de clientes va de mejor a menos bueno (al final, por nombre, los que no compraron en el año), y la medalla se ve también en la ficha, al elegir el cliente de un pedido nuevo y en "Mejores clientes". Se calcula al momento, así que se actualiza sola cada día.
- **Pedidos por cliente:** se arman como borrador, con el precio de cada línea calculado (costo + porcentaje) y editable, y el total siempre actualizado. También admiten ítems escritos a mano que aún no están en el catálogo. En el celular, el buscador para agregar productos va después del último ítem. Al agregar uno, la pantalla baja sola hasta él y lo resalta un momento (también en la PC, donde el buscador queda fijo a la izquierda y su lista de resultados tiene su propia barra para bajar). Debajo del precio de cada ítem se ve su costo, chico y en gris (uso interno, nunca en la nota), y si el precio es menor que el costo el recuadro del precio se pone en rojo; en Corregir un despachado se ve el costo con el que salió de sus lotes.
- **Faltantes con prioridad:** se puede pedir más de lo que hay. El stock se separa en el orden de la fila de pendientes, así dos pedidos nunca aparecen completos contando las mismas unidades. Por defecto va primero el más antiguo; con la flecha **⤒** de la lista de Pendientes un pedido pasa al primer lugar y se queda primero con los productos (por ejemplo, un pedido urgente frente a una cotización que separó stock), y con la **⬇** baja un lugar (el que le seguía pasa antes). Un saldo conserva el lugar de su pedido. La lista de Pendientes va en ese orden (en la PC, en una sola columna centrada).
- **Ganancia por producto:** en el inicio, "Productos más vendidos" muestra la ganancia y el margen de cada uno, se puede ordenar por ventas o por ganancia y se ve de 10 en 10, hasta 50.
- **Ganancia por cliente:** en el inicio, "Mejores clientes" muestra a todos los que compraron en el periodo con su medalla, su ganancia y su margen, y se puede ordenar por ganancia (para saber a quién recompensar). En las listas del inicio, al cliente se le reconoce por su botica: si tiene un solo local con nombre, sale ese nombre y debajo su razón social; si tiene varios locales, sale su razón social y cuántos locales tiene. La ficha de cada cliente muestra su medalla, lo que compró en el año, su ganancia y su último pedido.
- **Productos que compra cada cliente** (uso interno; el cliente no lo ve): al entrar a un cliente se abre la pestaña "Productos que compra", con todo lo que se le vendió en pedidos despachados, el último precio, la fecha y la cantidad de esa última venta (primero lo más reciente) y un buscador. Al tocar un producto se ven todas sus ventas: fecha, N° de nota, cantidad, precio y total. Sus datos quedan en la pestaña "Datos del cliente".
- **Costo, ganancia y margen de cada pedido** (uso interno, nunca en la nota): en el pedido, junto al total, y en las listas de Pendientes y Despachados ("gana S/ 120.00 · 12 %"). En un despachado es el costo real de los lotes que salieron; en un borrador, un estimado con el costo actual. El margen se calcula como en el Resumen: la ganancia sobre lo vendido con costo conocido. Si se vende por debajo del costo dice "pierde", en rojo.
- **Lista "Por comprar":** lo que falta de cada producto sumando todos los pedidos pendientes, y cuánto costaría comprarlo todo (lo que falta × el último costo de cada producto).
- **Agregar a mano a Por comprar** (botón "+ Agregar producto", "🛒 Agregar a Por comprar" en la ficha del producto, o de un toque desde Alertas → Stock bajo): un recordatorio para no olvidarse de comprar algo aunque ningún pedido lo espere. Al agregarlo se ve cuánto hay, lo separado para pedidos y el mínimo; la cantidad es opcional (si se escribe, se suma al costo de la lista) y se puede anotar una nota. Sale arriba, en "Agregados a mano", con el mismo formato de tarjeta y "COMPRAR" en azul. Si ese producto ya faltaba para un pedido, sale una sola vez con todo sumado. Se quita solo al registrar una entrada de ese producto, o con "Quitar".
- **Alistar con lotes:** cada ítem de un pedido pendiente muestra de qué lotes sacarlo, igual que en un despachado: lo que le toca según su lugar en la fila, con la regla de siempre (primero el que vence antes y, si vencen el mismo mes, de un solo lote cuando alcanza). Así se puede alistar el pedido antes de que llegue lo que falta, sin despacharlo. La etiqueta del lote es gris si el producto tiene un solo lote con unidades y **violeta** si tiene guardado más de uno (contando los vencidos): hay que buscar el que dice. Al despachar salen **exactamente esos lotes**, aunque se despache fuera de turno. Con **Cambiar lotes**, al lado de las etiquetas, se elige a mano de qué lotes sale (por ejemplo, "Todo de este"), igual que al corregir un despachado: queda "elegido a mano", los demás pedidos se reparten lo que queda sin perder unidades y "Volver a lo automático" lo deshace. Si después cambia la cantidad del ítem o ya no hay esas unidades, vuelve solo a lo automático. Un pedido pendiente tiene dos PDF:
  - **Alistar** (uso interno): una fila por lote, una fila **FALTA** con lo que todavía no hay, sin precios ni total.
  - **Cotización** (para el cliente): una fila por producto con la cantidad pedida, su precio y el total. Lleva el lote que vence antes de los que tiene separados; si no hay unidades, el último lote que se compró (en blanco si ya venció o si el producto nunca tuvo lote).
- **Despacho en una transacción:** descuenta los lotes que el pedido mostraba para alistar, asigna el número de nota y deja registrado qué lotes se entregaron.
- **Despachados por día:** al entrar se ven los de los últimos 7 días, separados por día con cuántos pedidos y cuánto suma cada uno. Se busca por cliente, local o N° de nota en todo el historial, y con **Elegir fechas** (desde y hasta, con el calendario del celular) se ve cualquier día, mes o año. La lista carga de 50 en 50.
- **Entregas parciales:** si faltan unidades, se puede entregar lo que hay. Lo que falta pasa a un pedido nuevo (saldo) con los mismos precios y la prioridad del original. La app muestra lo pedido, lo entregado y lo pendiente; el cliente solo recibe la nota de lo que se le entrega. Cuando llega lo que faltaba, **Unir lo que hay a la nota** pasa al pedido original lo que ya hay del saldo, para que no quede partido en varias notas: primero muestra qué pasa a la nota y qué sigue en el saldo, y al confirmar se agrega como una corrección (sale de los lotes, la nota conserva su número y queda en su historial). Si se une todo, el saldo desaparece.
- **Nota de pedido en PDF y Excel** (del pedido despachado), con una fila por lote y lista para imprimir en A4. Tiene el estilo de una factura: blanco y negro, líneas finas y sin franjas pintadas. Si juntando un poco las filas (1 mm como máximo, con la misma letra) ocupa una hoja menos, se juntan solas, y el total nunca queda solo en la última hoja. Lleva el RUC o DNI del cliente, si lo tiene, para facturar. El total tiene espacio para montos de hasta 6 cifras. El lote cabe en una sola línea hasta unos 11 caracteres. En el Excel, antes del lote y del vencimiento van las celdas "LOTE:" y "VCTO:", así al copiar la fila para facturar en MiFact se copian también esas palabras (si un producto no tiene lote o no vence, van vacías). No incluye costos ni porcentajes. En el celular, el PDF (y el del catálogo) se abre en una **vista previa** dentro de la app, como en WhatsApp, con el botón Compartir (WhatsApp, Imprimir, Archivos); en la PC se abre en otra pestaña del navegador.
- **Pedidos "Solo tabla":** se entregan con un documento que solo tiene la tabla de productos y el total (sin nombres, fecha ni número). Descuentan el inventario igual que cualquier pedido y no gastan la numeración de las notas.
- **Ítems escritos a mano → productos:** un ítem que no estaba en el inventario se registra como producto desde el pedido (con el formulario ya lleno) o se cambia por uno existente, y la línea conserva su cantidad y su precio.
- **Aplicación para el celular** (se instala desde el navegador): consultar inventario, armar pedidos con el total en vivo, registrar entradas, ver lo que falta comprar y administrar clientes y productos. Cuando se publica una versión nueva, la app lo avisa y se actualiza con un toque (en el iPhone, la app instalada queda abierta con la versión anterior).
- **Inicio de sesión** con Spring Security: contraseñas con BCrypt, opción "Recordarme" por 30 días, bloqueo tras 5 intentos fallidos, protección CSRF y cambio de contraseña ([reglas](docs/modelo-datos.md#fase-5-inicio-de-sesión)).
- El nombre y el **logo** del negocio y la serie y el número de las notas se configuran desde la propia app; no están en el código. El logo (PNG o JPG) sale en el PDF de la nota, la cotización y el catálogo; no en "Solo tabla", "Para alistar" ni los Excel.
- **Facturas y boletas electrónicas** enviadas directo a SUNAT, sin intermediarios ([reglas](docs/modelo-datos.md#facturas-y-boletas-electrónicas-sunat)): desde un pedido despachado se emite su factura o boleta con todo ya lleno (cliente, razón social de la vez anterior, el local del pedido con su dirección, contado o crédito según su plazo, cada producto con su lote y vencimiento), se firma con el certificado digital y se envía. Antes de emitirla, **"Ver vista previa"** muestra el PDF tal como saldrá (sin número, QR ni firma, y con "VISTA PREVIA" arriba), sin guardarlo ni enviarlo. Si SUNAT no responde, la app reintenta sola. El PDF lleva el local del pedido si el cliente tiene más de uno, el precio de cada producto con y sin IGV, el QR, el monto en letras, las cuotas y las cuentas bancarias con el logo de cada banco. Una factura se anula con una nota de crédito y la nota de pedido se corrige y se factura de nuevo. En Pedidos → Despachados, cada tarjeta dice **"Facturado"** (en verde) si su factura o boleta fue aceptada, o **"Por enviar a SUNAT"** (en ámbar); sin etiqueta, falta facturarlo. En **Facturas** se ve lo facturado en el mes, con su IGV, y se descarga un .zip para el contador (registro de ventas en Excel, PDF, XML y constancias de SUNAT). Los clientes consultan y descargan sus comprobantes sin cuenta en la página **/consulta**, con la serie y el número (como en la consulta de SUNAT, sin los ceros), la fecha, el total y su RUC o DNI. En Configuración se ve hasta cuándo vale el certificado digital, con un aviso un mes antes de que venza. Se prueba primero en el ambiente de pruebas de SUNAT, y viene apagada hasta configurarla ([cómo](docs/despliegue.md#7-facturación-electrónica-sunat)).
- **Lista para publicar en internet:** una sola imagen Docker entrega la aplicación web y la API, con Render y Neon en sus planes gratuitos ([guía paso a paso](docs/despliegue.md)) y un script de copias de seguridad.

**A futuro**
- Reconocer listas pegadas desde WhatsApp.
- Escaneo de códigos de barras.
- Facturación: pasar a producción (certificado real y series nuevas), un mes en paralelo con el sistema actual.

## Stack

| Capa | Tecnología |
|---|---|
| Backend | Java 25, Spring Boot 4, Spring Data JPA, Spring Security, Bean Validation, Apache POI (Excel), OpenPDF |
| Base de datos | PostgreSQL 17, migraciones con Flyway |
| Documentación API | OpenAPI / Swagger UI (springdoc) |
| Frontend | React 19, React Router, TypeScript, Vite, Tailwind CSS 4, pdf.js (vista previa de PDF, se carga solo al usarla); instalable en el celular (manifiesto web) |
| Tests | JUnit 5, MockMvc y Testcontainers (backend); Vitest (frontend); Playwright (pruebas de navegador) |
| Publicación | Docker (con caché AOT de Java para arrancar más rápido), Render y Neon |

## Estructura

```
├── backend/            API REST (Spring Boot)
├── frontend/           Aplicación web para el celular (React)
├── e2e/                Pruebas de navegador (Playwright) y capturas del README
├── docs/               Documentación, capturas, plantillas de carga y guía de publicación
├── scripts/            Copia de seguridad de la base de producción
├── docker-compose.yml  PostgreSQL para desarrollo local
├── Dockerfile          Imagen de producción (aplicación web + API)
└── render.yaml         Configuración del servidor en Render
```

El backend está organizado **por funcionalidad**: cada paquete (`categoria`, `producto`, …) contiene su entidad, repositorio, servicio, controlador y DTOs. Ver el [modelo de datos](docs/modelo-datos.md).

El frontend separa la comunicación con la API (`src/api`: tipos y una función por operación), los componentes reutilizables (`src/componentes`) y una pantalla por ruta (`src/paginas`). Las reglas de negocio viven en el backend: el frontend solo muestra lo que la API calcula (precios, faltantes, totales).

## Decisiones técnicas

- **Stock por lote con FEFO.** Cada salida guarda de qué lote salió, para poner lote y vencimiento en la nota. Dos despachos al mismo tiempo no pueden usar las mismas unidades: los lotes se bloquean con `SELECT … FOR UPDATE`.
- **Ganancia con el costo real.** Cada lote guarda su costo promedio ponderado, así que la ganancia de una venta usa el costo de los lotes que salieron, no el último precio de compra.
- **Una sola app en un solo dominio.** El backend entrega también la aplicación web. La sesión usa una cookie con protección CSRF, y Safari no la bloquea porque no hay dominios cruzados.
- **Pensada para servidores gratuitos.** La base de datos (Neon) se apaga cuando no se usa, por eso la app no deja conexiones abiertas. Java 25 arranca más rápido con una caché AOT creada al construir la imagen.
- **Cambios seguros con datos reales.** Cada cambio en `main` se publica solo. Las migraciones de Flyway solo agregan, nunca borran, y una copia de seguridad automática de la base se guarda cada noche.
- **Tres niveles de pruebas en cada *pull request*:** las reglas del backend contra un PostgreSQL real, las funciones del frontend y las pantallas en un navegador.

## API

| Método | Endpoint | Descripción |
|---|---|---|
| `GET` | `/api/auth/estado` | ¿Hay sesión? ¿Falta crear la primera cuenta? (público) |
| `POST` | `/api/auth/login` · `/configurar` · `/salir` | Entrar, crear la primera cuenta, cerrar sesión |
| `PUT` | `/api/auth/clave` | Cambiar la contraseña |
| `GET` | `/api/categorias` | Listar categorías, con cuántos productos tiene cada una |
| `POST` / `PUT` / `DELETE` | `/api/categorias[/{id}]` | Crear, renombrar o eliminar (solo si no tiene productos) |
| `GET` | `/api/productos?buscar=&categoriaId=&pagina=&tamano=` | Buscar productos (paginado) |
| `GET` | `/api/productos/{id}` | Detalle de un producto |
| `GET` | `/api/productos/codigo-barras/{codigo}` | Buscar por código de barras |
| `POST` / `PUT` | `/api/productos[/{id}]` | Registrar o actualizar |
| `PATCH` | `/api/productos/{id}/desactivar` · `/activar` | Desactivar o reactivar |
| `POST` | `/api/movimientos/entrada` | Ingresar unidades a un lote (lo crea si no existe) |
| `POST` | `/api/movimientos/salida` | Sacar unidades por FEFO, o de un lote específico |
| `POST` | `/api/movimientos/ajuste` | Corregir un lote a la cantidad real |
| `PUT` | `/api/lotes/{id}` | Corregir número, vencimiento y cantidad de un lote; con `"unir": true` lo une con otro del mismo número |
| `POST` | `/api/lotes/{id}/baja` | Dar de baja un lote vencido (queda en 0 con un ajuste "Baja por vencido") |
| `GET` | `/api/movimientos?productoId=` | Historial de un producto (con el pedido y el cliente de cada salida o devolución) |
| `GET` | `/api/movimientos/entradas?buscar=&desde=&hasta=` | Entradas registradas (por producto o N° de lote), con lo que suma cada día |
| `GET` | `/api/movimientos/entradas/{id}` | Una entrada, con cuántas de sus unidades ya salieron |
| `PUT` | `/api/movimientos/entradas/{id}` | Corregir lote, vencimiento, cantidad y costo de una entrada; con `"unir": true` la une con otro lote del mismo número |
| `DELETE` | `/api/movimientos/entradas/{id}` | Eliminar una entrada registrada por error (409 si ya salió alguna unidad) |
| `GET` | `/api/alertas/stock-bajo` · `/por-vencer?dias=` · `/vencidos` | Alertas |
| `POST` | `/api/pedidos/{id}/correcciones` | Corregir un pedido despachado (cantidades, precios, ítems y de qué lotes sale cada uno; motivo opcional) |
| `PUT` | `/api/pedidos/{id}/plazo` | Anotar cómo paga un pedido despachado (contado o crédito a N días) |
| `POST` / `DELETE` | `/api/pedidos/{id}/pagos[/{pagoId}]` | Registrar un pago, o borrar uno mal registrado |
| `GET` | `/api/exportar/inventario.xlsx` · `/catalogo.pdf` · `/catalogo.xlsx?clienteId=` | Inventario completo (interno) y catálogo para clientes |
| `GET` | `/api/cobranzas` | Notas con saldo pendiente: vencidas, por cobrar y sin plazo |
| `GET` | `/api/cobranzas/pagados?buscar=` | Notas ya pagadas completas, de la más reciente a la más antigua |
| `GET` | `/api/pedidos/despachados?buscar=&desde=&hasta=` | Despachados por fecha de despacho, con lo que suma cada día |
| `GET` | `/api/pedidos/{id}/precio-sugerido?productoId=` | Precio que se propone: el especial del cliente o costo + porcentaje |
| `GET` | `/api/proveedores` · `/api/proveedores/resumen` | Proveedores y cuánto falta pagarles |
| `GET` / `POST` / `PUT` / `DELETE` | `/api/proveedores/deudas[/{id}]` | Deudas con proveedores (por pagar o `?pagadas=true`) |
| `POST` / `DELETE` | `/api/proveedores/deudas/{id}/pagos[/{pagoId}]` | Pagos a proveedores |
| `GET` | `/api/resumen?periodo=` · `/api/resumen/detalles?periodo=` | Resumen ejecutivo (`MES`, `MES_ANTERIOR`, `ANIO` o `RANGO` con `desde` y `hasta`) |
| `GET` | `/api/resumen/clientes/{id}` | Lo que compró un cliente en el año, con su ganancia y su último pedido |
| `POST` | `/api/importacion/inventario?soloValidar=` | Importar la plantilla de inventario (por defecto solo valida) |
| `POST` | `/api/importacion/clientes?soloValidar=` | Importar la plantilla de clientes (por defecto solo valida) |
| `GET` / `POST` / `PUT` | `/api/clientes[/{id}]` | Buscar (por nombre, RUC, local o contacto; de mejor a menos bueno, con su número en la lista y su medalla), registrar y actualizar clientes y sus locales |
| `PATCH` | `/api/clientes/{id}/desactivar` · `/activar` | Desactivar o reactivar un cliente |
| `GET` | `/api/clientes/{id}/productos?buscar=` · `/{productoId}/ventas` | Productos que se le vendieron al cliente con su última venta, y todas las ventas de uno |
| `GET` / `POST` / `PUT` | `/api/categorias-precio[/{id}]` | Categorías de precio (letra y porcentaje) |
| `GET` / `POST` / `PUT` | `/api/pedidos[/{id}]` | Listar, crear y editar pedidos (borradores) |
| `POST` / `PUT` / `DELETE` | `/api/pedidos/{id}/items[/{itemId}]` | Agregar, cambiar o quitar ítems; devuelve el pedido con su total |
| `PUT` | `/api/pedidos/{id}/items/{itemId}/producto` | Convertir un ítem escrito a mano en un producto del inventario |
| `POST` | `/api/pedidos/{id}/unir` | Unir a su nota lo que ya hay de un saldo (lo que falta sigue en el saldo) |
| `POST` | `/api/pedidos/{id}/primero` | Pasar un pedido pendiente al primer lugar de la fila (se queda primero con el stock) |
| `POST` | `/api/pedidos/{id}/bajar` | Bajar un pedido pendiente un lugar en la fila (el que le seguía pasa antes) |
| `POST` | `/api/pedidos/{id}/despachar` · `/anular` | Despachar (descuenta lotes y numera la nota) o anular. Con `{"entregarLoDisponible": true}` entrega lo que hay y deja el resto en un saldo |
| `GET` | `/api/pedidos/por-comprar` | Lista universal de lo que falta comprar (pedidos y agregados a mano) |
| `PUT` / `DELETE` | `/api/pedidos/por-comprar/a-mano/{productoId}` | Agregar a mano un producto a Por comprar (cantidad y nota opcionales) o quitarlo |
| `POST` | `/api/pedidos/por-comprar/a-mano/{productoId}` | Agregarlo de un toque, sin cantidad (si ya estaba, no cambia nada) |
| `GET` | `/api/pedidos/{id}/nota.pdf` · `/nota.xlsx` | Nota de pedido para imprimir, enviar o facturar |
| `GET` / `PUT` / `DELETE` | `/api/pedidos/{id}/items/{itemId}/lotes` | Pendiente: entre qué lotes elegir, elegir a mano de cuáles sale un ítem o volver a lo automático |
| `GET` | `/api/pedidos/{id}/alistar.pdf` · `/cotizacion.pdf` | De un pedido pendiente: hoja para alistar (por lote, sin precios) y cotización para el cliente |
| `GET` / `PUT` | `/api/pedidos/numeracion` | Número de la próxima nota de pedido |
| `GET` / `PUT` | `/api/negocio` | Datos del negocio para el encabezado de la nota |
| `GET` / `POST` / `DELETE` | `/api/negocio/logo` | Logo de los PDF (PNG o JPG) |
| `GET` / `POST` | `/api/facturacion/pedidos/{id}` | Lo que se propone para facturar un pedido, y emitir su factura o boleta |
| `GET` | `/api/facturacion/pedidos/{id}/vista-previa?tipo&documento&nombre&direccion&vence` | PDF de cómo saldría, sin emitirlo |
| `POST` | `/api/facturacion/comprobantes/{id}/enviar` | Volver a enviar a SUNAT un comprobante que quedó por enviar |
| `POST` | `/api/facturacion/comprobantes/{id}/anular` | Anular una factura o boleta aceptada con una nota de crédito por el total (`{"motivo": "..."}`) |
| `GET` | `/api/facturacion/comprobantes?desde&hasta&buscar` | Lo emitido entre dos fechas, con lo facturado y su IGV |
| `GET` | `/api/facturacion/comprobantes/descarga?desde&hasta` | .zip para el contador: registro de ventas en Excel, PDF, XML y constancias |
| `GET` | `/api/facturacion/comprobantes/{id}/pdf` | PDF de la factura, boleta o nota de crédito |
| `GET` / `PUT` | `/api/facturacion` | RUC, razón social, descripción, correo y series con que se factura, y hasta cuándo vale el certificado |
| `GET` | `/api/consulta` | Pública: razón social y RUC de quien emite |
| `GET` | `/api/consulta/comprobante[/pdf\|/xml]?numero&fecha&total&documento` | Pública: el cliente ve su comprobante, o descarga su PDF o XML (429 tras muchos intentos fallidos) |
| `POST` / `PUT` / `DELETE` | `/api/facturacion/cuentas[/{id}]` | Cuentas bancarias que salen en la factura |
| `GET` / `POST` / `DELETE` | `/api/facturacion/cuentas/{id}/logo` | Logo del banco de una cuenta |

Todas las rutas, salvo `/api/health` y las de `/api/auth` marcadas como públicas, exigen sesión (`401` sin ella). Las que cambian datos exigen además el token CSRF.

Los errores siguen el estándar *Problem Details* (RFC 9457). Por ejemplo, un `400` indica qué campo falló y por qué.

## Cómo ejecutarlo en local

Requisitos: **JDK 25** y **Docker Desktop**. Maven no es necesario, porque se usa el wrapper `mvnw`.

```bash
# 1. Levantar la base de datos (puerto 5433)
docker compose up -d

# 2. Ejecutar la API (puerto 8080)
cd backend
./mvnw spring-boot:run        # en Windows: mvnw.cmd spring-boot:run
```

- Estado de la API: http://localhost:8080/api/health

`spring-boot:run` usa el perfil **dev**, que carga productos, lotes, clientes y pedidos de demostración con nombres ficticios. Incluye todos los casos: stock bajo, agotado, por vencer y vencido. El `.jar` de producción no los carga.

### Aplicación (frontend)

Requisito: **Node 24**. Con la API corriendo:

```bash
cd frontend
npm install
npm run dev
```

- En la PC: http://localhost:5173
- **En el celular**, conectado al mismo wifi: abre la dirección *Network* que muestra `npm run dev` (por ejemplo `http://192.168.1.20:5173`). En iPhone, para instalarla: Safari → Compartir → **Agregar a inicio**.

En desarrollo, Vite reenvía las llamadas a `/api` al backend (puerto 8080), así que no hace falta configurar nada más.

La primera vez, la app pide **crear la cuenta** (usuario y contraseña). Con la sesión iniciada, la documentación interactiva de la API queda en http://localhost:5173/swagger-ui.html.

### Variables de entorno (producción)

| Variable | Para qué sirve |
|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Conexión a PostgreSQL (`jdbc:postgresql://HOST/BASE?sslmode=require`). |
| `APP_CLAVE_RECORDAR` | Clave secreta larga para firmar la cookie "Recordarme". Si cambia, todos deben volver a entrar. |
| `APP_CODIGO_CONFIGURACION` | Opcional. Código que se pide para crear la primera cuenta. |
| `SUNAT_AMBIENTE` | `APAGADO` (por defecto), `PRUEBAS` o `PRODUCCION`. |
| `SUNAT_CERTIFICADO`, `SUNAT_CERTIFICADO_CLAVE` | Solo en producción: el certificado digital en base64 y su contraseña. |
| `SUNAT_USUARIO`, `SUNAT_CLAVE` | Solo en producción: el usuario secundario de la Clave SOL (sin el RUC) y su clave. |
| `APP_URL_PUBLICA` | Opcional: la dirección de la app que sale en el PDF ("Consúltala en: …/consulta"). Render pone sola la suya (`RENDER_EXTERNAL_URL`); solo hace falta con un dominio propio. |

En desarrollo todas tienen valores por defecto; en producción `APP_CLAVE_RECORDAR` debe definirse siempre. El perfil **prod** (que activa el `Dockerfile`) agrega lo propio del servidor: cookies solo por HTTPS, encabezados del proxy de Render y conexiones que se cierran solas para que Neon pueda dormir.

### Publicar en internet

Ver la [guía de publicación](docs/despliegue.md): base de datos en Neon, servidor en Render (con `render.yaml`), primera configuración, importación de los datos, instalación en el celular y copias de seguridad. Para probar la imagen en local:

```bash
docker build -t inventario .
docker run -p 8080:8080 -e DB_URL=jdbc:postgresql://host.docker.internal:5433/inventario -e APP_CLAVE_RECORDAR=una-clave-larga inventario
```

### Tests

```bash
cd backend
./mvnw test
```

Los tests de integración levantan su propio PostgreSQL temporal con Testcontainers, así que Docker debe estar corriendo. Los de facturación usan un SUNAT simulado (acepta, rechaza, no responde, corta la respuesta…). Para enviar además comprobantes de todo tipo al servidor de pruebas real de SUNAT: `SUNAT_PRUEBAS=1 ./mvnw test -Dtest=SunatDePruebasTest` (tarda más, porque espera 3 segundos entre envíos para que SUNAT no los rechace).

```bash
cd frontend
npm run lint && npm test && npm run build
```

**Pruebas de navegador** (`e2e/`): usan la app como una persona, en un iPhone simulado y en la PC. Registran entradas, arman, despachan y corrigen pedidos, anotan pagos, revisan alertas, el resumen, la vista previa del PDF, los lotes para alistar un pendiente y cambiarlos a mano, que el teclado se cierre al deslizar la fila de pedidos pendientes, el menú con el inicio, el modo oscuro, que al volver de un detalle se quede en el mismo lugar, el logo en los documentos y facturar un pedido contra un SUNAT simulado (anularlo, facturarlo de nuevo, descargar el .zip de Facturas y consultarlo sin cuenta) (30 pruebas, unos 3 minutos). Crean sus propios datos (con "E2E" en el nombre), así que se corren sobre la base de desarrollo, nunca sobre la de producción. Con la API y la aplicación corriendo como arriba:

```bash
cd e2e
npm install
node correr.mjs          # todas
node correr.mjs lotes    # solo las que tienen "lotes" en el nombre
```

Usan Microsoft Edge (con `E2E_NAVEGADOR=chrome`, Google Chrome). Si una falla, deja capturas de lo que se veía en `e2e/resultados/`.

En GitHub, la CI ejecuta los tres grupos en cada *pull request*. Para las pruebas de navegador arma la app como en producción (la aplicación web dentro de la API), la arranca con los datos de demostración sobre una base vacía y las corre en Chrome.

Las capturas de este README salen de `node capturas.mjs`, sobre una base nueva con los datos de demostración. El script no corre si encuentra cualquier otro dato.

## Hoja de ruta

- [x] **Fase 0:** entorno, estructura del repositorio y API base
- [x] **Fase 1:** catálogo de productos y categorías, buscador e integración continua
- [x] **Fase 2:** lotes, entradas, salidas FEFO, alertas e importación desde Excel
- [x] **Precios y clientes:** costo por producto, porcentaje por cliente, locales e importación de clientes
- [x] **Fase 3:** pedidos con precios por cliente, faltantes, lista por comprar y nota de pedido en PDF y Excel
- [x] **Fase 4:** aplicación para el celular
- [x] **Fase 5a:** inicio de sesión
- [x] **Fase 5b:** preparación para publicar en internet (Docker, Render, Neon e importación desde la app)
- [x] **En uso:** cobranzas, proveedores, resumen, historial por producto, copias de seguridad automáticas y pruebas de navegador en la CI

## Autora

**Eva Moreno**, estudiante de la Universidad Nacional Mayor de San Marcos.
[GitHub: @EvaMoreno11](https://github.com/EvaMoreno11)

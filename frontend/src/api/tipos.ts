/** Tipos de los datos que devuelve y recibe la API (reflejan los DTO del backend). */

export interface Pagina<T> {
  contenido: T[]
  pagina: number
  tamano: number
  totalElementos: number
  totalPaginas: number
}

// ---------------------------------------------------------------- catálogo

export interface Categoria {
  id: number
  nombre: string
  /** Cuántos productos tiene; solo se puede eliminar con 0 */
  productos: number
}

export type EstadoStock = 'AGOTADO' | 'BAJO' | 'NORMAL'

export interface ProductoResumen {
  id: number
  codigo: string
  nombre: string
  marca: string
  presentacion: string
  unidadMedida: string
  categoriaId: number
  categoria: string
  stockMinimo: number
  stockDisponible: number
  /** De lo disponible, lo que esperan los pedidos pendientes */
  stockSeparado: number
  stockLibre: number
  estadoStock: EstadoStock
  costo: number | null
  activo: boolean
}

/** Un producto de Alertas → Stock bajo. Llegan del que salió en más pedidos al que menos. */
export interface ProductoStockBajo extends ProductoResumen {
  /** false: no se vendió en los últimos 3 meses (va al final, en su propio grupo) */
  conVentas: boolean
}

// ---------------------------------------------------------------- resumen ejecutivo

export type TipoPeriodo = 'MES' | 'MES_ANTERIOR' | 'ANIO' | 'RANGO'

export interface Periodo {
  desde: string
  hasta: string
  anteriorDesde: string
  anteriorHasta: string
  nombre: string
  nombreAnterior: string
}

export interface Resumen {
  periodo: Periodo
  /** cobrado: de lo vendido en el periodo, lo que se ha cobrado hasta hoy */
  ventas: { total: number; pedidos: number; totalAnterior: number; pedidosAnterior: number; cobrado: number }
  /** Plata que entró en el periodo, y lo que se debe hoy */
  cobrado: { total: number; pagos: number; totalAnterior: number; porCobrar: number; vencido: number }
  ganancia: {
    ganancia: number
    /** % sobre las ventas con costo; null si no hay */
    margen: number | null
    ventasConCosto: number
    costoVendido: number
    /** Ventas que no entran en la ganancia (ítems escritos a mano o lotes sin costo) */
    ventasSinCosto: number
    gananciaAnterior: number
    margenAnterior: number | null
  }
  compras: { total: number; entradas: number; entradasSinCosto: number; totalAnterior: number }
  ventasPorMes: { mes: string; ventas: number; ganancia: number; cobrado: number }[]
}

export interface ProductoVendido {
  productoId: number
  nombre: string
  presentacion: string
  marca: string
  unidades: number
  ventas: number
  ganancia: number
  /** % sobre las ventas con costo; null si no se puede calcular */
  margen: number | null
}

export interface DetallesResumen {
  periodo: Periodo
  /** Los primeros 50 por ventas y los primeros 50 por ganancia, del que más vendió al que menos */
  productosMasVendidos: ProductoVendido[]
  /** Todos los que compraron en el periodo, del que más compró al que menos */
  mejoresClientes: ClienteTop[]
  clientesInactivos: (ClienteConBotica & {
    clienteId: number
    ultimoPedido: string
    diasSinComprar: number
    totalHistorico: number
  })[]
  diasInactivo: number
  inventario: {
    valor: number
    unidades: number
    productosSinCosto: number
    valorVencido: number
    lotesVencidos: number
    /** Costo de lo dado de baja por vencido en el periodo */
    valorDadoDeBaja: number
    /** Cuáles son los productos sin costo y en qué lotes sin vencer (null: sin número de lote) */
    sinCosto: { productoId: number; nombre: string; presentacion: string; marca: string; lotes: (string | null)[] }[]
  }
  sinMovimiento: {
    productoId: number
    nombre: string
    presentacion: string
    marca: string
    stock: number
    valor: number | null
    ultimaSalida: string | null
  }[]
  diasSinMovimiento: number
  pendiente: { total: number; pedidos: number; saldos: number }
}

/** Lote por vencer o vencido, con los datos de su producto. */
export interface LoteAlerta {
  loteId: number
  numeroLote: string | null
  fechaVencimiento: string
  /** Negativo si ya venció */
  diasParaVencer: number
  cantidad: number
  productoId: number
  productoCodigo: string
  productoNombre: string
  marca: string
  presentacion: string
}

export interface Lote {
  id: number
  numeroLote: string | null
  fechaVencimiento: string | null
  cantidad: number
  /** Promedio del costo de compra de sus unidades */
  costoPromedio: number | null
  vencido: boolean
  diasParaVencer: number | null
}

export interface PrecioCategoria {
  letra: string
  porcentaje: number
  precio: number
}

export interface ProductoDetalle extends ProductoResumen {
  stockVencido: number
  precios: PrecioCategoria[]
  codigosBarras: string[]
  lotes: Lote[]
  /** Lote de la última compra, aunque ya no tenga unidades; null si nunca hubo entradas */
  ultimoLote: Lote | null
}

export interface ProductoDatos {
  codigo?: string
  nombre: string
  marca: string
  categoriaId: number
  presentacion: string
  unidadMedida: string
  stockMinimo: number
  costo: number | null
  codigosBarras: string[]
}

// ---------------------------------------------------------------- precios y clientes

export interface CategoriaPrecio {
  id: number
  letra: string
  porcentaje: number
}

/** Por lo que dejó en los últimos 12 meses: oro el 20 % que más dejó, plata el 30 % siguiente, bronce el resto */
export type MedallaCliente = 'ORO' | 'PLATA' | 'BRONCE'

export interface ClienteResumen {
  id: number
  /** Puesto en la lista de todos los clientes (1, 2, 3…); al buscar conserva el suyo */
  numero: number
  nombre: string
  rucDni: string | null
  porcentaje: number | null
  /** Letra de su categoría de precio (A, B, C...) o null */
  categoria: string | null
  activo: boolean
  /** Locales cuyo nombre o contacto coincidió con la búsqueda (vacío si solo coincidió el nombre o el RUC) */
  localesEncontrados?: LocalEncontrado[]
  /** null si no compró en los últimos 12 meses */
  medalla: MedallaCliente | null
  /** Su último pedido fue hace más de 60 días */
  dormido: boolean
  /** Días desde su último pedido despachado; null si nunca compró */
  diasSinComprar: number | null
}

export interface LocalEncontrado {
  nombre: string | null
  contacto: string | null
}

export interface Local {
  id: number
  nombre: string | null
  direccion: string | null
  contacto: string | null
  telefono: string | null
}

export interface ClienteDetalle extends Omit<ClienteResumen, 'numero'> {
  observaciones: string | null
  /** Plazo de pago habitual: null = sin definir; 0 = contado; N = crédito a N días */
  plazoDias: number | null
  locales: Local[]
}

export interface LocalDatos {
  id?: number
  nombre: string
  direccion: string
  contacto: string
  telefono: string
}

export interface ClienteDatos {
  nombre: string
  rucDni: string
  porcentaje: number | null
  observaciones: string
  plazoDias: number | null
  locales?: LocalDatos[]
}

// ---------------------------------------------------------------- stock

export interface EntradaDatos {
  productoId: number
  numeroLote: string | null
  /** aaaa-mm-dd; del vencimiento solo cuentan el mes y el año */
  fechaVencimiento: string | null
  cantidad: number
  /** Costo de compra por unidad (de la boleta); pasa a ser el costo del producto */
  costo: number
  nota?: string
  /** El lote ya existe con otro vencimiento y el correcto es el de esta entrada: se corrige el del lote */
  corregirVencimiento?: boolean
}

/** El lote que ya existe con otro vencimiento (viene en el 409 al registrar la entrada). */
export interface LoteRegistrado {
  fechaVencimiento: string | null
  /** null si su entrada se eliminó y solo le quedan ajustes */
  ultimaEntrada: string | null
  /** Unidades de la última entrada */
  entraron: number
  /** Cuántas entradas tiene el lote */
  entradas: number
  quedan: number
}

/** Corrección de un lote mal registrado. El costo no se corrige aquí. */
export interface CorreccionLote {
  numeroLote: string | null
  /** aaaa-mm-dd; null si no vence */
  fechaVencimiento: string | null
  /** Unidades que realmente hay; si cambia, queda un ajuste en el historial */
  cantidad: number
  /** Motivo (opcional) */
  nota?: string
  /** Si ya hay otro lote del producto con ese número, unirlos en uno solo */
  unir?: boolean
}

export interface Movimiento {
  id: number
  tipo: 'ENTRADA' | 'SALIDA' | 'AJUSTE' | 'DEVOLUCION'
  cantidad: number
  /** Entrada: costo de compra. Salida o ajuste: costo promedio del lote */
  costoUnitario: number | null
  numeroLote: string | null
  fechaVencimiento: string | null
  productoNombre: string
}

/** Una entrada de la lista "Entradas registradas" */
export interface EntradaRegistrada {
  id: number
  fecha: string
  cantidad: number
  costoUnitario: number | null
  nota: string | null
  numeroLote: string | null
  fechaVencimiento: string | null
  productoId: number
  productoCodigo: string
  productoNombre: string
  productoPresentacion: string
  productoMarca: string
}

/** Una entrada registrada, con lo que hace falta para corregirla o eliminarla */
export interface EntradaDetalle {
  id: number
  fecha: string
  productoId: number
  productoNombre: string
  productoPresentacion: string
  productoMarca: string
  unidadMedida: string
  numeroLote: string | null
  fechaVencimiento: string | null
  cantidad: number
  costoUnitario: number | null
  /** Unidades de esta entrada que ya salieron: no se puede dejar en menos ni eliminarla si es mayor que 0 */
  cantidadMinima: number
  /** Cuántas entradas más tiene ese lote (el vencimiento es de todo el lote) */
  otrasEntradasDelLote: number
  /** Al eliminarla, el producto se queda con este costo: no hay una compra anterior de donde recuperarlo */
  unicoCosto: boolean
}

/** Corrección de una entrada mal registrada */
export interface CorreccionEntrada {
  numeroLote: string | null
  /** aaaa-mm-dd; null si no vence */
  fechaVencimiento: string | null
  cantidad: number
  /** null solo en las entradas antiguas que se registraron sin costo */
  costo: number | null
  /** Si ya hay otro lote del producto con ese número, unirlos en uno solo */
  unir?: boolean
}

/** Entradas de una búsqueda, con los totales de todo el resultado (no solo de la página) */
export interface EntradasRegistradas {
  entradas: number
  /** Cantidad × costo de cada una; las que no tienen costo no suman */
  total: number
  sinCosto: number
  dias: DiaEntradas[]
  lista: Pagina<EntradaRegistrada>
}

export interface DiaEntradas {
  /** aaaa-mm-dd (día de Lima) */
  fecha: string
  entradas: number
  total: number
  sinCosto: number
}

export interface ResultadoMovimiento {
  productoId: number
  movimientos: Movimiento[]
  stockDisponible: number
}

// ---------------------------------------------------------------- pedidos

export type EstadoPedido = 'BORRADOR' | 'DESPACHADO' | 'ANULADO'

/** NOTA: nota de pedido con nombres y número. SOLO_TABLA: solo la tabla con el total (sin nombres ni número). */
export type DocumentoPedido = 'NOTA' | 'SOLO_TABLA'

export type Disponibilidad = 'DISPONIBLE' | 'PARCIAL' | 'SIN_STOCK' | 'NO_REGISTRADO' | 'DESPACHADO'

/** Entre qué lotes se puede elegir para un ítem pendiente ("Cambiar lotes") */
export interface OpcionesDeLotes {
  /** Lo que le toca en la fila: los lotes elegidos deben sumar esto */
  unidades: number
  /** Primero el que vence antes. "hay" no cuenta lo que otros pedidos eligieron a mano */
  lotes: { loteId: number; numeroLote: string | null; fechaVencimiento: string | null; hay: number }[]
}

export interface LoteEntregado {
  loteId: number
  numeroLote: string | null
  fechaVencimiento: string | null
  cantidad: number
}

export interface PedidoItem {
  id: number
  productoId: number | null
  codigo: string | null
  descripcion: string
  presentacion: string | null
  marca: string | null
  cantidad: number
  precioUnitario: number | null
  precioManual: boolean
  total: number | null
  disponibilidad: Disponibilidad | null
  disponible: number | null
  faltante: number | null
  /** Despachado: de qué lotes salió. Pendiente: de qué lotes saldrá (lo que le toca en la fila, para alistar) */
  lotes: LoteEntregado[]
  /** Pendiente: sus lotes se eligieron a mano con "Cambiar lotes" */
  lotesAMano: boolean
  /**
   * Uso interno (nunca en la nota): en un borrador, el costo actual del producto; en un despachado, el costo con el
   * que salió de sus lotes. null si se escribió a mano o no se sabe
   */
  costoUnitario: number | null
  /** Pendiente: el producto tiene guardado más de un lote con unidades (al alistar hay que buscar cuál) */
  variosLotes: boolean
}

export interface Pedido {
  id: number
  numero: string | null
  estado: EstadoPedido
  documento: DocumentoPedido
  clienteId: number
  cliente: string
  localId: number
  local: string | null
  direccion: string | null
  contacto: string | null
  telefono: string | null
  porcentaje: number
  categoria: string | null
  nota: string | null
  items: PedidoItem[]
  total: number
  itemsConFaltante: number
  itemsSinPrecio: number
  listoParaDespachar: boolean
  /** Tiene faltantes, pero hay algo que entregar ya: lo que falta pasaría a un saldo */
  puedeEntregarParcial: boolean
  /** Pedido original, si este es un saldo */
  origenId: number | null
  origenNumero: string | null
  /** El pedido original y sus saldos (solo si se entregó por partes) */
  grupo: GrupoPedido | null
  creadoEn: string
  despachadoEn: string | null
  /** Pagos y plazo; null si el pedido no está despachado */
  cobro: Cobro | null
  /** Correcciones hechas después de despachar (solo para uso interno) */
  correcciones: CorreccionPedido[]
  /** Costo y ganancia (uso interno); null si está anulado */
  costo: CostoPedido | null
  /** Su factura o boleta; null si no se factura (no despachado, "Solo tabla" o facturación apagada) */
  facturacion: FacturacionDelPedido | null
}

/**
 * Cuánto costó un pedido y cuánto se gana (uso interno, nunca va en la nota). Despachado: costo real de los
 * lotes; borrador: estimado con el costo actual de cada producto.
 */
export interface CostoPedido {
  costo: number
  /** Negativa si se vende por debajo del costo */
  ganancia: number
  /** % de ganancia sobre lo vendido con costo (1 decimal, como en el Resumen); null si nada tiene costo */
  margen: number | null
  /** Ítems que no entran en la cuenta (sin costo conocido o sin precio) */
  itemsSinCosto: number
}

export interface CorreccionPedido {
  id: number
  fecha: string
  motivo: string
  /** Una línea por cambio */
  detalle: string[]
  totalAnterior: number
  totalNuevo: number
}

// ---------------------------------------------------------------- cobranzas

export type MedioPago = 'EFECTIVO' | 'YAPE' | 'PLIN' | 'TRANSFERENCIA'

/** SIN_PLAZO: se debe, pero nadie anotó todavía cómo paga el cliente */
export type EstadoCobro = 'PAGADO' | 'POR_COBRAR' | 'VENCIDO' | 'SIN_PLAZO' | 'A_FAVOR'

export interface PagoRegistrado {
  id: number
  fecha: string
  monto: number
  medio: MedioPago
  nota: string | null
}

export interface Cobro {
  total: number
  pagado: number
  saldo: number
  /** null = sin anotar; 0 = contado; N = crédito a N días desde el despacho */
  plazoDias: number | null
  vence: string | null
  estado: EstadoCobro
  /** Días que faltan para que venza (negativo: días de atraso) */
  dias: number | null
  pagos: PagoRegistrado[]
}

/** Una nota que ya se pagó completa (pestaña Pagados de Cobranzas). */
export interface CobroPagado {
  pedidoId: number
  numero: string | null
  documento: DocumentoPedido
  cliente: string
  local: string | null
  /** aaaa-mm-dd */
  despachado: string
  total: number
  /** Día del último pago, el que la completó (aaaa-mm-dd) */
  pagadoEl: string
  /** Cómo se pagó (varios si pagó en partes) */
  medios: MedioPago[]
}

/** Una nota con saldo pendiente. */
export interface Deuda {
  pedidoId: number
  numero: string | null
  documento: DocumentoPedido
  clienteId: number
  cliente: string
  local: string | null
  despachado: string
  total: number
  pagado: number
  saldo: number
  plazoDias: number | null
  vence: string | null
  estado: EstadoCobro
  dias: number | null
}

export interface Cobranzas {
  totalPorCobrar: number
  totalVencido: number
  /** Clientes con al menos un cobro vencido */
  clientesVencidos: number
  vencidos: Deuda[]
  porCobrar: Deuda[]
  sinPlazo: Deuda[]
  /** Lo que los clientes pagaron de más (p. ej. tras una devolución) */
  totalAFavor: number
  /** Notas con saldo a favor del cliente (saldo negativo) */
  aFavor: Deuda[]
}

export interface GrupoPedido {
  /** Lo que pidió el cliente: entregado + pendiente + anulado */
  pedido: number
  entregado: number
  pendiente: number
  /** Saldos anulados: lo que finalmente no se entregó */
  anulado: number
  pedidos: PedidoDelGrupo[]
}

export interface PedidoDelGrupo {
  id: number
  numero: string | null
  estado: EstadoPedido
  documento: DocumentoPedido
  total: number
  esSaldo: boolean
  creadoEn: string
  despachadoEn: string | null
}

/** Lo que suma un día en la lista de despachados */
export interface DiaDespacho {
  /** aaaa-mm-dd (día de Lima) */
  fecha: string
  pedidos: number
  total: number
}

/** Pedidos despachados de una búsqueda, con los totales de todo el resultado (no solo de la página) */
export interface Despachados {
  pedidos: number
  total: number
  dias: DiaDespacho[]
  lista: Pagina<PedidoResumen>
}

export interface PedidoResumen {
  id: number
  numero: string | null
  estado: EstadoPedido
  documento: DocumentoPedido
  clienteId: number
  cliente: string
  local: string | null
  /** Observaciones internas */
  nota: string | null
  total: number
  cantidadItems: number
  itemsConFaltante: number
  origenId: number | null
  origenNumero: string | null
  creadoEn: string
  despachadoEn: string | null
  /** Costo y ganancia (uso interno); null si está anulado */
  costo: CostoPedido | null
  /** Su factura o boleta válida: aceptada o por enviar a SUNAT; null si no se ha facturado */
  facturacion: Exclude<EstadoComprobante, 'RECHAZADO'> | null
}

export interface PedidoQueEspera {
  pedidoId: number
  cliente: string
  local: string | null
  cantidad: number
  faltante: number
}

/** Un producto de "Por comprar": lo que falta para pedidos, lo agregado a mano, o las dos cosas (una sola vez) */
export interface ProductoPorComprar {
  productoId: number
  codigo: string
  nombre: string
  marca: string
  presentacion: string
  stockDisponible: number
  /** 0 si no tiene mínimo */
  stockMinimo: number
  /** Total pedido en los pedidos pendientes (0 si solo se agregó a mano) */
  pedido: number
  /** Lo que falta para los pedidos */
  faltante: number
  /** Lo que hay que comprar: el faltante más lo agregado a mano (si tiene cantidad) */
  comprar: number
  pedidos: PedidoQueEspera[]
  /** Si se agregó a mano; null si solo lo esperan pedidos */
  aMano: AgregadoAMano | null
}

/** Producto agregado a mano a "Por comprar": un recordatorio, con la cantidad opcional */
export interface AgregadoAMano {
  cantidad: number | null
  nota: string | null
  creadoEn: string
}

export interface ItemNoRegistrado {
  pedidoId: number
  itemId: number
  cliente: string
  local: string | null
  descripcion: string
  presentacion: string | null
  marca: string | null
  cantidad: number
}

export interface PorComprar {
  productos: ProductoPorComprar[]
  noRegistrados: ItemNoRegistrado[]
  /** Cuánto costaría comprar lo que falta: faltante × último costo de cada producto */
  costoTotal: number
  /** Productos que faltan pero no tienen costo: no están en costoTotal */
  productosSinCosto: number
}

// ---------------------------------------------------------------- sesión

export interface EstadoSesion {
  autenticado: boolean
  usuario: string | null
  /** true si aún no existe ninguna cuenta: hay que crear la primera */
  requiereConfiguracion: boolean
  /** true si para crear la primera cuenta se pide el código de configuración */
  requiereCodigo: boolean
  negocio: string
  /** APAGADO: el menú no muestra Facturas; null sin sesión */
  facturacion: AmbienteFacturacion | null
}

// ---------------------------------------------------------------- configuración

export interface Negocio {
  nombre: string
  direccion: string | null
  telefono: string | null
}

export interface Numeracion {
  serie: string
  siguiente: number
  proximoNumero: string
}

// ---------------------------------------------------------------- importación desde Excel

/** Un error o aviso de la importación. fila = número de fila en Excel (0 si es del archivo completo). */
export interface Observacion {
  fila: number
  mensaje: string
}

export interface ResultadoImportacion {
  importado: boolean
  soloValidar: boolean
  filasLeidas: number
  productosCreados: number
  productosExistentes: number
  categoriasCreadas: number
  entradasRegistradas: number
  unidadesIngresadas: number
  errores: Observacion[]
  advertencias: Observacion[]
}

export interface ResultadoImportacionClientes {
  importado: boolean
  soloValidar: boolean
  filasLeidas: number
  clientesCreados: number
  localesCreados: number
  clientesExistentes: number
  errores: Observacion[]
  advertencias: Observacion[]
}

// ------------------------------------------------------------------ proveedores

export interface Proveedor {
  id: number
  nombre: string
}

/** Lo que se le debe a un proveedor por una compra, y los pagos que se le van haciendo */
export interface DeudaProveedor {
  id: number
  proveedorId: number
  proveedor: string
  /** Día de la compra (aaaa-mm-dd) */
  fecha: string
  monto: number
  nota: string | null
  pagado: number
  /** Lo que falta pagar (0 si ya está pagada) */
  saldo: number
  /** Día del último pago, si ya está pagada del todo */
  pagadaEl: string | null
  pagos: PagoRegistrado[]
}

export interface DeudaProveedorDatos {
  /** Nombre del proveedor: si no existe (sin importar tildes ni mayúsculas), se crea */
  proveedor: string
  fecha: string
  monto: number
  nota?: string
}

export interface ResumenProveedores {
  porPagar: number
  deudasPorPagar: number
}

// ------------------------------------------------------------------ ganancia por cliente

/** Lo que hace falta para mostrar a un cliente por su botica en las listas del inicio */
export interface ClienteConBotica {
  nombre: string
  /** El nombre de su único local, con el que lo reconocen; null si va por su nombre (varios locales o sin nombre) */
  botica: string | null
  locales: number
}

export interface ClienteTop extends ClienteConBotica {
  clienteId: number
  pedidos: number
  ventas: number
  /** Ventas con costo conocido menos su costo real */
  ganancia: number
  /** % de ganancia sobre esas ventas; null si ninguna tiene costo */
  margen: number | null
  medalla: MedallaCliente | null
  dormido: boolean
}

/** Lo que compró un cliente en lo que va del año (para su ficha) */
export interface ResumenCliente {
  desde: string
  hasta: string
  ventas: number
  pedidos: number
  ganancia: number
  margen: number | null
  /** Lo vendido que no entra en la ganancia (ítems a mano o de lotes sin costo) */
  ventasSinCosto: number
  /** Día de su último despacho; null si nunca compró */
  ultimoPedido: string | null
}

// ------------------------------------------------------------------ productos que compra un cliente

/** Un producto que se le vendió a un cliente (pedidos despachados), con su última venta */
export interface ProductoComprado {
  productoId: number
  codigo: string
  nombre: string
  presentacion: string
  marca: string
  unidadMedida: string
  /** Precio por unidad de la última venta; null si esa línea no tenía precio */
  ultimoPrecio: number | null
  /** aaaa-mm-dd */
  ultimaVenta: string
  ultimaCantidad: number
  /** En cuántos pedidos lo compró */
  pedidos: number
}

/** Una vez que se le vendió un producto a un cliente */
export interface VentaDeProducto {
  pedidoId: number
  numero: string | null
  /** Día del despacho (aaaa-mm-dd) */
  fecha: string
  cantidad: number
  precio: number | null
  total: number | null
}

// ------------------------------------------------------------------ historial de un producto

/** Un movimiento del historial de un producto (uso interno) */
export interface MovimientoHistorial {
  id: number
  fecha: string
  tipo: 'ENTRADA' | 'SALIDA' | 'AJUSTE' | 'DEVOLUCION'
  /** Entradas, salidas y devoluciones: positiva. Ajustes: con signo (+3 o -2) */
  cantidad: number
  stockResultanteLote: number
  costoUnitario: number | null
  nota: string | null
  loteId: number
  numeroLote: string | null
  fechaVencimiento: string | null
  /** De la carga inicial (importación del Excel) */
  inicial: boolean
  /** Salidas y devoluciones: el pedido, su N° de nota y el cliente */
  pedidoId: number | null
  pedidoNumero: string | null
  cliente: string | null
}

// ------------------------------------------------------------------ facturación (SUNAT)

/** APAGADO: no se ve nada de facturación. PRUEBAS: van al ambiente de pruebas de SUNAT, sin valor legal. */
export type AmbienteFacturacion = 'APAGADO' | 'PRUEBAS' | 'PRODUCCION'
/** NOTA_CREDITO: anula una factura o boleta (por el total) */
export type TipoComprobante = 'FACTURA' | 'BOLETA' | 'NOTA_CREDITO'
/** POR_ENVIAR: SUNAT aún no respondió (la app la vuelve a enviar sola) */
export type EstadoComprobante = 'POR_ENVIAR' | 'ACEPTADO' | 'RECHAZADO'

export interface Comprobante {
  id: number
  tipo: TipoComprobante
  /** "F002-000012" */
  numero: string
  emitidoEn: string
  total: number
  estado: EstadoComprobante
  /** Aceptado: observaciones de SUNAT (o null); si no, por qué no se envió o se rechazó */
  mensaje: string | null
  /** Solo en una nota de crédito: por qué se anuló */
  motivo: string | null
}

export interface FacturacionDelPedido {
  ambiente: AmbienteFacturacion
  /** La última (si SUNAT rechazó alguna o se anuló); null si no se ha facturado */
  comprobante: Comprobante | null
  /** La última que anula `comprobante`; si SUNAT la aceptó, el comprobante está anulado */
  notaCredito: Comprobante | null
}

/** Una fila de la lista de Facturas */
export interface ComprobanteEnLista {
  id: number
  pedidoId: number
  tipo: TipoComprobante
  numero: string
  emitidoEn: string
  /** RUC o DNI del cliente; null si es una boleta sin documento */
  documento: string | null
  cliente: string
  gravada: number
  igv: number
  total: number
  estado: EstadoComprobante
  /** La nota de crédito aceptada que lo anula */
  anuladoCon: string | null
  /** En una nota de crédito: la factura o boleta que anula */
  modifica: string | null
  motivo: string | null
  /** Número de la nota de pedido */
  nota: string | null
}

export interface ListadoComprobantes {
  ambiente: AmbienteFacturacion
  /** Lo facturado en el periodo: las notas de crédito restan y los rechazados no cuentan */
  total: number
  igv: number
  comprobantes: Pagina<ComprobanteEnLista>
}

export interface LineaFactura {
  /** El producto y, en otro renglón, su lote */
  descripcion: string
  unidad: string
  cantidad: number
  precio: number
  total: number
}

/** Lo elegido en la pantalla Facturar */
export interface EleccionFactura {
  tipo: TipoComprobante
  documento: string | null
  nombre: string | null
  direccion: string | null
  /** null = al contado */
  vence: string | null
}

/** Cómo saldría la factura o boleta de un pedido, para revisarla antes de emitirla */
export interface PropuestaFactura {
  ambiente: AmbienteFacturacion
  nota: string
  tipo: TipoComprobante
  documento: string | null
  nombre: string
  /** La de la última factura o boleta del local del pedido; si no tiene, la del local */
  direccion: string | null
  /** Nombre del local del pedido; null si no tiene */
  local: string | null
  /** Hasta cuándo tiene crédito; null si paga al contado, ya pagó o el plazo ya pasó */
  vence: string | null
  plazoDias: number | null
  lineas: LineaFactura[]
  gravada: number
  igv: number
  total: number
}

export interface CuentaBancaria {
  id: number
  banco: string
  numero: string
  cci: string | null
  conLogo: boolean
}

/** Hasta cuándo vale el certificado digital (dura 3 años) */
export interface CertificadoDigital {
  /** El último día en que vale; null si no se pudo abrir */
  vence: string | null
  /** Por qué no se pudo abrir: falta, o la contraseña no es la suya */
  problema: string | null
}

export interface ConfiguracionFacturacion {
  ambiente: AmbienteFacturacion
  /** null si la facturación está apagada */
  certificado: CertificadoDigital | null
  ruc: string | null
  razonSocial: string | null
  descripcion: string | null
  correo: string | null
  serieFactura: string
  serieBoleta: string
  /** Notas de crédito que anulan una factura (FC02) o una boleta (BC02) */
  serieNotaFactura: string
  serieNotaBoleta: string
  cuentas: CuentaBancaria[]
}

// ------------------------------------------------------------------ consulta pública de comprobantes

/** Quién emite: sale arriba en la página de consulta (null si aún no se llenan los datos de facturación) */
export interface EmisorPublico {
  razonSocial: string | null
  ruc: string | null
}

/** Los 4 datos que el cliente copia de su comprobante */
export interface DatosConsulta {
  /** "F002-000123" */
  numero: string
  /** aaaa-mm-dd */
  fecha: string
  total: string
  /** RUC o DNI; vacío si es una boleta sin documento */
  documento: string
}

/** Lo que ve el cliente de su comprobante */
export interface ComprobanteConsultado {
  tipo: TipoComprobante
  numero: string
  /** PRUEBAS si es de prueba (sin valor legal) */
  ambiente: AmbienteFacturacion
  /** Día de emisión (aaaa-mm-dd) */
  fecha: string
  /** RUC o DNI del cliente; null si es una boleta sin documento */
  documento: string | null
  cliente: string
  total: number
  /** Nunca RECHAZADO: esos no se encuentran */
  estado: EstadoComprobante
  /** La nota de crédito aceptada que lo anula, y su fecha */
  anuladoCon: string | null
  anuladoEl: string | null
  /** En una nota de crédito: la factura o boleta que anula */
  modifica: string | null
}

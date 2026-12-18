/** Una función por cada operación de la API. Las pantallas usan esto y no llaman a fetch directamente. */
import { api, construirUrl, descargar } from './http'
import type {
  Categoria,
  CategoriaPrecio,
  ClienteDatos,
  ClienteDetalle,
  ClienteResumen,
  Comprobante,
  ComprobanteConsultado,
  ConfiguracionFacturacion,
  DatosConsulta,
  EmisorPublico,
  Cobranzas,
  CobroPagado,
  CorreccionEntrada,
  CorreccionLote,
  Despachados,
  DetallesResumen,
  DeudaProveedor,
  DeudaProveedorDatos,
  DocumentoPedido,
  EntradaDatos,
  EntradaDetalle,
  EntradasRegistradas,
  EstadoSesion,
  EstadoPedido,
  ListadoComprobantes,
  Lote,
  LoteAlerta,
  MedioPago,
  Negocio,
  Numeracion,
  OpcionesDeLotes,
  Pagina,
  Pedido,
  PedidoResumen,
  PorComprar,
  ProductoDatos,
  ProductoDetalle,
  ProductoResumen,
  ProductoStockBajo,
  PropuestaFactura,
  EleccionFactura,
  Proveedor,
  ResultadoImportacion,
  ResultadoImportacionClientes,
  ResultadoMovimiento,
  ResumenCliente,
  ResumenProveedores,
  Resumen,
  TipoPeriodo,
  ProductoComprado,
  VentaDeProducto,
  MovimientoHistorial,
} from './tipos'

export const productos = {
  buscar: (buscar: string, opciones: { categoriaId?: number | null; pagina?: number; tamano?: number } = {}) =>
    api<Pagina<ProductoResumen>>('/api/productos', { params: { buscar, tamano: 30, ...opciones } }),
  obtener: (id: number) => api<ProductoDetalle>(`/api/productos/${id}`),
  crear: (datos: ProductoDatos) => api<ProductoDetalle>('/api/productos', { metodo: 'POST', cuerpo: datos }),
  actualizar: (id: number, datos: ProductoDatos) =>
    api<ProductoDetalle>(`/api/productos/${id}`, { metodo: 'PUT', cuerpo: datos }),
}

export const categorias = {
  listar: () => api<Categoria[]>('/api/categorias'),
  crear: (nombre: string) => api<Categoria>('/api/categorias', { metodo: 'POST', cuerpo: { nombre } }),
  renombrar: (id: number, nombre: string) =>
    api<Categoria>(`/api/categorias/${id}`, { metodo: 'PUT', cuerpo: { nombre } }),
  /** Solo si no tiene productos */
  eliminar: (id: number) => api<void>(`/api/categorias/${id}`, { metodo: 'DELETE' }),
}

/** Une todas las páginas de una lista. La API da como máximo 100 por página: hay que pedirlas con ese tamaño. */
async function todas<T>(cargar: (pagina: number) => Promise<Pagina<T>>): Promise<T[]> {
  const primera = await cargar(0)
  const resto = await Promise.all(Array.from({ length: Math.max(0, primera.totalPaginas - 1) }, (_, i) => cargar(i + 1)))
  return [primera, ...resto].flatMap((p) => p.contenido)
}

export const categoriasPrecio = {
  listar: () => api<CategoriaPrecio[]>('/api/categorias-precio'),
}

export const clientes = {
  /** Todos los que coinciden (sin texto, todos los clientes) */
  buscar: (buscar: string) =>
    todas((pagina) => api<Pagina<ClienteResumen>>('/api/clientes', { params: { buscar, pagina, tamano: 100 } })),
  obtener: (id: number) => api<ClienteDetalle>(`/api/clientes/${id}`),
  /** Productos que se le vendieron (pedidos despachados), primero lo comprado más recientemente */
  productos: (id: number, filtro: { buscar?: string; pagina?: number }) =>
    api<Pagina<ProductoComprado>>(`/api/clientes/${id}/productos`, { params: { ...filtro, tamano: 30 } }),
  /** Todas las veces que se le vendió un producto, de la más reciente a la más antigua */
  ventas: (id: number, productoId: number) =>
    api<VentaDeProducto[]>(`/api/clientes/${id}/productos/${productoId}/ventas`),
  crear: (datos: ClienteDatos) => api<ClienteDetalle>('/api/clientes', { metodo: 'POST', cuerpo: datos }),
  actualizar: (id: number, datos: ClienteDatos) =>
    api<ClienteDetalle>(`/api/clientes/${id}`, { metodo: 'PUT', cuerpo: datos }),
}

export type HojaPendiente = 'alistar' | 'cotizacion'

/** Direcciones de los documentos: en la PC, el PDF se abre directo en otra pestaña del navegador. */
export const rutas = {
  nota: (id: number, formato: 'pdf' | 'xlsx') => `/api/pedidos/${id}/nota.${formato}`,
  /** Hojas de un pedido pendiente: para alistar (por lote, sin precios) y la cotización para el cliente */
  hoja: (id: number, hoja: HojaPendiente) => `/api/pedidos/${id}/${hoja}.pdf`,
  catalogo: (formato: 'pdf' | 'xlsx', clienteId?: number) =>
    `/api/exportar/catalogo.${formato}${clienteId === undefined ? '' : `?clienteId=${clienteId}`}`,
  comprobante: (id: number) => `/api/facturacion/comprobantes/${id}/pdf`,
  /** Cómo saldría la factura o boleta con lo elegido, sin emitirla */
  vistaPrevia: (pedidoId: number, eleccion: EleccionFactura) => {
    const query = new URLSearchParams()
    for (const [clave, valor] of Object.entries(eleccion)) {
      if (valor !== null && valor !== '') {
        query.set(clave, valor)
      }
    }
    return `/api/facturacion/pedidos/${pedidoId}/vista-previa?${query.toString()}`
  },
}

export const movimientos = {
  /** Historial de un producto, de lo más reciente a lo más antiguo (con el pedido y cliente de cada salida) */
  historial: (productoId: number, pagina: number) =>
    api<Pagina<MovimientoHistorial>>('/api/movimientos', { params: { productoId, pagina, tamano: 20 } }),
  entrada: (datos: EntradaDatos) =>
    api<ResultadoMovimiento>('/api/movimientos/entrada', { metodo: 'POST', cuerpo: datos }),
  /**
   * Entradas registradas (sin la carga inicial desde Excel), las más recientes primero. Busca por producto o
   * N° de lote; sin fechas, en todo el historial.
   */
  entradas: (filtro: {
    buscar?: string
    desde?: string | null
    hasta?: string | null
    pagina?: number
    tamano?: number
  }) => api<EntradasRegistradas>('/api/movimientos/entradas', { params: { tamano: 50, ...filtro } }),
  entradaRegistrada: (id: number) => api<EntradaDetalle>(`/api/movimientos/entradas/${id}`),
  /** Corrige la compra: el stock, las compras del Resumen y el costo. La ganancia de lo ya vendido no cambia. */
  corregirEntrada: (id: number, datos: CorreccionEntrada) =>
    api<EntradaDetalle>(`/api/movimientos/entradas/${id}`, { metodo: 'PUT', cuerpo: datos }),
  eliminarEntrada: (id: number) => api<void>(`/api/movimientos/entradas/${id}`, { metodo: 'DELETE' }),
}

export const lotes = {
  /** Corrige número, vencimiento y cantidad. Devuelve el lote como quedó (el otro, si se unieron). */
  corregir: (id: number, datos: CorreccionLote) => api<Lote>(`/api/lotes/${id}`, { metodo: 'PUT', cuerpo: datos }),
  /** Da de baja un lote vencido: queda en 0 y en el historial como "Baja por vencido" */
  darDeBaja: (id: number) => api<ResultadoMovimiento>(`/api/lotes/${id}/baja`, { metodo: 'POST' }),
}

export interface ItemNuevo {
  productoId?: number
  descripcion?: string
  presentacion?: string
  marca?: string
  cantidad: number
  precio?: number | null
}

export interface ItemCambio {
  cantidad: number
  precio?: number | null
  precioAutomatico?: boolean
}

export const pedidos = {
  /** Todos los pedidos en ese estado: los pendientes en el orden de la fila; los demás, del más nuevo al más antiguo */
  listar: (estado: EstadoPedido) =>
    todas((pagina) => api<Pagina<PedidoResumen>>('/api/pedidos', { params: { estado, pagina, tamano: 100 } })),
  cuantosPendientes: async () =>
    (await api<Pagina<PedidoResumen>>('/api/pedidos', { params: { estado: 'BORRADOR', tamano: 1 } })).totalElementos,
  /** Despachados por fecha de despacho; sin fechas busca en todo el historial. Fechas en aaaa-mm-dd, inclusive */
  despachados: (filtro: { buscar?: string; desde?: string | null; hasta?: string | null; pagina?: number }) =>
    api<Despachados>('/api/pedidos/despachados', { params: { ...filtro, tamano: 50 } }),
  obtener: (id: number) => api<Pedido>(`/api/pedidos/${id}`),
  /** Precio que se propone para un producto: el especial que ya se le dio al cliente o costo + porcentaje */
  precioSugerido: (id: number, productoId: number) =>
    api<{ precio: number | null; especial: boolean }>(`/api/pedidos/${id}/precio-sugerido`, { params: { productoId } }),
  crear: (datos: {
    clienteId: number
    localId?: number
    porcentaje?: number | null
    guardarPorcentajeEnCliente?: boolean
    nota?: string | null
    documento?: DocumentoPedido
  }) => api<Pedido>('/api/pedidos', { metodo: 'POST', cuerpo: datos }),
  /** La nota (observaciones) siempre se envía: si va vacía, se borra */
  actualizar: (
    id: number,
    datos: { porcentaje?: number; guardarPorcentajeEnCliente?: boolean; nota: string | null; documento?: DocumentoPedido },
  ) => api<Pedido>(`/api/pedidos/${id}`, { metodo: 'PUT', cuerpo: datos }),
  agregarItem: (id: number, item: ItemNuevo) =>
    api<Pedido>(`/api/pedidos/${id}/items`, { metodo: 'POST', cuerpo: item }),
  cambiarItem: (id: number, itemId: number, cambio: ItemCambio) =>
    api<Pedido>(`/api/pedidos/${id}/items/${itemId}`, { metodo: 'PUT', cuerpo: cambio }),
  quitarItem: (id: number, itemId: number) =>
    api<Pedido>(`/api/pedidos/${id}/items/${itemId}`, { metodo: 'DELETE' }),
  /** Con entregarLoDisponible, si faltan unidades se entrega lo que hay y el resto pasa a un saldo */
  despachar: (id: number, entregarLoDisponible = false) =>
    api<Pedido>(`/api/pedidos/${id}/despachar`, { metodo: 'POST', cuerpo: { entregarLoDisponible } }),
  /** Un ítem escrito a mano pasa a ser un producto del inventario */
  vincularProducto: (id: number, itemId: number, productoId: number) =>
    api<Pedido>(`/api/pedidos/${id}/items/${itemId}/producto`, { metodo: 'PUT', cuerpo: { productoId } }),
  /** "Cambiar lotes" de un ítem pendiente: entre qué lotes elegir, elegirlos o volver a lo automático */
  opcionesDeLotes: (id: number, itemId: number) => api<OpcionesDeLotes>(`/api/pedidos/${id}/items/${itemId}/lotes`),
  elegirLotes: (id: number, itemId: number, lotes: { loteId: number; cantidad: number }[]) =>
    api<Pedido>(`/api/pedidos/${id}/items/${itemId}/lotes`, { metodo: 'PUT', cuerpo: { lotes } }),
  lotesAutomaticos: (id: number, itemId: number) =>
    api<Pedido>(`/api/pedidos/${id}/items/${itemId}/lotes`, { metodo: 'DELETE' }),
  anular: (id: number) => api<Pedido>(`/api/pedidos/${id}/anular`, { metodo: 'POST' }),
  /** Pasa un pedido pendiente al primer lugar de la fila: se queda primero con el stock que necesita */
  atenderPrimero: (id: number) => api<void>(`/api/pedidos/${id}/primero`, { metodo: 'POST' }),
  /** Baja un pedido pendiente un lugar en la fila: el que le seguía pasa antes y se queda primero con el stock */
  bajarUnLugar: (id: number) => api<void>(`/api/pedidos/${id}/bajar`, { metodo: 'POST' }),
  /** Une a su nota lo que ya hay de un saldo (lo que falta sigue en el saldo). Devuelve la nota */
  unirSaldo: (id: number) => api<Pedido>(`/api/pedidos/${id}/unir`, { metodo: 'POST' }),
  /** Cómo paga: null = sin anotar; 0 = contado; N = crédito a N días. Queda como el plazo habitual del cliente */
  definirPlazo: (id: number, plazoDias: number | null) =>
    api<Pedido>(`/api/pedidos/${id}/plazo`, { metodo: 'PUT', cuerpo: { plazoDias } }),
  registrarPago: (id: number, pago: { monto: number; medio: MedioPago; fecha?: string; nota?: string }) =>
    api<Pedido>(`/api/pedidos/${id}/pagos`, { metodo: 'POST', cuerpo: pago }),
  /**
   * Corregir un pedido despachado: nuevas cantidades (0 = quitar), precios, ítems nuevos y de qué lotes sale cada
   * ítem (reparto). El motivo es opcional.
   */
  corregir: (
    id: number,
    datos: {
      motivo?: string
      cambios: {
        itemId: number
        cantidad: number
        precio?: number
        /** A qué lotes vuelven las unidades devueltas (si salió de varios) */
        lotes?: { loteId: number; cantidad: number }[]
        /** De qué lotes salen todas las unidades del ítem; deben sumar la cantidad */
        reparto?: { loteId: number; cantidad: number }[]
      }[]
      nuevos: ItemNuevo[]
    },
  ) => api<Pedido>(`/api/pedidos/${id}/correcciones`, { metodo: 'POST', cuerpo: datos }),
  eliminarPago: (id: number, pagoId: number) =>
    api<Pedido>(`/api/pedidos/${id}/pagos/${pagoId}`, { metodo: 'DELETE' }),
  porComprar: () => api<PorComprar>('/api/pedidos/por-comprar'),
  /** Agrega un producto a mano a "Por comprar" (o cambia su cantidad y nota). Se quita solo al registrar su entrada */
  agregarAPorComprar: (productoId: number, datos: { cantidad: number | null; nota: string | null }) =>
    api<void>(`/api/pedidos/por-comprar/a-mano/${productoId}`, { metodo: 'PUT', cuerpo: datos }),
  /** Agrega un producto a "Por comprar" de un toque, sin cantidad; si ya estaba, no cambia nada */
  agregarAPorComprarDeUnToque: (productoId: number) =>
    api<void>(`/api/pedidos/por-comprar/a-mano/${productoId}`, { metodo: 'POST' }),
  /** Quita lo agregado a mano (lo que falta para pedidos sigue en la lista) */
  quitarDePorComprar: (productoId: number) =>
    api<void>(`/api/pedidos/por-comprar/a-mano/${productoId}`, { metodo: 'DELETE' }),
  nota: (id: number, formato: 'pdf' | 'xlsx') => descargar(rutas.nota(id, formato)),
  numeracion: () => api<Numeracion>('/api/pedidos/numeracion'),
  fijarNumeracion: (siguiente: number, serie?: string) =>
    api<Numeracion>('/api/pedidos/numeracion', { metodo: 'PUT', cuerpo: { siguiente, serie } }),
}

/** Archivos para descargar: inventario completo (interno) y catálogo para clientes. */
export const exportar = {
  inventario: () => descargar('/api/exportar/inventario.xlsx'),
  /** Con clienteId: lista de precios de ese cliente; sin él, catálogo sin precios */
  catalogo: (formato: 'pdf' | 'xlsx', clienteId?: number) => descargar(rutas.catalogo(formato, clienteId)),
}

/** Carga inicial desde las plantillas de Excel. Con soloValidar no se guarda nada. */
const subirExcel = (ruta: string, archivo: File, soloValidar: boolean) => {
  const formulario = new FormData()
  formulario.append('archivo', archivo)
  return { ruta, opciones: { metodo: 'POST' as const, formulario, params: { soloValidar } } }
}

export const importacion = {
  inventario: (archivo: File, soloValidar: boolean) => {
    const { ruta, opciones } = subirExcel('/api/importacion/inventario', archivo, soloValidar)
    return api<ResultadoImportacion>(ruta, opciones)
  },
  clientes: (archivo: File, soloValidar: boolean) => {
    const { ruta, opciones } = subirExcel('/api/importacion/clientes', archivo, soloValidar)
    return api<ResultadoImportacionClientes>(ruta, opciones)
  },
}

export const cobranzas = {
  obtener: () => api<Cobranzas>('/api/cobranzas'),
  /** Notas pagadas completas, primero las que se terminaron de pagar hace menos; busca por cliente, local o N° */
  pagados: (filtro: { buscar?: string; pagina?: number }) =>
    api<Pagina<CobroPagado>>('/api/cobranzas/pagados', { params: { ...filtro, tamano: 30 } }),
}

/** Días hacia adelante que cuenta "Por vencer". */
export const DIAS_POR_VENCER = 365

export const alertas = {
  stockBajo: () => api<ProductoStockBajo[]>('/api/alertas/stock-bajo'),
  porVencer: (dias = DIAS_POR_VENCER) => api<LoteAlerta[]>('/api/alertas/por-vencer', { params: { dias } }),
  vencidos: () => api<LoteAlerta[]>('/api/alertas/vencidos'),
}

/** Periodo del resumen: uno de los predefinidos, o un rango con sus fechas (aaaa-mm-dd). */
export interface ConsultaPeriodo {
  periodo: TipoPeriodo
  desde?: string
  hasta?: string
}

export const resumen = {
  obtener: (consulta: ConsultaPeriodo) => api<Resumen>('/api/resumen', { params: { ...consulta } }),
  detalles: (consulta: ConsultaPeriodo) => api<DetallesResumen>('/api/resumen/detalles', { params: { ...consulta } }),
  /** Lo que compró un cliente en lo que va del año, con su ganancia */
  cliente: (id: number) => api<ResumenCliente>(`/api/resumen/clientes/${id}`),
}

export const sesion = {
  estado: () => api<EstadoSesion>('/api/auth/estado'),
  entrar: (usuario: string, clave: string, recordar: boolean) =>
    api<EstadoSesion>('/api/auth/login', { metodo: 'POST', cuerpo: { usuario, clave, recordar } }),
  crearCuenta: (usuario: string, clave: string, codigo: string) =>
    api<void>('/api/auth/configurar', { metodo: 'POST', cuerpo: { usuario, clave, codigo } }),
  cambiarClave: (actual: string, nueva: string) =>
    api<void>('/api/auth/clave', { metodo: 'PUT', cuerpo: { actual, nueva } }),
  salir: () => api<void>('/api/auth/salir', { metodo: 'POST' }),
}

export const negocio = {
  obtener: () => api<Negocio>('/api/negocio'),
  guardar: (datos: Negocio) => api<Negocio>('/api/negocio', { metodo: 'PUT', cuerpo: datos }),
  /** El logo en PNG; null si no hay */
  logo: async () => {
    const imagen = await descargar('/api/negocio/logo')
    return imagen.size > 0 ? imagen : null
  },
  subirLogo: (archivo: File) => {
    const formulario = new FormData()
    formulario.append('archivo', archivo)
    return api<void>('/api/negocio/logo', { metodo: 'POST', formulario })
  },
  quitarLogo: () => api<void>('/api/negocio/logo', { metodo: 'DELETE' }),
}

export const proveedores = {
  listar: () => api<Proveedor[]>('/api/proveedores'),
  resumen: () => api<ResumenProveedores>('/api/proveedores/resumen'),
  /** Por pagar (primero la más antigua) o pagadas (primero la última que se terminó de pagar) */
  deudas: (pagadas: boolean, pagina = 0) =>
    api<Pagina<DeudaProveedor>>('/api/proveedores/deudas', { params: { pagadas, pagina, tamano: 50 } }),
  crear: (datos: DeudaProveedorDatos) =>
    api<DeudaProveedor>('/api/proveedores/deudas', { metodo: 'POST', cuerpo: datos }),
  corregir: (id: number, datos: DeudaProveedorDatos) =>
    api<DeudaProveedor>(`/api/proveedores/deudas/${id}`, { metodo: 'PUT', cuerpo: datos }),
  /** Solo si no tiene pagos */
  eliminar: (id: number) => api<void>(`/api/proveedores/deudas/${id}`, { metodo: 'DELETE' }),
  registrarPago: (id: number, pago: { monto: number; medio: MedioPago; fecha?: string; nota?: string }) =>
    api<DeudaProveedor>(`/api/proveedores/deudas/${id}/pagos`, { metodo: 'POST', cuerpo: pago }),
  eliminarPago: (id: number, pagoId: number) =>
    api<DeudaProveedor>(`/api/proveedores/deudas/${id}/pagos/${pagoId}`, { metodo: 'DELETE' }),
}

export interface DatosFacturacion {
  ruc: string
  razonSocial: string
  descripcion: string | null
  correo: string | null
  serieFactura: string
  serieBoleta: string
  serieNotaFactura: string
  serieNotaBoleta: string
}

export interface DatosCuenta {
  banco: string
  numero: string
  cci: string | null
}

/** Facturas y boletas electrónicas, enviadas directo a SUNAT */
export const facturacion = {
  obtener: () => api<ConfiguracionFacturacion>('/api/facturacion'),
  guardar: (datos: DatosFacturacion) =>
    api<ConfiguracionFacturacion>('/api/facturacion', { metodo: 'PUT', cuerpo: datos }),
  agregarCuenta: (datos: DatosCuenta) =>
    api<ConfiguracionFacturacion>('/api/facturacion/cuentas', { metodo: 'POST', cuerpo: datos }),
  cambiarCuenta: (id: number, datos: DatosCuenta) =>
    api<ConfiguracionFacturacion>(`/api/facturacion/cuentas/${id}`, { metodo: 'PUT', cuerpo: datos }),
  quitarCuenta: (id: number) =>
    api<ConfiguracionFacturacion>(`/api/facturacion/cuentas/${id}`, { metodo: 'DELETE' }),
  /** El logo del banco en PNG; null si no tiene */
  logoCuenta: async (id: number) => {
    const imagen = await descargar(`/api/facturacion/cuentas/${id}/logo`)
    return imagen.size > 0 ? imagen : null
  },
  subirLogoCuenta: (id: number, archivo: File) => {
    const formulario = new FormData()
    formulario.append('archivo', archivo)
    return api<ConfiguracionFacturacion>(`/api/facturacion/cuentas/${id}/logo`, { metodo: 'POST', formulario })
  },
  quitarLogoCuenta: (id: number) =>
    api<ConfiguracionFacturacion>(`/api/facturacion/cuentas/${id}/logo`, { metodo: 'DELETE' }),
  /** Cómo saldría la factura o boleta del pedido */
  propuesta: (pedidoId: number) => api<PropuestaFactura>(`/api/facturacion/pedidos/${pedidoId}`),
  /** Emite y envía a SUNAT. El total es el que se revisó: si el pedido cambió, no se emite */
  emitir: (pedidoId: number, datos: EleccionFactura & { total: number }) =>
    api<Comprobante>(`/api/facturacion/pedidos/${pedidoId}`, { metodo: 'POST', cuerpo: datos }),
  /** Vuelve a enviar uno que SUNAT aún no respondió */
  enviar: (id: number) => api<Comprobante>(`/api/facturacion/comprobantes/${id}/enviar`, { metodo: 'POST' }),
  /** Emite y envía la nota de crédito que la anula por el total */
  anular: (id: number, motivo: string) =>
    api<Comprobante>(`/api/facturacion/comprobantes/${id}/anular`, { metodo: 'POST', cuerpo: { motivo } }),
  /** Lo emitido entre dos fechas, lo último primero; busca por cliente, RUC/DNI o número */
  listar: (filtro: { desde: string; hasta: string; buscar?: string; pagina?: number }) =>
    api<ListadoComprobantes>('/api/facturacion/comprobantes', { params: { ...filtro, tamano: 50 } }),
  /** Un .zip con el registro de ventas en Excel y el PDF, XML y constancia de SUNAT de cada uno */
  descargar: (desde: string, hasta: string) =>
    descargar(`/api/facturacion/comprobantes/descarga?${new URLSearchParams({ desde, hasta }).toString()}`),
}

/** La página pública donde el cliente ve y descarga su comprobante, sin cuenta */
export const consulta = {
  emisor: () => api<EmisorPublico>('/api/consulta'),
  buscar: (datos: DatosConsulta) =>
    api<ComprobanteConsultado>('/api/consulta/comprobante', { params: { ...datos } }),
  /** Direcciones para descargar: llevan los mismos 4 datos */
  pdf: (datos: DatosConsulta) => construirUrl('/api/consulta/comprobante/pdf', { ...datos }),
  xml: (datos: DatosConsulta) => construirUrl('/api/consulta/comprobante/xml', { ...datos }),
}

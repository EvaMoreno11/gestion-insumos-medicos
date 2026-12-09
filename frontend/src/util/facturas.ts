import type { ConsultaPeriodo } from '../api/recursos'
import type { Comprobante, EstadoComprobante, Pedido, TipoComprobante } from '../api/tipos'
import { diaLocal, mesLargo, rangoFechas } from './formato'

export const ESTADOS: Record<EstadoComprobante, { texto: string; color: 'verde' | 'ambar' | 'rojo' }> = {
  ACEPTADO: { texto: 'Aceptada', color: 'verde' },
  POR_ENVIAR: { texto: 'Por enviar', color: 'ambar' },
  RECHAZADO: { texto: 'Rechazada', color: 'rojo' },
}

export const NOMBRES: Record<TipoComprobante, string> = {
  FACTURA: 'Factura',
  BOLETA: 'Boleta',
  NOTA_CREDITO: 'Nota de crédito',
}

/**
 * La factura o boleta del pedido que sigue valiendo (o esperando a SUNAT): con ella el pedido ya no se cambia. Si
 * SUNAT rechazó la factura o aceptó la nota de crédito que la anula, ya no vale.
 */
export function facturaVigente(pedido: Pedido): Comprobante | null {
  const datos = pedido.facturacion
  const comprobante = datos?.comprobante ?? null
  if (!comprobante || comprobante.estado === 'RECHAZADO' || datos?.notaCredito?.estado === 'ACEPTADO') {
    return null
  }
  return comprobante
}

/**
 * Qué pasa al tocar Corregir: sin factura vigente, se corrige; con una aceptada, primero se anula con una nota de
 * crédito; si SUNAT aún no acepta la factura o la nota de crédito, hay que esperar.
 */
export type AlCorregir =
  | { accion: 'corregir' }
  | { accion: 'anular'; factura: Comprobante }
  | { accion: 'esperar'; mensaje: string }

export function alCorregir(pedido: Pedido): AlCorregir {
  const factura = facturaVigente(pedido)
  if (!factura) {
    return { accion: 'corregir' }
  }
  const nombre = NOMBRES[factura.tipo].toLowerCase()
  const nota = pedido.facturacion?.notaCredito
  if (factura.estado === 'POR_ENVIAR') {
    return {
      accion: 'esperar',
      mensaje: `SUNAT todavía no acepta la ${nombre} ${factura.numero}: envíala y después anúlala para corregir la nota.`,
    }
  }
  if (nota?.estado === 'POR_ENVIAR') {
    return {
      accion: 'esperar',
      mensaje: `La ${nombre} ${factura.numero} se está anulando con la nota de crédito ${nota.numero}: cuando SUNAT la acepte, la nota se podrá corregir.`,
    }
  }
  return { accion: 'anular', factura }
}

/** Si la nota de crédito recién emitida no quedó aceptada, por qué la factura sigue valiendo. */
export function notaNoAceptada(nota: Comprobante): string | null {
  if (nota.estado === 'POR_ENVIAR') {
    return `SUNAT todavía no responde la nota de crédito ${nota.numero}. La app la volverá a enviar sola: cuando la acepte, la nota se podrá corregir.`
  }
  if (nota.estado === 'RECHAZADO') {
    return `SUNAT rechazó la nota de crédito ${nota.numero}${nota.mensaje ? `: ${nota.mensaje}` : ''}. La factura sigue valiendo.`
  }
  return null
}

/** Las fechas de "Este mes", "Mes pasado" o las elegidas (hoy = aaaa-mm-dd). */
export function fechasDelPeriodo(consulta: ConsultaPeriodo, hoy: string): { desde: string; hasta: string } {
  if (consulta.periodo === 'RANGO' && consulta.desde && consulta.hasta) {
    return { desde: consulta.desde, hasta: consulta.hasta }
  }
  const [anio, mes] = hoy.split('-').map(Number)
  if (consulta.periodo === 'MES_ANTERIOR') {
    return { desde: diaLocal(new Date(anio, mes - 2, 1)), hasta: diaLocal(new Date(anio, mes - 1, 0)) }
  }
  if (consulta.periodo === 'ANIO') {
    return { desde: `${anio}-01-01`, hasta: hoy }
  }
  return { desde: diaLocal(new Date(anio, mes - 1, 1)), hasta: diaLocal(new Date(anio, mes, 0)) }
}

/** El mes, si las fechas son un mes completo ("2026-12"); si no, null. */
function mesCompleto(desde: string, hasta: string): string | null {
  const [anio, mes] = desde.split('-').map(Number)
  return desde.endsWith('-01') && hasta === diaLocal(new Date(anio, mes, 0)) ? desde.slice(0, 7) : null
}

/** "diciembre 2026", o "1 dic – 9 dic 2026" si no es un mes completo. */
export function nombreDelPeriodo(desde: string, hasta: string): string {
  const mes = mesCompleto(desde, hasta)
  return mes ? mesLargo(mes) : rangoFechas(desde, hasta)
}

/** "facturas-diciembre-2026.zip", o "facturas-2026-12-01-al-2026-12-09.zip" si no es un mes completo. */
export function nombreDelZip(desde: string, hasta: string): string {
  const mes = mesCompleto(desde, hasta)
  return `facturas-${mes ? mesLargo(mes).replace(' ', '-') : `${desde}-al-${hasta}`}.zip`
}

import type { Comprobante, Pedido } from '../api/tipos'

/** La factura o boleta del pedido que sigue valiendo (o esperando a SUNAT): con ella el pedido ya no se cambia. */
export function facturaVigente(pedido: Pedido): Comprobante | null {
  const comprobante = pedido.facturacion?.comprobante ?? null
  return comprobante && comprobante.estado !== 'RECHAZADO' ? comprobante : null
}

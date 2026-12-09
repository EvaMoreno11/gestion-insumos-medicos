import { describe, expect, it } from 'vitest'
import type { Comprobante, EstadoComprobante, Pedido } from '../api/tipos'
import { facturaVigente } from './facturas'

const comprobante = (estado: EstadoComprobante): Comprobante => ({
  id: 1,
  tipo: 'FACTURA',
  numero: 'F002-000001',
  emitidoEn: '2026-06-15T17:00:00Z',
  total: 118,
  estado,
  mensaje: null,
})

const pedido = (facturacion: Pedido['facturacion']) => ({ facturacion }) as Pedido

describe('facturaVigente', () => {
  it('una aceptada o por enviar sigue valiendo: el pedido ya no se corrige', () => {
    expect(facturaVigente(pedido({ ambiente: 'PRUEBAS', comprobante: comprobante('ACEPTADO') }))?.numero).toBe(
      'F002-000001',
    )
    expect(facturaVigente(pedido({ ambiente: 'PRODUCCION', comprobante: comprobante('POR_ENVIAR') }))).not.toBeNull()
  })

  it('una rechazada, sin facturar o con la facturación apagada, no', () => {
    expect(facturaVigente(pedido({ ambiente: 'PRODUCCION', comprobante: comprobante('RECHAZADO') }))).toBeNull()
    expect(facturaVigente(pedido({ ambiente: 'PRODUCCION', comprobante: null }))).toBeNull()
    expect(facturaVigente(pedido(null))).toBeNull()
  })
})

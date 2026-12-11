import { describe, expect, it } from 'vitest'
import type { Comprobante, ComprobanteConsultado, EstadoComprobante, Pedido } from '../api/tipos'
import {
  alCorregir,
  avisoCertificado,
  estadoConsultado,
  referenciaConsultada,
  facturaVigente,
  fechasDelPeriodo,
  nombreDelPeriodo,
  nombreDelZip,
  notaNoAceptada,
  separarNumero,
} from './facturas'

const comprobante = (estado: EstadoComprobante): Comprobante => ({
  id: 1,
  tipo: 'FACTURA',
  numero: 'F002-000001',
  emitidoEn: '2026-06-15T17:00:00Z',
  total: 118,
  estado,
  mensaje: null,
  motivo: null,
})

const notaCredito = (estado: EstadoComprobante, mensaje: string | null = null): Comprobante => ({
  ...comprobante(estado),
  id: 2,
  tipo: 'NOTA_CREDITO',
  numero: 'FC02-000001',
  mensaje,
  motivo: 'El cliente devolvió el pedido',
})

const pedido = (facturacion: Pedido['facturacion']) => ({ facturacion }) as Pedido
const facturado = (factura: Comprobante | null, nota: Comprobante | null = null) =>
  pedido({ ambiente: 'PRODUCCION', comprobante: factura, notaCredito: nota })

describe('facturaVigente', () => {
  it('una aceptada o por enviar sigue valiendo: el pedido ya no se corrige', () => {
    expect(
      facturaVigente(pedido({ ambiente: 'PRUEBAS', comprobante: comprobante('ACEPTADO'), notaCredito: null }))?.numero,
    ).toBe('F002-000001')
    expect(facturaVigente(facturado(comprobante('POR_ENVIAR')))).not.toBeNull()
  })

  it('mientras SUNAT no acepte la nota de crédito, la factura sigue valiendo', () => {
    expect(facturaVigente(facturado(comprobante('ACEPTADO'), notaCredito('POR_ENVIAR')))).not.toBeNull()
    expect(facturaVigente(facturado(comprobante('ACEPTADO'), notaCredito('RECHAZADO')))).not.toBeNull()
  })

  it('una rechazada, anulada, sin facturar o con la facturación apagada, no', () => {
    expect(facturaVigente(facturado(comprobante('RECHAZADO')))).toBeNull()
    expect(facturaVigente(facturado(comprobante('ACEPTADO'), notaCredito('ACEPTADO')))).toBeNull()
    expect(facturaVigente(facturado(null))).toBeNull()
    expect(facturaVigente(pedido(null))).toBeNull()
  })
})

describe('alCorregir', () => {
  it('sin factura vigente se corrige; con una aceptada, primero se anula', () => {
    expect(alCorregir(facturado(null))).toEqual({ accion: 'corregir' })
    expect(alCorregir(facturado(comprobante('ACEPTADO'), notaCredito('ACEPTADO')))).toEqual({ accion: 'corregir' })
    expect(alCorregir(facturado(comprobante('ACEPTADO')))).toMatchObject({ accion: 'anular', factura: { id: 1 } })
    // Si SUNAT rechazó la nota de crédito, se puede emitir otra
    expect(alCorregir(facturado(comprobante('ACEPTADO'), notaCredito('RECHAZADO')))).toMatchObject({ accion: 'anular' })
  })

  it('si SUNAT aún no acepta la factura o la nota de crédito, hay que esperar', () => {
    expect(alCorregir(facturado(comprobante('POR_ENVIAR')))).toEqual({
      accion: 'esperar',
      mensaje: 'SUNAT todavía no acepta la factura F002-000001: envíala y después anúlala para corregir la nota.',
    })
    const esperando = alCorregir(facturado(comprobante('ACEPTADO'), notaCredito('POR_ENVIAR')))
    expect(esperando.accion).toBe('esperar')
    expect(esperando.accion === 'esperar' && esperando.mensaje).toContain(
      'se está anulando con la nota de crédito FC02-000001',
    )
  })
})

describe('notaNoAceptada', () => {
  it('dice por qué la factura sigue valiendo', () => {
    expect(notaNoAceptada(notaCredito('ACEPTADO'))).toBeNull()
    expect(notaNoAceptada(notaCredito('POR_ENVIAR'))).toContain('La app la volverá a enviar sola')
    expect(notaNoAceptada(notaCredito('RECHAZADO', 'SUNAT: El documento fue alterado (2335)'))).toBe(
      'SUNAT rechazó la nota de crédito FC02-000001: SUNAT: El documento fue alterado (2335). La factura sigue valiendo.',
    )
  })
})

describe('periodo de la lista de facturas', () => {
  it('este mes, el mes pasado (también en enero) o las fechas elegidas', () => {
    expect(fechasDelPeriodo({ periodo: 'MES' }, '2026-12-09')).toEqual({ desde: '2026-12-01', hasta: '2026-12-31' })
    expect(fechasDelPeriodo({ periodo: 'MES_ANTERIOR' }, '2026-12-09')).toEqual({
      desde: '2026-11-01',
      hasta: '2026-11-30',
    })
    expect(fechasDelPeriodo({ periodo: 'MES_ANTERIOR' }, '2027-01-05')).toEqual({
      desde: '2026-12-01',
      hasta: '2026-12-31',
    })
    expect(fechasDelPeriodo({ periodo: 'RANGO', desde: '2026-12-01', hasta: '2026-12-09' }, '2026-12-09')).toEqual({
      desde: '2026-12-01',
      hasta: '2026-12-09',
    })
  })

  it('el nombre y el archivo dicen el mes si es completo; si no, las fechas', () => {
    expect(nombreDelPeriodo('2026-12-01', '2026-12-31')).toBe('diciembre 2026')
    expect(nombreDelPeriodo('2026-02-01', '2026-02-28')).toBe('febrero 2026')
    expect(nombreDelPeriodo('2026-12-01', '2026-12-09')).toBe('1 dic – 9 dic 2026')
    expect(nombreDelZip('2026-12-01', '2026-12-31')).toBe('facturas-diciembre-2026.zip')
    expect(nombreDelZip('2026-12-01', '2026-12-09')).toBe('facturas-2026-12-01-al-2026-12-09.zip')
  })
})

describe('avisoCertificado', () => {
  const vence = (fecha: string | null, problema: string | null = null) => ({ vence: fecha, problema })

  it('dice hasta cuándo vale', () => {
    expect(avisoCertificado(vence('2029-12-01'), '2026-12-09')).toEqual({
      tipo: 'normal',
      texto: 'Certificado digital: vale hasta el 01/12/2029',
    })
  })

  it('avisa un mes antes de que venza', () => {
    expect(avisoCertificado(vence('2027-01-09'), '2026-12-09').tipo).toBe('normal')
    expect(avisoCertificado(vence('2027-01-08'), '2026-12-09')).toEqual({
      tipo: 'alerta',
      texto: 'El certificado digital vence el 08/01/2027 (en 30 días): pide uno nuevo en SOL para seguir facturando.',
    })
    expect(avisoCertificado(vence('2026-12-10'), '2026-12-09').texto).toContain('(mañana)')
    expect(avisoCertificado(vence('2026-12-09'), '2026-12-09').texto).toContain('(hoy)')
  })

  it('avisa si ya venció o no se pudo abrir', () => {
    expect(avisoCertificado(vence('2026-12-08'), '2026-12-09')).toEqual({
      tipo: 'error',
      texto: 'El certificado digital venció el 08/12/2026: pide uno nuevo en SOL para volver a facturar.',
    })
    expect(avisoCertificado(vence(null, 'Falta el certificado digital'), '2026-12-09')).toEqual({
      tipo: 'error',
      texto: 'Falta el certificado digital',
    })
  })
})

describe('consulta pública', () => {
  const consultado = (cambios: Partial<ComprobanteConsultado> = {}): ComprobanteConsultado => ({
    tipo: 'FACTURA',
    numero: 'F002-000123',
    ambiente: 'PRODUCCION',
    fecha: '2026-12-08',
    documento: '20123456786',
    cliente: 'BOTICA EL EJEMPLO S.A.C.',
    total: 398,
    estado: 'ACEPTADO',
    anuladoCon: null,
    anuladoEl: null,
    modifica: null,
    ...cambios,
  })

  it('dice si está aceptada, anulada o enviándose', () => {
    expect(estadoConsultado(consultado()).texto).toBe('Aceptada por SUNAT')
    expect(estadoConsultado(consultado({ anuladoCon: 'FC02-000004' })).texto).toBe('Anulada')
    expect(estadoConsultado(consultado({ estado: 'POR_ENVIAR' })).texto).toBe('Enviándose a SUNAT')
  })

  it('dice con qué se anuló o qué anula', () => {
    expect(referenciaConsultada(consultado())).toBeNull()
    expect(referenciaConsultada(consultado({ anuladoCon: 'FC02-000004', anuladoEl: '2026-12-09' }))).toBe(
      'Anulada con la nota de crédito FC02-000004 del 09/12/2026',
    )
    expect(referenciaConsultada(consultado({ tipo: 'NOTA_CREDITO', modifica: 'F002-000123' }))).toBe(
      'Anula la factura F002-000123',
    )
    expect(referenciaConsultada(consultado({ tipo: 'NOTA_CREDITO', modifica: 'B002-000045' }))).toBe(
      'Anula la boleta B002-000045',
    )
  })
})

describe('separarNumero', () => {
  it('separa el número completo, como sale en el PDF, en serie y número sin los ceros', () => {
    expect(separarNumero('F002-000123')).toEqual({ serie: 'F002', numero: '123' })
    expect(separarNumero(' fc02 - 000007 ')).toEqual({ serie: 'FC02', numero: '7' })
    expect(separarNumero('B002 45')).toEqual({ serie: 'B002', numero: '45' })
  })

  it('no separa mientras se escribe la serie ni lo que no es un comprobante', () => {
    expect(separarNumero('F0021')).toBeNull()
    expect(separarNumero('F002')).toBeNull()
    expect(separarNumero('123')).toBeNull()
    expect(separarNumero('E001-000001')).toBeNull()
  })
})

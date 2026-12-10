import { describe, expect, it } from 'vitest'
import { nombreEnLista } from './clientes'

describe('nombreEnLista', () => {
  it('con un solo local con nombre va por la botica, y debajo la razón social', () => {
    const cliente = { nombre: 'INVERSIONES SALUD NORTE S.A.C.', botica: 'Botica San Martín', locales: 1 }
    expect(nombreEnLista(cliente)).toEqual({ nombre: 'Botica San Martín', detalle: 'INVERSIONES SALUD NORTE S.A.C.' })
  })

  it('con varios locales va por la razón social, y debajo cuántos locales tiene', () => {
    expect(nombreEnLista({ nombre: 'CADENA FARMA DEL SUR S.A.C.', botica: null, locales: 3 })).toEqual({
      nombre: 'CADENA FARMA DEL SUR S.A.C.',
      detalle: '3 locales',
    })
  })

  it('con un local sin nombre va solo por su nombre', () => {
    expect(nombreEnLista({ nombre: 'Distribuidora Los Andes', botica: null, locales: 1 })).toEqual({
      nombre: 'Distribuidora Los Andes',
      detalle: null,
    })
  })
})

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

/** Un navegador de mentira: lo guardado en el dispositivo, el modo del sistema, la clase de <html> y la barra. */
function navegador(sistemaOscuro: boolean) {
  const guardado = new Map<string, string>()
  const clases = new Set<string>()
  const barra = { content: '#ffffff', setAttribute: (_: string, v: string) => (barra.content = v) }
  const alCambiar: (() => void)[] = []
  const sistema = { matches: sistemaOscuro, addEventListener: (_: string, f: () => void) => alCambiar.push(f) }
  vi.stubGlobal('window', {
    matchMedia: () => sistema,
    localStorage: { getItem: (c: string) => guardado.get(c) ?? null, setItem: (c: string, v: string) => guardado.set(c, v) },
  })
  vi.stubGlobal('document', {
    documentElement: { classList: { toggle: (c: string, si: boolean) => (si ? clases.add(c) : clases.delete(c)) } },
    querySelector: () => barra,
  })
  return {
    guardado,
    oscuro: () => clases.has('oscuro'),
    barra: () => barra.content,
    cambiarSistema(oscuro: boolean) {
      sistema.matches = oscuro
      alCambiar.forEach((f) => f())
    },
  }
}

/** Cada prueba abre la app de nuevo (el módulo guarda el modo actual) */
async function abrirApp() {
  vi.resetModules()
  const tema = await import('./tema')
  tema.iniciarTema()
  return tema
}

describe('modo oscuro', () => {
  beforeEach(() => vi.resetModules())
  afterEach(() => vi.unstubAllGlobals())

  it('si no se eligió nada, sigue al celular o la PC, también cuando cambia', async () => {
    const n = navegador(true)
    const tema = await abrirApp()
    expect(n.oscuro()).toBe(true)
    expect(tema.temaActual()).toBe('oscuro')
    expect(n.barra()).toBe('#1e293b')

    n.cambiarSistema(false)
    expect(n.oscuro()).toBe(false)
    expect(n.barra()).toBe('#ffffff')
  })

  it('la luna o el sol cambia el modo, se recuerda y ya no sigue al sistema', async () => {
    const n = navegador(false)
    const tema = await abrirApp()
    expect(n.oscuro()).toBe(false)

    const avisos = vi.fn()
    const dejar = tema.suscribirTema(avisos)
    tema.alternarTema()
    expect(n.oscuro()).toBe(true)
    expect(n.guardado.get(tema.CLAVE_TEMA)).toBe('oscuro')
    expect(avisos).toHaveBeenCalledTimes(1)
    dejar()

    n.cambiarSistema(true)
    n.cambiarSistema(false)
    expect(n.oscuro()).toBe(true)

    tema.alternarTema()
    expect(n.oscuro()).toBe(false)
    expect(n.guardado.get(tema.CLAVE_TEMA)).toBe('claro')
    expect(avisos).toHaveBeenCalledTimes(1)
  })

  it('al volver a abrir la app queda lo elegido, aunque el sistema diga otra cosa', async () => {
    const n = navegador(true)
    n.guardado.set('tema', 'claro')
    await abrirApp()
    expect(n.oscuro()).toBe(false)
  })
})

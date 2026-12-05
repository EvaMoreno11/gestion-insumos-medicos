import { guardarPreferencia, leerPreferencia } from './util/preferencias'

/**
 * Modo claro u oscuro. Al principio sigue lo que tenga el celular o la PC (y cambia con él); cuando se toca la luna o
 * el sol del inicio, se recuerda en este dispositivo. index.html pone la clase antes de dibujar la pantalla, para que
 * al abrir la app en modo oscuro no se vea un destello blanco (allí está la misma regla).
 */
export type Tema = 'claro' | 'oscuro'

export const CLAVE_TEMA = 'tema'

/** Color de la barra del navegador o del celular: el mismo de la barra de arriba de la app */
const COLOR_BARRA: Record<Tema, string> = { claro: '#ffffff', oscuro: '#1e293b' }

const oyentes = new Set<() => void>()
let actual: Tema = 'claro'

function sistema(): MediaQueryList | undefined {
  return window.matchMedia?.('(prefers-color-scheme: dark)')
}

function guardado(): Tema | null {
  const valor = leerPreferencia(CLAVE_TEMA)
  return valor === 'claro' || valor === 'oscuro' ? valor : null
}

function delSistema(): Tema {
  return sistema()?.matches ? 'oscuro' : 'claro'
}

function aplicar(tema: Tema) {
  actual = tema
  document.documentElement.classList.toggle('oscuro', tema === 'oscuro')
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', COLOR_BARRA[tema])
  oyentes.forEach((avisar) => avisar())
}

/** Al abrir la app: lo guardado o, si no se eligió nada, lo del sistema (y lo sigue si cambia, p. ej. de noche). */
export function iniciarTema() {
  aplicar(guardado() ?? delSistema())
  sistema()?.addEventListener('change', () => {
    if (guardado() === null) aplicar(delSistema())
  })
}

export function temaActual(): Tema {
  return actual
}

/** La luna o el sol: pasa al otro modo y lo recuerda en este dispositivo. */
export function alternarTema() {
  const nuevo: Tema = actual === 'oscuro' ? 'claro' : 'oscuro'
  guardarPreferencia(CLAVE_TEMA, nuevo)
  aplicar(nuevo)
}

export function suscribirTema(avisar: () => void): () => void {
  oyentes.add(avisar)
  return () => oyentes.delete(avisar)
}

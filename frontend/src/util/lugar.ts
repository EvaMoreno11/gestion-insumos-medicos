/**
 * Volver al mismo lugar: al regresar de un detalle (con ‹, el botón del navegador o deslizando en el iPhone), la
 * pantalla anterior queda donde estaba. Para cada pantalla visitada (la "key" que React Router le da en el historial)
 * se recuerda hasta dónde se había bajado y lo que estaba desplegado ("Ver más", "Ver todos"…).
 *
 * Vive en la memoria; al recargar la página pasa por sessionStorage, para no perder el lugar.
 */

const ALMACEN = 'lugar'
/** Lo más que se espera a que la lista termine de cargar para volver al lugar */
const ESPERA_MAXIMA = 15_000

const lugares = new Map<string, number>()
const estados = new Map<string, unknown>()

let pantalla: { key: string; ruta: string } | null = null
/** Termina la vuelta en curso; null si no se está volviendo a ningún lugar */
let terminar: (() => void) | null = null

/** Una vez, al abrir la app. */
export function iniciarLugares() {
  // El navegador lo intenta antes de que cargue la lista y se queda corto: lo hace la app
  window.history.scrollRestoration = 'manual'
  recuperar()
  window.addEventListener('pagehide', guardar)
  window.addEventListener(
    'scroll',
    () => {
      if (pantalla && !terminar) {
        lugares.set(pantalla.key, Math.max(0, window.scrollY))
      }
    },
    { passive: true },
  )
}

/**
 * Cada vez que cambia la dirección. Al retroceder (POP) vuelve al lugar guardado; una pantalla nueva empieza arriba.
 * Cambiar solo los filtros de la misma pantalla (REPLACE) no la mueve.
 */
export function cambioDePantalla(key: string, ruta: string, tipo: 'POP' | 'PUSH' | 'REPLACE') {
  const antes = pantalla
  if (antes?.key === key) {
    return
  }
  pantalla = { key, ruta }
  if (tipo === 'REPLACE' && antes?.ruta === ruta) {
    lugares.set(key, lugares.get(antes.key) ?? 0)
    copiarEstados(antes.key, key)
    return
  }
  terminar?.()
  if (tipo === 'POP') {
    volverA(lugares.get(key) ?? 0)
  } else {
    lugares.set(key, 0)
    window.scrollTo(0, 0)
  }
}

/**
 * ¿Hay una pantalla de la app a la cual retroceder? React Router numera cada una en el historial (idx); la primera que
 * se abrió en esta visita es la 0. No sirve mirar si la key es "default": cambia al guardar la búsqueda en la dirección.
 */
export function hayPantallaAnterior(): boolean {
  return ((window.history.state as { idx?: number } | null)?.idx ?? 0) > 0
}

/** ¿Se está volviendo a una pantalla en la que ya se había bajado? (entonces no se enfoca el buscador de arriba) */
export function tieneLugar(key: string): boolean {
  return (lugares.get(key) ?? 0) > 0
}

/**
 * Baja hasta el lugar guardado, y lo repite cada vez que la pantalla crece (las listas llegan después), hasta que la
 * persona mueve la pantalla o toca algo, o pasa la espera máxima.
 */
function volverA(destino: number) {
  const bajar = () => window.scrollTo(0, destino)
  bajar()
  if (destino === 0) {
    return
  }
  const observador = new ResizeObserver(bajar)
  observador.observe(document.body)
  const conMouse = (e: PointerEvent) => e.pointerType === 'mouse' && terminar?.()
  const alMover = () => terminar?.()
  const temporizador = setTimeout(alMover, ESPERA_MAXIMA)
  terminar = () => {
    terminar = null
    observador.disconnect()
    clearTimeout(temporizador)
    window.removeEventListener('wheel', alMover)
    window.removeEventListener('touchmove', alMover)
    window.removeEventListener('keydown', alMover)
    window.removeEventListener('click', alMover)
    window.removeEventListener('pointerdown', conMouse)
  }
  window.addEventListener('wheel', alMover, { passive: true })
  window.addEventListener('touchmove', alMover, { passive: true })
  window.addEventListener('keydown', alMover)
  window.addEventListener('click', alMover)
  window.addEventListener('pointerdown', conMouse) // arrastrar la barra de desplazamiento
}

// ---------------------------------------------------------------- lo que estaba desplegado

export function leerEstado<T>(key: string, nombre: string): T | undefined {
  return estados.get(`${key}|${nombre}`) as T | undefined
}

export function guardarEstado(key: string, nombre: string, valor: unknown) {
  estados.set(`${key}|${nombre}`, valor)
}

/** Al cambiar los filtros la pantalla tiene otra key: lo que aún no se volvió a mostrar (la lista carga después) pasa a ella. */
function copiarEstados(desde: string, hacia: string) {
  for (const [clave, valor] of [...estados]) {
    if (clave.startsWith(`${desde}|`)) {
      const nueva = hacia + clave.slice(desde.length)
      if (!estados.has(nueva)) {
        estados.set(nueva, valor)
      }
    }
  }
}

// ---------------------------------------------------------------- al recargar la página

function guardar() {
  try {
    window.sessionStorage.setItem(ALMACEN, JSON.stringify({ lugares: [...lugares], estados: [...estados] }))
  } catch {
    // sin almacenamiento: al recargar se empieza arriba
  }
}

function recuperar() {
  try {
    const [visita] = performance.getEntriesByType('navigation') as PerformanceNavigationTiming[]
    const texto = window.sessionStorage.getItem(ALMACEN)
    // Solo al recargar o volver: si se abre la app de nuevo, cada pantalla empieza arriba
    if (texto === null || (visita?.type !== 'reload' && visita?.type !== 'back_forward')) {
      return
    }
    const datos = JSON.parse(texto) as { lugares: [string, number][]; estados: [string, unknown][] }
    datos.lugares.forEach(([key, y]) => lugares.set(key, y))
    datos.estados.forEach(([clave, valor]) => estados.set(clave, valor))
  } catch {
    // dañado o sin permiso: se empieza de cero
  }
}

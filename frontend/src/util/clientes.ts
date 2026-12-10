import type { ClienteConBotica } from '../api/tipos'

/**
 * Cómo se ve un cliente en las listas del inicio: por su botica, si tiene un solo local con nombre (y debajo su
 * nombre o razón social); si no, por su nombre, y debajo cuántos locales tiene si son varios.
 */
export function nombreEnLista(cliente: ClienteConBotica): { nombre: string; detalle: string | null } {
  if (cliente.botica) {
    return { nombre: cliente.botica, detalle: cliente.nombre }
  }
  return { nombre: cliente.nombre, detalle: cliente.locales > 1 ? `${cliente.locales} locales` : null }
}

/**
 * Preferencias de este dispositivo (menú lateral abierto o cerrado, montos ocultos). Se guardan en el navegador;
 * si no se puede (modo privado, almacenamiento bloqueado), la app igual funciona con el valor por defecto.
 */
export function leerPreferencia(clave: string): string | null {
  try {
    return window.localStorage.getItem(clave)
  } catch {
    return null
  }
}

export function guardarPreferencia(clave: string, valor: string) {
  try {
    window.localStorage.setItem(clave, valor)
  } catch {
    // sin almacenamiento: la preferencia dura solo mientras la pantalla está abierta
  }
}

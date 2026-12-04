import { createContext, useContext } from 'react'

/** Lo que espera atención, para los contadores del menú y del inicio. undefined = todavía no se sabe. */
export interface Avisos {
  pendientes?: number
  porComprar?: number
  cobrosVencidos?: number
  deudasPorPagar?: number
  alertas?: number
}

export const AvisosContexto = createContext<Avisos>({})

export function useAvisos(): Avisos {
  return useContext(AvisosContexto)
}

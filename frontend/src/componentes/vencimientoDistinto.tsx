import { useEffect, useRef } from 'react'
import type { LoteRegistrado } from '../api/tipos'
import { mesAnio } from '../util/formato'
import { resumenDeLote } from '../util/lotes'
import { Boton } from './basicos'

/**
 * El lote de la entrada ya está registrado con otro vencimiento: se elige el que dice la caja y se guarda de una vez.
 * Va en el lugar del botón Guardar, donde se acaba de tocar.
 */
export function VencimientoDistinto({
  registrado,
  nuevo,
  onElegir,
}: {
  registrado: LoteRegistrado
  /** El vencimiento de esta entrada (aaaa-mm-dd; null = no vence) */
  nuevo: string | null
  /** corregir: el bueno es el nuevo, así que se corrige el del lote; si no, se guarda con el que ya tenía */
  onElegir: (corregir: boolean) => void
}) {
  const caja = useRef<HTMLDivElement>(null)
  // Es más alto que el botón al que reemplaza: se baja lo justo para que se vea entero
  // (con llaves: en los navegadores nuevos devuelve una promesa, y React solo acepta una función de limpieza)
  useEffect(() => {
    caja.current?.scrollIntoView({ block: 'nearest', behavior: 'smooth' })
  }, [])

  const anterior = registrado.fechaVencimiento
  return (
    <div
      ref={caja}
      role="alert"
      className="scroll-mb-6 rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-900"
    >
      <p className="text-base font-semibold leading-snug">
        Este lote ya está registrado {anterior ? `con vencimiento ${mesAnio(anterior)}` : 'sin vencimiento'}
      </p>
      <p className="mt-1">{resumenDeLote(registrado)}</p>
      <p className="mt-3 font-semibold">¿Qué fecha dice la caja?</p>
      <div className="mt-2 space-y-2">
        {/* Si esta entrada va sin fecha, lo más probable es que haya faltado escribirla */}
        <Boton ancho variante={nuevo ? 'primario' : 'secundario'} onClick={() => onElegir(true)}>
          {mesAnio(nuevo) || 'No tiene'} · Corregir y guardar
        </Boton>
        <Boton ancho variante={nuevo ? 'secundario' : 'primario'} onClick={() => onElegir(false)}>
          {mesAnio(anterior) || 'No tiene'} · Guardar con esta
        </Boton>
      </div>
    </div>
  )
}

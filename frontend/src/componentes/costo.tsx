import { useId, useRef } from 'react'
import { dineroExacto, leerCosto, limpiarCosto } from '../util/formato'
import { ESTILO_CAMPO } from './basicos'

/**
 * Costo por unidad: se escribe directo (8.50) o como división (30÷12) para lo que se compra por docena o paquete
 * y se registra por unidad; debajo se ve el resultado, que es lo que se guarda. El botón ÷ va al lado del campo
 * porque el teclado numérico del celular no lo tiene, y al tocarlo el teclado no se cierra. En la PC también se
 * puede escribir "/".
 */
export function CampoCosto({
  valor,
  onCambio,
  unidad,
  ayuda,
}: {
  valor: string
  onCambio: (valor: string) => void
  unidad: string
  ayuda?: string
}) {
  const id = useId()
  const campo = useRef<HTMLInputElement>(null)
  const costo = leerCosto(valor)
  const error = costo && 'error' in costo && !costo.pendiente ? costo.error : null
  const falta = costo && 'error' in costo && costo.pendiente ? costo.error : null
  const resultado = costo && 'valor' in costo && costo.division ? costo.valor : null

  function ponerDivision() {
    const input = campo.current
    if (!valor.includes('÷')) {
      const inicio = input?.selectionStart ?? valor.length
      const fin = input?.selectionEnd ?? valor.length
      onCambio(valor.slice(0, inicio) + '÷' + valor.slice(fin))
      // Cuando ya se ve el ÷, el cursor queda justo después para seguir escribiendo
      requestAnimationFrame(() => input?.setSelectionRange(inicio + 1, inicio + 1))
    }
    input?.focus()
  }

  return (
    <div>
      <label htmlFor={id} className="mb-1 block text-sm font-medium text-slate-700">
        Costo por {unidad} (S/)
      </label>
      <div className="flex gap-2">
        <input
          id={id}
          ref={campo}
          inputMode="decimal"
          autoComplete="off"
          placeholder="0.00"
          value={valor}
          onChange={(e) => onCambio(limpiarCosto(e.target.value))}
          aria-invalid={error ? true : undefined}
          aria-describedby={`${id}-ayuda`}
          className={`${ESTILO_CAMPO} min-w-0 ${error ? 'border-red-400' : ''}`}
        />
        <button
          type="button"
          aria-label="Dividir (costo de una docena o un paquete)"
          title="Dividir"
          // Sin esto, tocar el botón le quita el foco al campo y el celular cierra el teclado
          onMouseDown={(e) => e.preventDefault()}
          onClick={ponerDivision}
          className="min-h-12 w-12 shrink-0 rounded-xl border border-slate-300 bg-white text-2xl font-semibold text-marca active:bg-slate-100"
        >
          ÷
        </button>
      </div>
      <div id={`${id}-ayuda`}>
        {resultado !== null && (
          <span className="mt-1 block text-sm font-semibold text-emerald-700">
            = {dineroExacto(resultado)} por {unidad}
          </span>
        )}
        <span className={`mt-1 block text-sm ${error ? 'text-red-700' : 'text-slate-500'}`}>
          {error ?? falta ?? ayuda}
        </span>
      </div>
    </div>
  )
}

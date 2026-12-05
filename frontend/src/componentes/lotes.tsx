import { useEffect, useState } from 'react'
import { mensajeDe } from '../api/http'
import { pedidos } from '../api/recursos'
import type { PedidoItem } from '../api/tipos'
import { mesAnio, unir } from '../util/formato'
import { repartoEntregado, revisarReparto, todoDeUnLote, type OpcionLote, type Reparto } from '../util/lotes'
import { Aviso, Boton } from './basicos'

/**
 * La lista para repartir un ítem entre lotes: cada lote con su vencimiento y cuántas hay, "Todo de este" en los que
 * alcanzan solos y un cuadro para escribir cuántas salen de cada uno. Debajo, cuántas faltan o sobran. La usan
 * Corregir un despachado y "Cambiar lotes" de un pendiente.
 */
export function RepartoPorLote({
  descripcion,
  total,
  opciones,
  reparto,
  campo,
  onReparto,
}: {
  descripcion: string
  total: number
  opciones: OpcionLote[]
  reparto: Reparto
  campo: string
  onReparto: (reparto: Reparto) => void
}) {
  const { suma } = revisarReparto(opciones, reparto)
  return (
    <>
      <ul className="divide-y divide-slate-200">
        {opciones.map((o) => {
          const nombre = o.numeroLote ?? 'sin número'
          const valor = reparto[o.loteId] ?? ''
          const excede = Number(valor || 0) > o.maximo
          const alcanza = !o.vencido && total > 0 && o.maximo >= total
          return (
            <li key={o.loteId} className="flex items-center gap-2 py-2">
              <span className="min-w-0 flex-1 text-sm">
                <span className="block font-medium">Lote {nombre}</span>
                <span className={`block ${excede ? 'text-red-700' : 'text-slate-500'}`}>
                  {unir(
                    ' · ',
                    o.fechaVencimiento ? `vence ${mesAnio(o.fechaVencimiento)}` : 'no vence',
                    o.vencido ? 'vencido' : null,
                    `hay ${o.maximo}`,
                  )}
                </span>
              </span>
              {alcanza && (
                <Boton
                  variante="texto"
                  className="min-h-10 shrink-0 px-2 text-sm"
                  onClick={() => onReparto(todoDeUnLote(opciones, o.loteId, total))}
                >
                  Todo de este
                </Boton>
              )}
              <input
                inputMode="numeric"
                placeholder="0"
                aria-label={`Unidades de ${descripcion} del lote ${nombre}`}
                aria-invalid={excede || undefined}
                value={valor}
                onChange={(e) => onReparto({ ...reparto, [o.loteId]: e.target.value.replace(/\D/g, '') })}
                onFocus={(e) => e.currentTarget.select()}
                className={`${campo} w-16 shrink-0 ${excede ? 'border-red-400' : ''}`}
              />
            </li>
          )
        })}
      </ul>
      <p className={`mt-1 text-sm font-medium ${suma === total ? 'text-emerald-800' : 'text-amber-900'}`} role="status">
        {suma === total
          ? `Asignadas ${suma} de ${total} ✓`
          : suma < total
            ? `Faltan ${total - suma} por asignar`
            : `Sobran ${suma - total}`}
      </p>
    </>
  )
}

/**
 * "Cambiar lotes" de un ítem pendiente: se elige de qué lotes sale (por ejemplo, todo de uno). "Hay" no cuenta lo
 * que otros pedidos eligieron a mano; deben sumar lo que le toca en la fila. Si ya se había elegido a mano, se
 * puede volver a lo automático (primero el que vence antes).
 */
export function CambiarLotes({
  pedidoId,
  item,
  ocupado,
  campo,
  onGuardar,
  onAutomatico,
  onCerrar,
}: {
  pedidoId: number
  item: PedidoItem
  ocupado: boolean
  campo: string
  onGuardar: (lotes: { loteId: number; cantidad: number }[]) => void
  onAutomatico: () => void
  onCerrar: () => void
}) {
  const [datos, setDatos] = useState<{ total: number; opciones: OpcionLote[] } | null>(null)
  const [reparto, setReparto] = useState<Reparto>(() => repartoEntregado(item.lotes))
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    let vigente = true
    pedidos
      .opcionesDeLotes(pedidoId, item.id)
      .then((r) => {
        if (vigente) {
          setDatos({
            total: r.unidades,
            opciones: r.lotes.map((l) => ({
              loteId: l.loteId,
              numeroLote: l.numeroLote,
              fechaVencimiento: l.fechaVencimiento,
              vencido: false,
              entregado: 0,
              maximo: l.hay,
            })),
          })
        }
      })
      .catch((e: unknown) => vigente && setError(mensajeDe(e)))
    return () => {
      vigente = false
    }
  }, [pedidoId, item.id])

  const revision = datos ? revisarReparto(datos.opciones, reparto) : null
  const listo = datos !== null && revision !== null && revision.suma === datos.total && revision.excedidos.length === 0

  return (
    <div className="mt-3 rounded-xl bg-slate-50 p-3">
      <div className="flex items-start justify-between gap-2">
        <p className="text-sm font-medium text-slate-800">
          {datos ? `¿De qué lotes salen las ${datos.total}?` : '¿De qué lotes salen?'}
        </p>
        <Boton variante="texto" className="-mt-2 -mr-2 min-h-10 shrink-0 px-2 text-sm" onClick={onCerrar}>
          No cambiar
        </Boton>
      </div>
      {error ? (
        <div className="mt-1">
          <Aviso tipo="error">{error}</Aviso>
        </div>
      ) : datos === null ? (
        <p className="mt-1 text-sm text-slate-500">Cargando lotes…</p>
      ) : (
        <>
          <RepartoPorLote
            descripcion={item.descripcion}
            total={datos.total}
            opciones={datos.opciones}
            reparto={reparto}
            campo={campo}
            onReparto={setReparto}
          />
          <Boton className="mt-3 w-full" disabled={ocupado || !listo} onClick={() => revision && onGuardar(revision.lotes)}>
            Guardar lotes
          </Boton>
        </>
      )}
      {item.lotesAMano && (
        <Boton variante="contorno" className="mt-2 w-full" disabled={ocupado} onClick={onAutomatico}>
          Volver a lo automático
        </Boton>
      )}
    </div>
  )
}

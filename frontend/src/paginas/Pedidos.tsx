import { useState, type ReactNode } from 'react'
import { Link, useSearchParams } from 'react-router'
import { mensajeDe } from '../api/http'
import { pedidos } from '../api/recursos'
import type { EstadoPedido, PedidoResumen } from '../api/tipos'
import { Aviso, Boton, BotonEnlace, EstadoCarga, Etiqueta, Vacio } from '../componentes/basicos'
import { CostoYGanancia } from '../componentes/dominio'
import { BuscadorYFechas } from '../componentes/filtros'
import { Pantalla } from '../componentes/Pantalla'
import { useBusquedaConFechas, useCarga, useListaConVerMas } from '../hooks'
import { diaLocal, dinero, fechaCorta, nombreDeFecha, unir } from '../util/formato'

const PESTANAS: { estado: EstadoPedido; titulo: string }[] = [
  { estado: 'BORRADOR', titulo: 'Pendientes' },
  { estado: 'DESPACHADO', titulo: 'Despachados' },
  { estado: 'ANULADO', titulo: 'Anulados' },
]

export default function Pedidos() {
  const [params, setParams] = useSearchParams()
  const estado = (params.get('estado') as EstadoPedido | null) ?? 'BORRADOR'

  return (
    <Pantalla
      titulo="Pedidos"
      volver="/"
      ancho="amplio"
      pie={
        <div className="lg:mx-auto lg:max-w-3xl">
          <BotonEnlace a="/pedidos/nuevo" variante="contorno" ancho>
            + Nuevo pedido
          </BotonEnlace>
        </div>
      }
    >
      <div className="mb-3 grid grid-cols-3 gap-1 rounded-xl bg-pestanas p-1 lg:mx-auto lg:max-w-xl" role="tablist">
        {PESTANAS.map((p) => (
          <button
            key={p.estado}
            type="button"
            role="tab"
            aria-selected={estado === p.estado}
            onClick={() => setParams({ estado: p.estado }, { replace: true })}
            className={`min-h-10 rounded-lg text-sm font-semibold ${
              estado === p.estado ? 'bg-white text-marca shadow-sm' : 'text-slate-600'
            }`}
          >
            {p.titulo}
          </button>
        ))}
      </div>

      {estado === 'DESPACHADO' ? (
        <Despachados />
      ) : estado === 'BORRADOR' ? (
        <Pendientes />
      ) : (
        <ListaSimple key={estado} estado={estado} />
      )}
    </Pantalla>
  )
}

/**
 * Pendientes en el orden de la fila: arriba el que se atiende primero (se queda primero con el stock), y los nuevos
 * entran al final. La flecha ⤒ pasa un pedido al primer lugar y la ⬇ lo baja un lugar. En la PC van en una sola
 * columna, como una fila.
 */
function Pendientes() {
  const [vuelta, setVuelta] = useState(0)
  const [moviendo, setMoviendo] = useState<number | null>(null)
  const [error, setError] = useState<string | null>(null)
  const lista = useCarga(() => pedidos.listar('BORRADOR'), vuelta)

  async function mover(id: number, accion: (id: number) => Promise<void>) {
    setMoviendo(id)
    setError(null)
    try {
      await accion(id)
      setVuelta((v) => v + 1)
    } catch (e) {
      setError(mensajeDe(e))
    } finally {
      setMoviendo(null)
    }
  }

  const ultimo = (lista.datos?.length ?? 0) - 1

  return (
    <EstadoCarga cargando={lista.cargando} error={lista.error} hayDatos={lista.datos !== undefined}>
      {error && (
        <div className="mb-3">
          <Aviso tipo="error">{error}</Aviso>
        </div>
      )}
      {lista.datos?.length === 0 && <Vacio>No hay pedidos pendientes.</Vacio>}
      <ul className="space-y-2 lg:mx-auto lg:max-w-3xl">
        {lista.datos?.map((p, i) => (
          <li key={p.id}>
            <TarjetaPedido
              pedido={p}
              accion={
                ultimo > 0 && (
                  <div className="flex flex-col gap-1.5">
                    {i > 0 && (
                      <BotonFila
                        etiqueta={`Atender primero: ${p.cliente}`}
                        trazo="M5 4h14M12 20V9M6 14l6-6 6 6"
                        disabled={moviendo !== null}
                        onClick={() => void mover(p.id, pedidos.atenderPrimero)}
                      />
                    )}
                    {i < ultimo && (
                      <BotonFila
                        etiqueta={`Bajar un lugar: ${p.cliente}`}
                        trazo="M12 5v14M5 12l7 7 7-7"
                        disabled={moviendo !== null}
                        onClick={() => void mover(p.id, pedidos.bajarUnLugar)}
                      />
                    )}
                  </div>
                )
              }
            />
          </li>
        ))}
      </ul>
    </EstadoCarga>
  )
}

/** Botón redondo con una flecha, para mover un pedido en la fila. */
function BotonFila({
  etiqueta,
  trazo,
  disabled,
  onClick,
}: {
  etiqueta: string
  trazo: string
  disabled: boolean
  onClick: () => void
}) {
  return (
    <button
      type="button"
      aria-label={etiqueta}
      disabled={disabled}
      onClick={onClick}
      className="flex h-10 w-10 items-center justify-center rounded-full border border-slate-300 text-slate-600 active:bg-slate-100 disabled:opacity-50 lg:hover:bg-slate-100"
    >
      <svg viewBox="0 0 24 24" className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="2.5" aria-hidden="true">
        <path d={trazo} strokeLinecap="round" strokeLinejoin="round" />
      </svg>
    </button>
  )
}

/** Anulados: los más recientes primero. */
function ListaSimple({ estado }: { estado: EstadoPedido }) {
  const { datos, cargando, error } = useCarga(() => pedidos.listar(estado), estado)
  return (
    <EstadoCarga cargando={cargando} error={error} hayDatos={datos !== undefined}>
      {datos?.length === 0 && (
        <Vacio>{estado === 'BORRADOR' ? 'No hay pedidos pendientes.' : 'No hay pedidos en esta lista.'}</Vacio>
      )}
      <ListaDePedidos pedidos={datos ?? []} />
    </EstadoCarga>
  )
}

function ListaDePedidos({ pedidos: lista }: { pedidos: PedidoResumen[] }) {
  return (
    <ul className="space-y-2 lg:grid lg:grid-cols-2 lg:gap-3 lg:space-y-0">
      {lista.map((p) => (
        <li key={p.id}>
          <TarjetaPedido pedido={p} />
        </li>
      ))}
    </ul>
  )
}

/**
 * Tarjeta de un pedido en las listas; toda la tarjeta abre el pedido. Con "accion" (la flecha de Pendientes), el botón
 * va a la derecha, dentro de la tarjeta pero fuera del enlace.
 */
function TarjetaPedido({
  pedido: p,
  accion,
  enMarco = false,
}: {
  pedido: PedidoResumen
  accion?: ReactNode
  enMarco?: boolean
}) {
  if (accion) {
    return (
      <div className="flex items-center rounded-2xl border border-slate-200 bg-white">
        <div className="min-w-0 flex-1">
          <TarjetaPedido pedido={p} enMarco />
        </div>
        <div className="shrink-0 pr-3">{accion}</div>
      </div>
    )
  }
  return (
    <Link
      to={`/pedidos/${p.id}`}
      className={`block p-3 active:bg-slate-50 ${enMarco ? 'rounded-l-2xl' : 'rounded-2xl border border-slate-200 bg-white'}`}
    >
      <div className="flex items-start justify-between gap-3">
        <span className="min-w-0">
          <span className="block font-semibold leading-snug break-words">{p.cliente}</span>
          <span className="block text-sm break-words text-slate-500">
            {unir(' · ', p.local, p.numero ? `N° ${p.numero}` : null, fechaCorta(p.despachadoEn ?? p.creadoEn))}
          </span>
          {p.nota && <span className="block truncate text-sm text-slate-600">{p.nota}</span>}
        </span>
        <span className="shrink-0 text-right">
          <span className="block text-lg font-bold">{dinero(p.total)}</span>
          <CostoYGanancia costo={p.costo} className="mt-0.5" />
        </span>
      </div>
      <div className="mt-2 flex flex-wrap gap-1.5">
        <Etiqueta color="gris">
          {p.cantidadItems} {p.cantidadItems === 1 ? 'ítem' : 'ítems'}
        </Etiqueta>
        {p.documento === 'SOLO_TABLA' && <Etiqueta color="azul">Solo tabla</Etiqueta>}
        {p.origenId !== null && <Etiqueta color="azul">{p.origenNumero ? `Saldo de ${p.origenNumero}` : 'Saldo'}</Etiqueta>}
        {p.estado === 'BORRADOR' &&
          (p.itemsConFaltante > 0 ? (
            <Etiqueta color="ambar">Faltan unidades en {p.itemsConFaltante}</Etiqueta>
          ) : (
            p.cantidadItems > 0 && <Etiqueta color="verde">Completo</Etiqueta>
          ))}
        {p.facturacion === 'ACEPTADO' && <Etiqueta color="verde">Facturado</Etiqueta>}
        {p.facturacion === 'POR_ENVIAR' && <Etiqueta color="ambar">Por enviar a SUNAT</Etiqueta>}
      </div>
    </Link>
  )
}

/**
 * Despachados, del más reciente al más antiguo según el día de despacho y separados por día. Sin filtros se ven
 * los últimos 7 días; al buscar un cliente o un N° de nota sin elegir fechas, se busca en todo el historial.
 * La búsqueda y las fechas viven en la URL: al volver de un pedido, la lista sigue igual.
 */
function Despachados() {
  const filtro = useBusquedaConFechas()
  const { buscado, desde, hasta } = filtro
  const { datos, cargando, error, lista, verMas, cargandoMas, errorMas } = useListaConVerMas(
    (pagina) => pedidos.despachados({ buscar: buscado, desde, hasta, pagina }),
    filtro.clave,
    (r) => r.lista.contenido,
  )

  // Agrupar por día de despacho, conservando el orden (más recientes primero)
  const dias: { fecha: string; pedidos: PedidoResumen[] }[] = []
  for (const p of lista) {
    const fecha = diaLocal(new Date(p.despachadoEn ?? p.creadoEn))
    if (dias.at(-1)?.fecha !== fecha) {
      dias.push({ fecha, pedidos: [] })
    }
    dias.at(-1)?.pedidos.push(p)
  }

  return (
    <div className="space-y-3">
      <BuscadorYFechas filtro={filtro} placeholder="Buscar cliente o N° de nota…" />

      <EstadoCarga cargando={cargando} error={error} hayDatos={datos !== undefined}>
        {datos && (
          <p className="text-sm text-slate-600" role="status">
            <strong>{filtro.periodo}</strong>
            {buscado && ` · «${buscado}»`} · {datos.pedidos} {datos.pedidos === 1 ? 'pedido' : 'pedidos'} ·{' '}
            {dinero(datos.total)}
          </p>
        )}
        {datos && datos.pedidos === 0 && (
          <Vacio>
            {buscado
              ? 'No se encontró ningún pedido despachado con esa búsqueda.'
              : filtro.elegidas
                ? 'No hay pedidos despachados en esas fechas.'
                : 'No hay pedidos despachados en los últimos 7 días.'}
          </Vacio>
        )}

        <div className="space-y-5">
          {dias.map(({ fecha, pedidos: delDia }) => {
            const resumen = datos?.dias.find((d) => d.fecha === fecha)
            return (
              <section key={fecha}>
                <h2 className="mb-2 text-sm font-semibold text-slate-600">
                  <span className="uppercase tracking-wide text-slate-500">{nombreDeFecha(fecha)}</span>
                  {resumen &&
                    ` · ${resumen.pedidos} ${resumen.pedidos === 1 ? 'pedido' : 'pedidos'} · ${dinero(resumen.total)}`}
                </h2>
                <ListaDePedidos pedidos={delDia} />
              </section>
            )
          })}
        </div>

        {errorMas && <Aviso tipo="error">{errorMas}</Aviso>}
        {datos && lista.length < datos.pedidos && (
          <Boton variante="secundario" ancho disabled={cargandoMas} onClick={() => void verMas()}>
            {cargandoMas ? 'Cargando…' : `Ver más (${datos.pedidos - lista.length} más)`}
          </Boton>
        )}
      </EstadoCarga>
    </div>
  )
}

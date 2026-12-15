import type { ReactNode } from 'react'
import { Link } from 'react-router'
import type { ClienteTop, DetallesResumen, ProductoVendido, Resumen } from '../api/tipos'
import { useAvisos } from '../avisos-contexto'
import { useEstadoRecordado } from '../hooks'
import { nombreEnLista } from '../util/clientes'
import { dineroVisible, fechaDia, rangoFechas, unir } from '../util/formato'
import { Tarjeta, Vacio } from './basicos'
import { Medalla } from './dominio'
import { Indicador, TextoGanancia } from './resumen'

// ---------------------------------------------------------------- indicadores del periodo

/** Ventas, ganancia, cobrado y compras del periodo, comparados con el anterior. */
export function IndicadoresDelPeriodo({ datos, oculto }: { datos: Resumen; oculto: boolean }) {
  const monto = (valor: number | null) => dineroVisible(valor, oculto)
  return (
    <div className="space-y-3 lg:grid lg:grid-cols-2 lg:gap-4 lg:space-y-0 xl:grid-cols-4">
      <Indicador
        titulo="Ventas"
        valor={monto(datos.ventas.total)}
        detalle={`${datos.ventas.pedidos} ${datos.ventas.pedidos === 1 ? 'pedido entregado' : 'pedidos entregados'}`}
        actual={datos.ventas.total}
        anterior={datos.ventas.totalAnterior}
        nombreAnterior={datos.periodo.nombreAnterior}
        subirEsBueno
        oculto={oculto}
        nota={
          datos.ventas.total > 0
            ? `De estas ventas: cobrado ${monto(datos.ventas.cobrado)} · falta ${monto(datos.ventas.total - datos.ventas.cobrado)}`
            : undefined
        }
      />
      <Indicador
        titulo="Ganancia"
        valor={monto(datos.ganancia.ganancia)}
        detalle={datos.ganancia.margen === null ? 'Sin ventas con costo' : `Margen ${datos.ganancia.margen} %`}
        actual={datos.ganancia.ganancia}
        anterior={datos.ganancia.gananciaAnterior}
        nombreAnterior={datos.periodo.nombreAnterior}
        subirEsBueno
        oculto={oculto}
        nota={
          datos.ganancia.ventasSinCosto > 0
            ? `No incluye ${monto(datos.ganancia.ventasSinCosto)} vendidos sin costo registrado (ítems escritos a mano o productos sin costo).`
            : `Ventas ${monto(datos.ganancia.ventasConCosto)} − costo ${monto(datos.ganancia.costoVendido)}`
        }
      />
      <Indicador
        titulo="Cobrado"
        valor={monto(datos.cobrado.total)}
        detalle={`${datos.cobrado.pagos} ${datos.cobrado.pagos === 1 ? 'pago recibido' : 'pagos recibidos'}`}
        actual={datos.cobrado.total}
        anterior={datos.cobrado.totalAnterior}
        nombreAnterior={datos.periodo.nombreAnterior}
        subirEsBueno
        oculto={oculto}
        nota={
          <Link to="/cobranzas" className="font-medium text-marca">
            Te deben {monto(datos.cobrado.porCobrar)}
            {datos.cobrado.vencido > 0 && ` (${monto(datos.cobrado.vencido)} vencido)`} →
          </Link>
        }
      />
      <Indicador
        titulo="Compras"
        valor={monto(datos.compras.total)}
        detalle={`${datos.compras.entradas} ${datos.compras.entradas === 1 ? 'entrada registrada' : 'entradas registradas'}`}
        actual={datos.compras.total}
        anterior={datos.compras.totalAnterior}
        nombreAnterior={datos.periodo.nombreAnterior}
        oculto={oculto}
        nota="No incluye el inventario inicial importado del Excel."
      />
    </div>
  )
}

// ---------------------------------------------------------------- avisos

/** Lo que espera atención, con acceso directo a cada sección (los mismos contadores del menú). */
export function ListaAvisos() {
  const avisos = useAvisos()
  const filas: { a: string; icono: string; titulo: string; cantidad?: number; texto?: (n: number) => string; rojo?: boolean }[] = [
    { a: '/pedidos', icono: '🧾', titulo: 'Pedidos pendientes', cantidad: avisos.pendientes },
    { a: '/alertas', icono: '🔔', titulo: 'Alertas', cantidad: avisos.alertas },
    { a: '/por-comprar', icono: '🛒', titulo: 'Por comprar', cantidad: avisos.porComprar },
    {
      a: '/cobranzas',
      icono: '💰',
      titulo: 'Cobros vencidos',
      cantidad: avisos.cobrosVencidos,
      texto: (n) => `${n} ${n === 1 ? 'cliente' : 'clientes'}`,
      rojo: true,
    },
    { a: '/proveedores', icono: '🏭', titulo: 'Deudas con proveedores', cantidad: avisos.deudasPorPagar },
  ]
  return (
    <ul className="space-y-2" aria-label="Avisos">
      {filas.map((f) => (
        <li key={f.a}>
          <Link
            to={f.a}
            className="flex items-center gap-3 rounded-2xl border border-slate-200 bg-white px-4 py-3 active:bg-slate-50 lg:hover:bg-slate-50"
          >
            <span className="text-xl" aria-hidden="true">
              {f.icono}
            </span>
            <span className="min-w-0 flex-1 font-medium">{f.titulo}</span>
            <span
              className={`font-bold tabular-nums ${
                f.cantidad && f.cantidad > 0 ? (f.rojo ? 'text-red-700' : 'text-slate-900') : 'text-slate-400'
              }`}
            >
              {f.cantidad === undefined ? '—' : f.texto ? f.texto(f.cantidad) : f.cantidad}
            </span>
          </Link>
        </li>
      ))}
    </ul>
  )
}

// ---------------------------------------------------------------- detalles del periodo

/** Ventas por producto y cliente, inventario y pedidos por entregar (lo que antes era "Más detalles"). */
export function DetallesDelPeriodo({ datos, oculto }: { datos: DetallesResumen; oculto: boolean }) {
  const monto = (valor: number | null) => dineroVisible(valor, oculto)
  return (
    <div className="space-y-6">
      {/* ---------------------------------------------------------------- ventas */}
      <Seccion titulo="Ventas" detalle={rangoFechas(datos.periodo.desde, datos.periodo.hasta)}>
        <ProductosMasVendidos productos={datos.productosMasVendidos} oculto={oculto} />

        <MejoresClientes clientes={datos.mejoresClientes} oculto={oculto} />

        <Tarjeta>
          <h3 className="font-semibold">Clientes que dejaron de comprar</h3>
          <p className="text-sm text-slate-500">
            Sin pedidos hace más de {datos.diasInactivo} días. Puede ser buen momento para llamarlos.
          </p>
          {datos.clientesInactivos.length === 0 ? (
            <Vacio>Todos los clientes compraron en los últimos {datos.diasInactivo} días.</Vacio>
          ) : (
            <ul className="mt-2 divide-y divide-slate-100">
              {datos.clientesInactivos.map((c) => {
                const { nombre, detalle } = nombreEnLista(c)
                return (
                  <li key={c.clienteId}>
                    <Link to={`/clientes/${c.clienteId}`} className="flex items-start justify-between gap-3 py-2">
                      <span className="min-w-0">
                        <span className="block font-medium leading-snug">{nombre}</span>
                        {detalle && <span className="block text-sm leading-snug text-slate-500">{detalle}</span>}
                        <span className="block text-sm text-slate-500">
                          Último pedido {fechaDia(c.ultimoPedido)} · hace {c.diasSinComprar} días
                        </span>
                      </span>
                      <span className="shrink-0 text-right text-sm text-slate-600">
                        <span className="block font-semibold tabular-nums text-slate-900">{monto(c.totalHistorico)}</span>
                        en total
                      </span>
                    </Link>
                  </li>
                )
              })}
            </ul>
          )}
        </Tarjeta>
      </Seccion>

      {/* ---------------------------------------------------------------- inventario */}
      <Seccion titulo="Inventario" detalle="Al día de hoy">
        <div className="grid grid-cols-2 gap-3 lg:col-span-full lg:grid-cols-2">
          <Tarjeta>
            <h3 className="text-sm font-medium text-slate-600">Valor del inventario</h3>
            <p className="mt-1 text-2xl font-bold">{monto(datos.inventario.valor)}</p>
            <p className="text-sm text-slate-600">{datos.inventario.unidades} unidades en stock</p>
            {datos.inventario.productosSinCosto > 0 && (
              <div className="mt-1 text-sm text-slate-500">
                <p>
                  {datos.inventario.productosSinCosto}{' '}
                  {datos.inventario.productosSinCosto === 1 ? 'producto sin costo no suma:' : 'productos sin costo no suman:'}
                </p>
                <ul>
                  {datos.inventario.sinCosto.map((p) => (
                    <li key={p.productoId} className="mt-0.5 leading-snug">
                      <Link to={`/inventario/${p.productoId}`} className="font-medium text-marca">
                        {p.nombre}
                      </Link>{' '}
                      · {p.lotes.length === 1 ? 'lote' : 'lotes'} {p.lotes.map((l) => l ?? 's/n').join(', ')}
                    </li>
                  ))}
                </ul>
              </div>
            )}
          </Tarjeta>
          <Link to="/alertas?ver=vencidos" className="block">
            <Tarjeta className="h-full">
              <h3 className="text-sm font-medium text-slate-600">Vencido sin vender</h3>
              <p className={`mt-1 text-2xl font-bold ${datos.inventario.valorVencido > 0 ? 'text-red-700' : ''}`}>
                {monto(datos.inventario.valorVencido)}
              </p>
              <p className="text-sm text-slate-600">
                {datos.inventario.lotesVencidos} {datos.inventario.lotesVencidos === 1 ? 'lote vencido' : 'lotes vencidos'}
              </p>
              {datos.inventario.valorDadoDeBaja > 0 && (
                <p className="mt-1 text-sm text-red-700">
                  Dado de baja {datos.periodo.nombre}: {monto(datos.inventario.valorDadoDeBaja)}
                </p>
              )}
            </Tarjeta>
          </Link>
        </div>

        <Tarjeta>
          <h3 className="font-semibold">Productos sin movimiento</h3>
          <p className="text-sm text-slate-500">Con stock y sin ventas en los últimos {datos.diasSinMovimiento} días.</p>
          {datos.sinMovimiento.length === 0 ? (
            <Vacio>Todo lo que hay en stock se vendió en los últimos {datos.diasSinMovimiento} días.</Vacio>
          ) : (
            <ul className="mt-2 divide-y divide-slate-100">
              {datos.sinMovimiento.map((p) => (
                <li key={p.productoId}>
                  <Link to={`/inventario/${p.productoId}`} className="flex items-start justify-between gap-3 py-2">
                    <span className="min-w-0">
                      <span className="block font-medium leading-snug">{p.nombre}</span>
                      <span className="block text-sm text-slate-500">
                        {p.stock} en stock · {p.ultimaSalida ? `última venta ${fechaDia(p.ultimaSalida)}` : 'nunca se vendió'}
                      </span>
                    </span>
                    <span className="shrink-0 font-semibold tabular-nums">{monto(p.valor)}</span>
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </Tarjeta>
      </Seccion>

      {/* ---------------------------------------------------------------- pedidos */}
      <Seccion titulo="Pedidos" detalle="Al día de hoy">
        <Link to="/pedidos" className="block">
          <Tarjeta>
            <h3 className="text-sm font-medium text-slate-600">Pendiente por entregar</h3>
            <p className="mt-1 text-2xl font-bold">{monto(datos.pendiente.total)}</p>
            <p className="text-sm text-slate-600">
              {datos.pendiente.pedidos} {datos.pendiente.pedidos === 1 ? 'pedido pendiente' : 'pedidos pendientes'}
              {datos.pendiente.saldos > 0 &&
                ` (${datos.pendiente.saldos} ${datos.pendiente.saldos === 1 ? 'es saldo' : 'son saldos'} de entregas parciales)`}
            </p>
          </Tarjeta>
        </Link>
      </Seccion>
    </div>
  )
}

function Seccion({ titulo, detalle, children }: { titulo: string; detalle: string; children: ReactNode }) {
  return (
    <section>
      <h2 className="mb-2 flex items-baseline justify-between gap-3">
        <span className="text-sm font-semibold uppercase tracking-wide text-slate-500">{titulo}</span>
        <span className="text-sm text-slate-500">{detalle}</span>
      </h2>
      <div className="space-y-3 lg:grid lg:grid-cols-2 lg:items-start lg:gap-4 lg:space-y-0">{children}</div>
    </section>
  )
}

const PRIMEROS = 10
/** Productos más vendidos: hasta cuántos se ven con "Ver 10 más" (los que manda la API para cada orden) */
const MAXIMO_PRODUCTOS = 50

type Orden = 'ventas' | 'ganancia'

/** Por ventas (como llegan) o por lo que dejaron de ganancia. */
function ordenar<T extends { ventas: number; ganancia: number }>(lista: T[], orden: Orden): T[] {
  return orden === 'ventas' ? lista : [...lista].sort((a, b) => b.ganancia - a.ganancia || b.ventas - a.ventas)
}

function SelectorOrden({ orden, onCambio }: { orden: Orden; onCambio: (orden: Orden) => void }) {
  return (
    <div className="flex items-center gap-1 rounded-lg bg-slate-100 p-1 text-sm" role="radiogroup" aria-label="Ordenar por">
      {(['ventas', 'ganancia'] as const).map((o) => (
        <button
          key={o}
          type="button"
          role="radio"
          aria-checked={orden === o}
          onClick={() => onCambio(o)}
          className={`min-h-9 rounded-md px-3 font-semibold ${orden === o ? 'bg-white text-marca shadow-sm' : 'text-slate-600'}`}
        >
          {o === 'ventas' ? 'Ventas' : 'Ganancia'}
        </button>
      ))}
    </div>
  )
}

/**
 * Los productos vendidos en el periodo, por ventas o por ganancia. Se ven 10 y "Ver 10 más" sigue hasta 50: todos
 * serían demasiados.
 */
function ProductosMasVendidos({ productos, oculto }: { productos: ProductoVendido[]; oculto: boolean }) {
  const [orden, setOrden] = useEstadoRecordado<Orden>('productos-orden', 'ventas')
  const [cuantos, setCuantos] = useEstadoRecordado('productos-cuantos', PRIMEROS)
  const ordenados = ordenar(productos, orden).slice(0, MAXIMO_PRODUCTOS)
  const faltan = ordenados.length - cuantos

  return (
    <Tarjeta>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="font-semibold">Productos más vendidos</h3>
        {productos.length > 1 && <SelectorOrden orden={orden} onCambio={setOrden} />}
      </div>
      {productos.length === 0 ? (
        <Vacio>No hubo ventas en este periodo.</Vacio>
      ) : (
        <>
          <ol className="mt-2 divide-y divide-slate-100">
            {ordenados.slice(0, cuantos).map((p, i) => (
              <li key={p.productoId}>
                <Link to={`/inventario/${p.productoId}`} className="flex items-start gap-3 py-2">
                  <span className="w-5 shrink-0 text-slate-400">{i + 1}</span>
                  {/* En el celular la ganancia va en su propia línea, para no apretar el nombre; en la PC, bajo el monto */}
                  <span className="grid min-w-0 flex-1 grid-cols-[minmax(0,1fr)_auto] gap-x-3">
                    <span className="font-medium leading-snug">{p.nombre}</span>
                    <span className="text-right font-semibold tabular-nums">{dineroVisible(p.ventas, oculto)}</span>
                    <span className="col-span-2 text-sm text-slate-500 lg:col-span-1">
                      {unir(' · ', p.presentacion, p.marca)} · {p.unidades} vendidas
                    </span>
                    <span className="col-span-2 lg:col-span-1 lg:text-right">
                      <TextoGanancia ganancia={p.ganancia} margen={p.margen} oculto={oculto} />
                    </span>
                  </span>
                </Link>
              </li>
            ))}
          </ol>
          <div className="flex gap-4">
            {faltan > 0 && (
              <button
                type="button"
                onClick={() => setCuantos(cuantos + PRIMEROS)}
                className="mt-1 min-h-10 px-1 text-sm font-semibold text-marca"
              >
                Ver {Math.min(faltan, PRIMEROS)} más
              </button>
            )}
            {cuantos > PRIMEROS && ordenados.length > PRIMEROS && (
              <button
                type="button"
                onClick={() => setCuantos(PRIMEROS)}
                className="mt-1 min-h-10 px-1 text-sm font-semibold text-marca"
              >
                Ver solo los primeros 10
              </button>
            )}
          </div>
        </>
      )}
    </Tarjeta>
  )
}

/**
 * Los clientes que compraron en el periodo, por ventas o por ganancia (para saber a quién recompensar).
 * Se ven los 10 primeros y "Ver todos" muestra el resto.
 */
function MejoresClientes({ clientes, oculto }: { clientes: ClienteTop[]; oculto: boolean }) {
  const [orden, setOrden] = useEstadoRecordado<Orden>('clientes-orden', 'ventas')
  const [todos, setTodos] = useEstadoRecordado('clientes-todos', false)
  const ordenados = ordenar(clientes, orden)
  const visibles = todos ? ordenados : ordenados.slice(0, PRIMEROS)

  return (
    <Tarjeta>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="font-semibold">Mejores clientes</h3>
        {clientes.length > 1 && <SelectorOrden orden={orden} onCambio={setOrden} />}
      </div>
      {clientes.length === 0 ? (
        <Vacio>No hubo ventas en este periodo.</Vacio>
      ) : (
        <>
          <ol className="mt-2 divide-y divide-slate-100">
            {visibles.map((c, i) => {
              const { nombre, detalle } = nombreEnLista(c)
              return (
                <li key={c.clienteId}>
                  <Link to={`/clientes/${c.clienteId}`} className="flex items-start gap-3 py-2">
                    <span className="w-5 shrink-0 text-slate-400">{i + 1}</span>
                    <span className="w-7 shrink-0 text-center">
                      <Medalla medalla={c.medalla} dormido={c.dormido} />
                    </span>
                    <span className="min-w-0 flex-1">
                      <span className="block font-medium leading-snug">{nombre}</span>
                      <span className="block text-sm leading-snug text-slate-500">
                        {unir(' · ', detalle, `${c.pedidos} ${c.pedidos === 1 ? 'pedido' : 'pedidos'}`)}
                      </span>
                    </span>
                    <span className="shrink-0 text-right">
                      <span className="block font-semibold tabular-nums">{dineroVisible(c.ventas, oculto)}</span>
                      <TextoGanancia ganancia={c.ganancia} margen={c.margen} oculto={oculto} />
                    </span>
                  </Link>
                </li>
              )
            })}
          </ol>
          {clientes.length > PRIMEROS && (
            <button type="button" onClick={() => setTodos(!todos)} className="mt-1 min-h-10 px-1 text-sm font-semibold text-marca">
              {todos ? 'Ver solo los primeros 10' : `Ver todos los clientes (${clientes.length})`}
            </button>
          )}
        </>
      )}
    </Tarjeta>
  )
}

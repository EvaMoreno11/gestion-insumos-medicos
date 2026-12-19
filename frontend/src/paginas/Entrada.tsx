import { useEffect, useState } from 'react'
import { useSearchParams } from 'react-router'
import { ErrorApi, mensajeDe } from '../api/http'
import { movimientos, productos } from '../api/recursos'
import type { LoteRegistrado, ProductoDetalle } from '../api/tipos'
import { Aviso, Boton, Campo, Tarjeta } from '../componentes/basicos'
import { CampoCosto } from '../componentes/costo'
import { BuscadorProductos, CampoMesAnio } from '../componentes/dominio'
import { Pantalla } from '../componentes/Pantalla'
import { VencimientoDistinto } from '../componentes/vencimientoDistinto'
import { dinero, fechaCorta, leerCosto, leerEntero, mesAnio, mesAnioAFecha, unir } from '../util/formato'
import EntradasRegistradas from './EntradasRegistradas'

const PESTANAS = [
  { clave: 'registrar', titulo: 'Registrar' },
  { clave: 'registradas', titulo: 'Entradas registradas' },
] as const

/**
 * Registrar entrada: la pestaña Registrar para ingresar una compra de corrido y la pestaña Entradas registradas
 * para consultar lo que llegó. La pestaña va en la dirección (?pestana=registradas), así al volver de un producto
 * se sigue en la misma lista.
 */
export default function Entrada() {
  const [params, setParams] = useSearchParams()
  const pestana = params.get('pestana') === 'registradas' ? 'registradas' : 'registrar'

  return (
    <Pantalla titulo="Registrar entrada" volver="/" ancho="amplio">
      <div className="mb-3 grid grid-cols-2 gap-1 rounded-xl bg-pestanas p-1 lg:max-w-xl" role="tablist">
        {PESTANAS.map((p) => (
          <button
            key={p.clave}
            type="button"
            role="tab"
            aria-selected={pestana === p.clave}
            onClick={() => {
              if (pestana !== p.clave) {
                setParams(p.clave === 'registradas' ? { pestana: p.clave } : {}, { replace: true })
              }
            }}
            className={`min-h-10 rounded-lg text-sm font-semibold ${
              pestana === p.clave ? 'bg-white text-marca shadow-sm' : 'text-slate-600'
            }`}
          >
            {p.titulo}
          </button>
        ))}
      </div>

      {/* Al cambiar de pestaña, lo de Registrar se borra (como al salir de la pantalla): las entradas ya están guardadas */}
      {pestana === 'registradas' ? <EntradasRegistradas /> : <Registrar />}
    </Pantalla>
  )
}

interface Registrada {
  producto: string
  lote: string | null
  vencimiento: string | null
  cantidad: number
  costo: number
  stock: number
  /** Si también se corrigió el vencimiento de lo que ya estaba registrado de ese lote */
  corregido: string | null
}

function textoCorregido({ entradas, ultimaEntrada }: LoteRegistrado): string {
  return entradas === 1
    ? `También se corrigió la del ${fechaCorta(ultimaEntrada)}`
    : 'También se corrigió lo anterior de ese lote'
}

/**
 * Registro de mercadería que llega, pensado para ingresar una compra de corrido:
 * producto → lote, vencimiento, cantidad y costo → "Guardar y siguiente".
 */
function Registrar() {
  const [params] = useSearchParams()
  const [producto, setProducto] = useState<ProductoDetalle>()
  const [lote, setLote] = useState('')
  const [vencimiento, setVencimiento] = useState('')
  const [cantidad, setCantidad] = useState('')
  const [costo, setCosto] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [ocupado, setOcupado] = useState(false)
  const [registradas, setRegistradas] = useState<Registrada[]>([])
  const [rechazo, setRechazo] = useState<{ lote: string; vencimiento: string; registrado: LoteRegistrado }>()

  /** Al elegir el producto, el costo viene lleno con el último de compra: solo se cambia si varió. */
  function mostrar(p: ProductoDetalle) {
    setProducto(p)
    setLote('')
    setVencimiento('')
    setCantidad('')
    setCosto(p.costo === null ? '' : String(p.costo))
    setRechazo(undefined)
  }

  async function elegir(id: number) {
    setError(null)
    try {
      mostrar(await productos.obtener(id))
    } catch (e) {
      setError(mensajeDe(e))
    }
  }

  // Permite llegar con el producto ya elegido: /entrada?producto=12
  const preseleccionado = params.get('producto')
  useEffect(() => {
    if (!preseleccionado) {
      return
    }
    let vigente = true
    productos
      .obtener(Number(preseleccionado))
      .then((p) => vigente && mostrar(p))
      .catch((e: unknown) => vigente && setError(mensajeDe(e)))
    return () => {
      vigente = false
    }
  }, [preseleccionado])

  const fecha = mesAnioAFecha(vencimiento)
  const cantidadValida = leerEntero(cantidad)
  const costoLeido = leerCosto(costo)
  const costoValido = costoLeido && 'valor' in costoLeido ? costoLeido.valor : null
  const listo =
    producto !== undefined &&
    fecha !== undefined &&
    cantidadValida !== null &&
    cantidadValida > 0 &&
    costoValido !== null &&
    costoValido >= 0

  // Al cambiar el lote o la fecha, la pregunta ya no va: vuelve el botón Guardar
  const conOtraFecha =
    rechazo?.lote === lote && rechazo.vencimiento === vencimiento ? rechazo.registrado : undefined

  /** @param decision lo que se eligió cuando el lote ya estaba registrado con otro vencimiento */
  async function guardar(decision?: { registrado: LoteRegistrado; corregir: boolean }) {
    if (!producto || fecha === undefined || cantidadValida === null || costoValido === null) {
      return
    }
    const corregir = decision?.corregir === true
    setOcupado(true)
    setError(null)
    setRechazo(undefined)
    try {
      const resultado = await movimientos.entrada({
        productoId: producto.id,
        numeroLote: lote.trim() === '' ? null : lote.trim(),
        fechaVencimiento: decision && !corregir ? decision.registrado.fechaVencimiento : fecha,
        cantidad: cantidadValida,
        costo: costoValido,
        corregirVencimiento: corregir,
      })
      const movimiento = resultado.movimientos[0]
      setRegistradas((anteriores) => [
        {
          producto: producto.nombre,
          lote: movimiento.numeroLote,
          vencimiento: movimiento.fechaVencimiento,
          cantidad: cantidadValida,
          costo: costoValido,
          stock: resultado.stockDisponible,
          corregido: corregir ? textoCorregido(decision.registrado) : null,
        },
        ...anteriores,
      ])
      setProducto(undefined) // listo para el siguiente producto
    } catch (e) {
      const registrado = e instanceof ErrorApi ? e.datos.loteRegistrado : undefined
      if (registrado) {
        setRechazo({ lote, vencimiento, registrado: registrado as LoteRegistrado })
      } else {
        setError(mensajeDe(e))
      }
    } finally {
      setOcupado(false)
    }
  }

  return (
    <div className="space-y-3">
      {error && <Aviso tipo="error">{error}</Aviso>}

      <div className="space-y-3 lg:grid lg:grid-cols-2 lg:items-start lg:gap-6 lg:space-y-0">
        <div className="lg:sticky lg:top-24">
          {!producto ? (
            <Tarjeta>
              <BuscadorProductos onElegir={(p) => elegir(p.id)} placeholder="¿Qué producto llegó?" autoFocus />
            </Tarjeta>
          ) : (
            <Tarjeta>
              <div className="flex items-start justify-between gap-3">
                <div className="min-w-0">
                  <h2 className="font-semibold leading-snug">{producto.nombre}</h2>
                  <p className="text-sm text-slate-500">{unir(' · ', producto.presentacion, producto.marca)}</p>
                  <p className="text-sm text-slate-500">Hay {producto.stockDisponible} disponibles</p>
                </div>
                <Boton variante="texto" className="min-h-10 shrink-0 px-2" onClick={() => setProducto(undefined)}>
                  Cambiar
                </Boton>
              </div>

              {producto.ultimoLote && !producto.ultimoLote.vencido && (
                <div className="mt-3 flex flex-wrap items-center justify-between gap-2 rounded-xl bg-slate-50 p-3">
                  <p className="min-w-0 text-sm text-slate-700">
                    Lote de la última compra:{' '}
                    <strong>
                      {unir(
                        ' · ',
                        producto.ultimoLote.numeroLote ?? 'sin número',
                        producto.ultimoLote.fechaVencimiento
                          ? `vence ${mesAnio(producto.ultimoLote.fechaVencimiento)}`
                          : null,
                      )}
                    </strong>
                  </p>
                  <Boton
                    variante="secundario"
                    className="min-h-10 shrink-0 px-3 text-sm"
                    onClick={() => {
                      const ultimo = producto.ultimoLote
                      if (ultimo) {
                        setLote(ultimo.numeroLote ?? '')
                        setVencimiento(mesAnio(ultimo.fechaVencimiento))
                      }
                    }}
                  >
                    Usar este lote
                  </Boton>
                </div>
              )}

              <form
                className="mt-4 space-y-3"
                onSubmit={(e) => {
                  e.preventDefault()
                  void guardar()
                }}
              >
                <div className="grid grid-cols-2 gap-3">
                  <Campo
                    etiqueta="N° de lote"
                    autoCapitalize="characters"
                    autoComplete="off"
                    autoCorrect="off"
                    value={lote}
                    onChange={(e) => setLote(e.target.value)}
                    ayuda="Vacío si no tiene"
                  />
                  <CampoMesAnio
                    valor={vencimiento}
                    onCambio={setVencimiento}
                    error={fecha === undefined ? 'Escribe mes y año: 03/2027' : undefined}
                    dudoso={conOtraFecha !== undefined}
                  />
                </div>
                <div className="grid grid-cols-2 gap-3">
                  <Campo
                    etiqueta={`Cantidad (${producto.unidadMedida.toLowerCase()})`}
                    inputMode="numeric"
                    autoComplete="off"
                    value={cantidad}
                    onChange={(e) => setCantidad(e.target.value.replace(/\D/g, ''))}
                  />
                  <CampoCosto
                    valor={costo}
                    onCambio={setCosto}
                    unidad={producto.unidadMedida.toLowerCase()}
                    ayuda={
                      producto.costo === null
                        ? 'Aún no tiene costo: escríbelo de la boleta'
                        : `Último: ${dinero(producto.costo)}. Cámbialo si varió`
                    }
                  />
                </div>
                {conOtraFecha && listo ? (
                  <VencimientoDistinto
                    registrado={conOtraFecha}
                    nuevo={fecha}
                    onElegir={(corregir) => void guardar({ registrado: conOtraFecha, corregir })}
                  />
                ) : (
                  <Boton type="submit" ancho disabled={!listo || ocupado}>
                    {ocupado ? 'Guardando…' : 'Guardar y siguiente'}
                  </Boton>
                )}
              </form>
            </Tarjeta>
          )}
        </div>

        {registradas.length > 0 && (
          <section>
            <h2 className="mb-2 mt-4 text-sm font-semibold uppercase tracking-wide text-slate-500 lg:mt-0">
              Ingresado ahora ({registradas.length})
            </h2>
            <ul className="space-y-2">
              {registradas.map((r, i) => (
                <li key={registradas.length - i} className="rounded-2xl border border-emerald-200 bg-emerald-50 p-3">
                  <div className="flex items-start justify-between gap-3">
                    <span className="min-w-0">
                      <span className="block font-medium leading-snug">{r.producto}</span>
                      <span className="block text-sm text-slate-600">
                        {unir(
                          ' · ',
                          r.lote ? `Lote ${r.lote}` : 'Sin lote',
                          r.vencimiento ? `vence ${mesAnio(r.vencimiento)}` : null,
                          `${dinero(r.costo)} c/u`,
                        )}
                      </span>
                      {r.corregido && (
                        <span className="mt-1 block text-sm font-semibold text-emerald-700">✓ {r.corregido}</span>
                      )}
                    </span>
                    <span className="shrink-0 text-right">
                      <span className="block text-lg font-bold text-emerald-800">+{r.cantidad}</span>
                      <span className="block text-xs text-slate-600">ahora hay {r.stock}</span>
                    </span>
                  </div>
                </li>
              ))}
            </ul>
          </section>
        )}
      </div>
    </div>
  )
}

import { useEffect, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { mensajeDe } from '../api/http'
import { categorias, productos } from '../api/recursos'
import type { ProductoResumen } from '../api/tipos'
import { Aviso, Boton, Buscador, Cargando, ESTILO_CAMPO, Vacio } from '../componentes/basicos'
import { AgregarAPorComprar, EtiquetaStock, ResumenStock } from '../componentes/dominio'
import { Pantalla } from '../componentes/Pantalla'
import { useCarga, useEnPorComprar, useRetardo } from '../hooks'
import { ordenarPorNombre, unir } from '../util/formato'

/** Productos adicionales cargados con "Ver más" para una búsqueda concreta. */
interface Extra {
  clave: string
  productos: ProductoResumen[]
  pagina: number
}

/**
 * Buscador "¿tengo esto?". La búsqueda vive en la URL (?buscar=jer+5ml): al volver
 * del detalle de un producto, la lista sigue donde estaba.
 */
export default function Inventario() {
  const [params, setParams] = useSearchParams()
  const navegar = useNavigate()
  const [texto, setTexto] = useState(params.get('buscar') ?? '')
  const categoriaId = params.get('categoria') ? Number(params.get('categoria')) : null
  const buscado = useRetardo(texto.trim())
  const clave = `${buscado}|${categoriaId ?? ''}`

  const primera = useCarga(() => productos.buscar(buscado, { categoriaId, pagina: 0 }), clave)
  const enPorComprar = useEnPorComprar()
  const listaCategorias = useCarga(() => categorias.listar())

  const [extra, setExtra] = useState<Extra>()
  const [cargandoMas, setCargandoMas] = useState(false)
  const [errorMas, setErrorMas] = useState<string | null>(null)

  // Refleja la búsqueda en la URL
  useEffect(() => {
    setParams(
      (actual) => {
        const nuevos = new URLSearchParams(actual)
        if (buscado) {
          nuevos.set('buscar', buscado)
        } else {
          nuevos.delete('buscar')
        }
        return nuevos
      },
      { replace: true },
    )
  }, [buscado, setParams])

  // Lo cargado con "Ver más" solo vale para la búsqueda en la que se pidió
  const mas = extra?.clave === clave && !primera.cargando ? extra : undefined
  const lista = [...(primera.datos?.contenido ?? []), ...(mas?.productos ?? [])]
  const total = primera.datos?.totalElementos ?? 0
  const error = primera.error ?? errorMas

  async function verMas() {
    setCargandoMas(true)
    setErrorMas(null)
    try {
      const pagina = (mas?.pagina ?? 0) + 1
      const r = await productos.buscar(buscado, { categoriaId, pagina })
      setExtra({ clave, productos: [...(mas?.productos ?? []), ...r.contenido], pagina })
    } catch (e) {
      setErrorMas(mensajeDe(e))
    } finally {
      setCargandoMas(false)
    }
  }

  function elegirCategoria(valor: string) {
    setParams(
      (actual) => {
        const nuevos = new URLSearchParams(actual)
        if (valor) {
          nuevos.set('categoria', valor)
        } else {
          nuevos.delete('categoria')
        }
        return nuevos
      },
      { replace: true },
    )
  }

  return (
    <Pantalla
      titulo="Inventario"
      volver="/"
      ancho="amplio"
      accion={
        <Link
          to="/inventario/descargar"
          className="flex min-h-10 items-center gap-1 rounded-full px-3 text-sm font-semibold text-marca active:bg-slate-100 lg:hover:bg-slate-100"
        >
          <span aria-hidden="true">⬇</span> Descargar
        </Link>
      }
    >
      <div className="space-y-3">
        <div className="space-y-3 lg:grid lg:grid-cols-[minmax(0,1fr)_20rem] lg:gap-3 lg:space-y-0">
        <Buscador valor={texto} onCambio={setTexto} placeholder="Buscar: jer 5ml, guantes m…" autoFocus />
        <select
          aria-label="Categoría"
          className={ESTILO_CAMPO}
          value={categoriaId ?? ''}
          onChange={(e) => elegirCategoria(e.target.value)}
        >
          <option value="">Todas las categorías</option>
          {ordenarPorNombre(listaCategorias.datos ?? []).map((c) => (
            <option key={c.id} value={c.id}>
              {c.nombre}
            </option>
          ))}
        </select>
        </div>

        {error && <Aviso tipo="error">{error}</Aviso>}

        {!primera.error && (
          <p className="text-sm text-slate-500">
            {primera.cargando ? 'Buscando…' : `${total} ${total === 1 ? 'producto' : 'productos'}`}
          </p>
        )}

        {/* Celular: tarjetas */}
        <ul className="space-y-2 lg:hidden">
          {lista.map((p) => (
            <li key={p.id}>
              {/* El botón de Por comprar va fuera del enlace: tocar el resto de la tarjeta abre el producto */}
              <div className="flex items-center gap-3 rounded-2xl border border-slate-200 bg-white p-3">
                <Link to={`/inventario/${p.id}`} className="min-w-0 flex-1 self-stretch active:opacity-70">
                  <span className="block font-semibold leading-snug">{p.nombre}</span>
                  <span className="block text-sm text-slate-500">{unir(' · ', p.presentacion, p.marca)}</span>
                  {p.stockSeparado > 0 && (
                    <span className="mt-1 block text-sm text-slate-700">
                      <ResumenStock producto={p} />
                    </span>
                  )}
                </Link>
                <span className="flex shrink-0 flex-col items-end gap-1">
                  <Link to={`/inventario/${p.id}`} tabIndex={-1} className="flex flex-col items-end gap-1">
                    <span className="text-2xl font-bold leading-none">{p.stockDisponible}</span>
                    <EtiquetaStock estado={p.estadoStock} />
                  </Link>
                  <AgregarAPorComprar
                    productoId={p.id}
                    tamano="chico"
                    listo="✓ Agregado"
                    enPorComprar={enPorComprar.tiene(p.id)}
                    onAgregado={() => enPorComprar.marcar(p.id)}
                  />
                </span>
              </div>
            </li>
          ))}
        </ul>

        {/* PC: tabla, para ver muchos productos a la vez */}
        {lista.length > 0 && (
          <div className="hidden overflow-hidden rounded-2xl border border-slate-200 bg-white lg:block">
            <table className="w-full text-left">
              <thead className="bg-slate-50 text-sm text-slate-600">
                <tr>
                  <th className="px-4 py-3 font-semibold">Producto</th>
                  <th className="px-3 py-3 font-semibold">Presentación</th>
                  <th className="px-3 py-3 font-semibold">Marca</th>
                  <th className="px-3 py-3 text-right font-semibold">Disponible</th>
                  <th className="px-3 py-3 text-right font-semibold">Separado</th>
                  <th className="px-3 py-3 text-right font-semibold">Libre</th>
                  <th className="px-4 py-3 font-semibold">Estado</th>
                  <th className="px-4 py-3 font-semibold">Por comprar</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {lista.map((p) => (
                  <tr
                    key={p.id}
                    onClick={() => navegar(`/inventario/${p.id}`)}
                    className="cursor-pointer hover:bg-marca-claro/60"
                  >
                    <td className="px-4 py-3">
                      <Link to={`/inventario/${p.id}`} className="font-semibold leading-snug hover:underline">
                        {p.nombre}
                      </Link>
                      <div className="text-sm text-slate-500">{p.categoria}</div>
                    </td>
                    <td className="px-3 py-3 text-slate-700">{p.presentacion}</td>
                    <td className="px-3 py-3 text-slate-700">{p.marca}</td>
                    <td className="px-3 py-3 text-right text-xl font-bold">{p.stockDisponible}</td>
                    <td className="px-3 py-3 text-right text-slate-600">{p.stockSeparado || '—'}</td>
                    <td className="px-3 py-3 text-right font-semibold">{p.stockLibre}</td>
                    <td className="px-4 py-3">
                      <EtiquetaStock estado={p.estadoStock} />
                    </td>
                    <td className="px-4 py-3">
                      <AgregarAPorComprar
                        productoId={p.id}
                        tamano="chico"
                        enPorComprar={enPorComprar.tiene(p.id)}
                        onAgregado={() => enPorComprar.marcar(p.id)}
                      />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}

        {!primera.cargando && !primera.error && lista.length === 0 && (
          <Vacio>{buscado ? `No hay productos que coincidan con “${buscado}”.` : 'Aún no hay productos registrados.'}</Vacio>
        )}
        {cargandoMas && <Cargando />}
        {!primera.cargando && !cargandoMas && lista.length < total && (
          <div className="lg:mx-auto lg:max-w-xs">
            <Boton variante="secundario" ancho onClick={verMas}>
              Ver más
            </Boton>
          </div>
        )}
      </div>
    </Pantalla>
  )
}

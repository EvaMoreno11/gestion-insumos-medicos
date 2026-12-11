import { useEffect, useState } from 'react'
import { useNavigate, useParams } from 'react-router'
import { mensajeDe } from '../api/http'
import { facturacion, rutas } from '../api/recursos'
import type { EleccionFactura, PropuestaFactura, TipoComprobante } from '../api/tipos'
import { Aviso, Boton, Campo, Cargando, Etiqueta, Tarjeta } from '../componentes/basicos'
import { Pantalla } from '../componentes/Pantalla'
import { useVisorPdf } from '../componentes/useVisorPdf'
import { dinero, fechaDia, hoyLocal, sumarDias } from '../util/formato'

/** Productos que se ven sin tocar "y N productos más". */
const A_LA_VISTA = 2

/** Revisar y emitir la factura o boleta de un pedido despachado. */
export default function Facturar() {
  const id = Number(useParams().id)
  const navegar = useNavigate()
  const volver = `/pedidos/${id}`
  const [propuesta, setPropuesta] = useState<PropuestaFactura>()
  const [tipo, setTipo] = useState<TipoComprobante>('FACTURA')
  const [documento, setDocumento] = useState('')
  const [nombre, setNombre] = useState('')
  const [direccion, setDireccion] = useState('')
  const [editando, setEditando] = useState(false)
  const [credito, setCredito] = useState(false)
  const [vence, setVence] = useState('')
  const [todos, setTodos] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [ocupado, setOcupado] = useState(false)
  const [preparando, setPreparando] = useState(false)
  const visorPdf = useVisorPdf()

  useEffect(() => {
    let vigente = true
    facturacion
      .propuesta(id)
      .then((p) => {
        if (!vigente) {
          return
        }
        setPropuesta(p)
        setTipo(p.tipo)
        setDocumento(p.documento ?? '')
        setNombre(p.nombre)
        setDireccion(p.direccion ?? '')
        setCredito(p.vence !== null)
        setVence(p.vence ?? sumarDias(hoyLocal(), 30))
        // Sin RUC no hay factura: se abre para escribirlo
        setEditando(p.tipo === 'FACTURA' && !/^\d{11}$/.test(p.documento ?? ''))
      })
      .catch((e: unknown) => vigente && setError(mensajeDe(e)))
    return () => {
      vigente = false
    }
  }, [id])

  if (!propuesta) {
    return (
      <Pantalla titulo="Facturar" volver={volver}>
        {error ? <Aviso tipo="error">{error}</Aviso> : <Cargando />}
      </Pantalla>
    )
  }

  const factura = tipo === 'FACTURA'
  const nombreDoc = factura ? 'factura' : 'boleta'
  const etiquetaDocumento = documento.length === 8 ? 'DNI' : documento.length === 11 ? 'RUC' : 'RUC o DNI'
  const plazoPropuesto = propuesta.vence !== null && vence === propuesta.vence
  const lineas = todos ? propuesta.lineas : propuesta.lineas.slice(0, A_LA_VISTA)
  const ocultas = propuesta.lineas.length - lineas.length

  const eleccion = (): EleccionFactura => ({
    tipo,
    documento: documento.trim() || null,
    nombre: nombre.trim() || null,
    direccion: direccion.trim() || null,
    vence: factura && credito ? vence : null,
  })

  async function verVistaPrevia() {
    if (!propuesta) {
      return
    }
    setPreparando(true)
    setError(null)
    try {
      await visorPdf.abrir(rutas.vistaPrevia(id, eleccion()), `vista-previa-${propuesta.nota}.pdf`, 'Vista previa', {
        esperar: true,
      })
    } catch (e) {
      setError(mensajeDe(e))
    } finally {
      setPreparando(false)
    }
  }

  async function emitir() {
    if (!propuesta) {
      return
    }
    const texto = `¿Emitir la ${nombreDoc} por ${dinero(propuesta.total)}? Se envía a SUNAT y después ya no se puede corregir el pedido.${
      propuesta.ambiente === 'PRUEBAS' ? ' (Es de prueba: no tiene valor legal.)' : ''
    }`
    if (!window.confirm(texto)) {
      return
    }
    setOcupado(true)
    setError(null)
    try {
      await facturacion.emitir(id, { ...eleccion(), total: propuesta.total })
      navegar(volver, { replace: true })
    } catch (e) {
      setError(mensajeDe(e))
      setOcupado(false)
    }
  }

  return (
    <Pantalla
      titulo="Facturar"
      volver={volver}
      pie={
        <div>
          <div className="flex justify-between text-sm text-slate-500">
            <span>Valor de venta</span>
            <span>{dinero(propuesta.gravada)}</span>
          </div>
          <div className="flex justify-between text-sm text-slate-500">
            <span>IGV (18 %)</span>
            <span>{dinero(propuesta.igv)}</span>
          </div>
          <div className="mt-1 flex items-end justify-between">
            <span className="text-lg font-semibold">Total</span>
            <span className="text-2xl font-bold leading-none">{dinero(propuesta.total)}</span>
          </div>
          <Boton
            variante="secundario"
            ancho
            className="mt-3"
            disabled={ocupado || preparando}
            onClick={() => void verVistaPrevia()}
          >
            {preparando ? 'Preparando vista previa…' : 'Ver vista previa'}
          </Boton>
          <Boton ancho className="mt-2" disabled={ocupado} onClick={() => void emitir()}>
            {ocupado ? 'Enviando a SUNAT…' : `Emitir ${nombreDoc}`}
          </Boton>
        </div>
      }
    >
      <div className="space-y-3">
        {error && <Aviso tipo="error">{error}</Aviso>}
        {propuesta.ambiente === 'PRUEBAS' && (
          <div className="flex justify-center">
            <Etiqueta color="gris">Prueba: sin valor legal</Etiqueta>
          </div>
        )}

        <div className="grid grid-cols-2 gap-2" role="radiogroup" aria-label="Comprobante">
          {(['FACTURA', 'BOLETA'] as const).map((t) => (
            <button
              key={t}
              type="button"
              role="radio"
              aria-checked={tipo === t}
              onClick={() => setTipo(t)}
              className={`min-h-12 rounded-xl border-2 font-semibold ${
                tipo === t ? 'border-marca bg-marca-claro text-marca' : 'border-slate-200 bg-white text-slate-700'
              }`}
            >
              {t === 'FACTURA' ? 'Factura' : 'Boleta'}
            </button>
          ))}
        </div>

        <Tarjeta>
          <div className="flex items-start justify-between gap-3">
            <h2 className="text-xs uppercase tracking-wide text-slate-500">Cliente</h2>
            <Boton variante="texto" className="-mt-2 min-h-10 px-2" onClick={() => setEditando(!editando)}>
              {editando ? 'Listo' : 'Editar'}
            </Boton>
          </div>
          {editando ? (
            <div className="space-y-3">
              <Campo
                etiqueta={factura ? 'RUC' : 'DNI o RUC (opcional hasta S/ 700)'}
                inputMode="numeric"
                value={documento}
                onChange={(e) => setDocumento(e.target.value.replace(/\D/g, '').slice(0, 11))}
              />
              <Campo
                etiqueta={factura ? 'Razón social' : 'Nombre'}
                value={nombre}
                onChange={(e) => setNombre(e.target.value)}
              />
              <Campo
                etiqueta="Dirección"
                ayuda={propuesta.local ? `Local: ${propuesta.local}` : undefined}
                value={direccion}
                onChange={(e) => setDireccion(e.target.value)}
              />
            </div>
          ) : (
            <div>
              <p className="font-semibold leading-snug">{nombre || 'Sin nombre'}</p>
              {documento && (
                <p className="text-sm text-slate-500">
                  {etiquetaDocumento} {documento}
                </p>
              )}
              {propuesta.local && <p className="text-sm text-slate-500">Local: {propuesta.local}</p>}
              {direccion && <p className="text-sm text-slate-500">{direccion}</p>}
            </div>
          )}
        </Tarjeta>

        {factura && (
          <Tarjeta>
            <h2 className="mb-2 text-xs uppercase tracking-wide text-slate-500">Forma de pago</h2>
            <div className="grid grid-cols-2 gap-2" role="radiogroup" aria-label="Forma de pago">
              {[false, true].map((c) => (
                <button
                  key={String(c)}
                  type="button"
                  role="radio"
                  aria-checked={credito === c}
                  onClick={() => setCredito(c)}
                  className={`min-h-12 rounded-xl border-2 font-semibold ${
                    credito === c ? 'border-marca bg-marca-claro text-marca' : 'border-slate-200 bg-white text-slate-700'
                  }`}
                >
                  {c ? 'Crédito' : 'Contado'}
                </button>
              ))}
            </div>
            {credito &&
              (plazoPropuesto ? (
                <p className="mt-2 text-sm text-slate-600">
                  {propuesta.plazoDias} días · vence el {fechaDia(vence)}
                </p>
              ) : (
                <div className="mt-3">
                  <Campo
                    etiqueta="Vence el"
                    type="date"
                    min={sumarDias(hoyLocal(), 1)}
                    value={vence}
                    onChange={(e) => setVence(e.target.value)}
                  />
                </div>
              ))}
          </Tarjeta>
        )}

        <Tarjeta>
          <ul className="divide-y divide-slate-100">
            {lineas.map((l, i) => (
              <li key={i} className="py-2 first:pt-0 last:pb-0">
                <p className="whitespace-pre-line text-sm font-medium leading-snug [&::first-line]:font-semibold">
                  {l.descripcion}
                </p>
                <div className="flex justify-between text-sm text-slate-600">
                  <span>
                    {l.cantidad} {l.unidad} × {l.precio.toFixed(2)}
                  </span>
                  <span>{l.total.toFixed(2)}</span>
                </div>
              </li>
            ))}
          </ul>
          {ocultas > 0 && (
            <Boton variante="texto" className="mt-1 min-h-10 px-1 text-sm" onClick={() => setTodos(true)}>
              y {ocultas} {ocultas === 1 ? 'producto' : 'productos'} más
            </Boton>
          )}
        </Tarjeta>
      </div>
      {visorPdf.visor}
    </Pantalla>
  )
}

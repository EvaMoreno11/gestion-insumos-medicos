import { useState } from 'react'
import { Link } from 'react-router'
import { mensajeDe } from '../api/http'
import { facturacion } from '../api/recursos'
import type { ComprobanteEnLista } from '../api/tipos'
import { Aviso, Boton, Buscador, Etiqueta, EstadoCarga, Tarjeta, Vacio } from '../componentes/basicos'
import { HojaInferior } from '../componentes/HojaInferior'
import { Pantalla } from '../componentes/Pantalla'
import { SelectorPeriodo } from '../componentes/resumen'
import { useBusquedaEnUrl, useListaConVerMas, usePeriodo } from '../hooks'
import { compartirODescargar } from '../util/archivos'
import { ESTADOS, fechasDelPeriodo, nombreDelPeriodo, nombreDelZip } from '../util/facturas'
import { diaLocal, dinero, hoyLocal, mesCorto, unir } from '../util/formato'

/**
 * Las facturas, boletas y notas de crédito emitidas en un periodo, con lo facturado y su IGV. Desde aquí se descarga
 * el .zip para el contador.
 */
export default function Facturas() {
  const [consulta, cambiarPeriodo] = usePeriodo()
  const { texto, setTexto, buscado } = useBusquedaEnUrl()
  const { desde, hasta } = fechasDelPeriodo(consulta, hoyLocal())
  const { datos, cargando, error, lista, verMas, cargandoMas, errorMas } = useListaConVerMas(
    (pagina) => facturacion.listar({ desde, hasta, buscar: buscado || undefined, pagina }),
    `${desde}|${hasta}|${buscado}`,
    (r) => r.comprobantes.contenido,
  )
  const [descargar, setDescargar] = useState(false)
  const total = datos?.comprobantes.totalElementos ?? 0

  return (
    <Pantalla
      titulo="Facturas"
      ancho="amplio"
      pie={
        <Boton variante="secundario" ancho disabled={!datos} onClick={() => setDescargar(true)}>
          Descargar
        </Boton>
      }
    >
      <div className="space-y-3">
        <SelectorPeriodo consulta={consulta} onCambio={cambiarPeriodo} conAnio={false} />
        <div className="lg:max-w-xl">
          <Buscador valor={texto} onCambio={setTexto} placeholder="Buscar cliente, RUC o número" />
        </div>
        <EstadoCarga cargando={cargando} error={error} hayDatos={datos !== undefined}>
          {datos && (
            <div className="space-y-3">
              <Tarjeta className="lg:max-w-xl">
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <p className="text-xs uppercase tracking-wide text-slate-500">Facturado</p>
                    <p className="text-2xl font-bold">{dinero(datos.total)}</p>
                  </div>
                  <div className="text-right">
                    <p className="text-xs uppercase tracking-wide text-slate-500">IGV</p>
                    <p className="text-2xl font-bold">{dinero(datos.igv)}</p>
                  </div>
                </div>
                <div className="mt-1 flex items-center justify-between gap-2">
                  <p className="text-sm text-slate-500">Ya descuenta las notas de crédito</p>
                  {datos.ambiente === 'PRUEBAS' && <Etiqueta color="gris">Prueba</Etiqueta>}
                </div>
              </Tarjeta>

              {total === 0 && (
                <Vacio>
                  {buscado
                    ? 'No hay comprobantes con esa búsqueda.'
                    : `No hay comprobantes en ${nombreDelPeriodo(desde, hasta)}.`}
                </Vacio>
              )}
              <ul className="space-y-2 lg:grid lg:grid-cols-2 lg:gap-3 lg:space-y-0">
                {lista.map((c) => (
                  <li key={c.id}>
                    <FilaComprobante comprobante={c} />
                  </li>
                ))}
              </ul>
              {errorMas && <Aviso tipo="error">{errorMas}</Aviso>}
              {lista.length < total && (
                <Boton variante="secundario" ancho disabled={cargandoMas} onClick={() => void verMas()}>
                  {cargandoMas ? 'Cargando…' : `Ver más (${total - lista.length} más)`}
                </Boton>
              )}
            </div>
          )}
        </EstadoCarga>
      </div>
      {descargar && (
        <Descargar
          desde={desde}
          hasta={hasta}
          cantidad={buscado ? null : total}
          onCerrar={() => setDescargar(false)}
        />
      )}
    </Pantalla>
  )
}

/** "2026-12-09T15:05:00Z" → "9 dic" (en la hora del dispositivo). */
function diaDeLista(instante: string): string {
  const fecha = new Date(instante)
  return `${fecha.getDate()} ${mesCorto(diaLocal(fecha))}`
}

function FilaComprobante({ comprobante: c }: { comprobante: ComprobanteEnLista }) {
  const notaCredito = c.tipo === 'NOTA_CREDITO'
  const anulada = c.anuladoCon !== null
  const rechazada = c.estado === 'RECHAZADO'
  return (
    <Link
      to={`/pedidos/${c.pedidoId}?desde=facturas`}
      className="block rounded-2xl border border-slate-200 bg-white p-3 active:bg-slate-50"
    >
      <div className="flex items-start justify-between gap-3">
        <span className="min-w-0">
          <span className={`block font-semibold ${anulada ? 'text-slate-400 line-through' : ''}`}>{c.numero}</span>
          {notaCredito && <span className="block text-sm text-slate-500">Nota de crédito · anula {c.modifica}</span>}
          <span className="block text-sm break-words text-slate-500">{unir(' · ', c.cliente, diaDeLista(c.emitidoEn))}</span>
        </span>
        <span className="flex shrink-0 flex-col items-end gap-1">
          <span
            className={`font-bold ${rechazada ? 'text-slate-400 line-through' : notaCredito ? 'text-red-700' : ''}`}
          >
            {notaCredito ? `−${dinero(c.total)}` : dinero(c.total)}
          </span>
          {anulada ? (
            <Etiqueta color="gris">Anulada</Etiqueta>
          ) : (
            <Etiqueta color={ESTADOS[c.estado].color}>{ESTADOS[c.estado].texto}</Etiqueta>
          )}
        </span>
      </div>
    </Link>
  )
}

/** Qué trae el .zip y el botón para bajarlo (en el celular, para compartirlo). */
function Descargar({
  desde,
  hasta,
  cantidad,
  onCerrar,
}: {
  desde: string
  hasta: string
  /** Cuántos comprobantes hay; null si se está buscando (el .zip trae todos los del periodo) */
  cantidad: number | null
  onCerrar: () => void
}) {
  const [ocupado, setOcupado] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function bajar() {
    setOcupado(true)
    setError(null)
    try {
      await compartirODescargar(await facturacion.descargar(desde, hasta), nombreDelZip(desde, hasta))
      onCerrar()
    } catch (e) {
      setError(mensajeDe(e))
      setOcupado(false)
    }
  }

  const partes = [
    {
      nombre: 'Registro de ventas.xlsx',
      detalle:
        'Una fila por comprobante: fecha, tipo, número, cliente, RUC o DNI, valor de venta, IGV, total, estado y a qué factura anula cada nota de crédito',
    },
    { nombre: 'PDF/', detalle: 'La representación impresa de cada uno' },
    { nombre: 'XML/', detalle: 'El archivo firmado que se envió a SUNAT' },
    { nombre: 'Constancias/', detalle: 'La respuesta de SUNAT (CDR) de cada uno' },
  ]

  return (
    <HojaInferior titulo={`Descargar ${nombreDelPeriodo(desde, hasta)}`} onCerrar={() => !ocupado && onCerrar()}>
      <p className="mt-1 text-slate-600">Un archivo .zip con:</p>
      <ul className="mt-2 divide-y divide-slate-100 rounded-xl border border-slate-200 px-3 text-sm">
        {partes.map((p) => (
          <li key={p.nombre} className="py-2">
            <span className="block font-semibold">{p.nombre}</span>
            <span className="block text-slate-500">{p.detalle}</span>
          </li>
        ))}
      </ul>
      {cantidad !== null && (
        <p className="mt-2 text-sm text-slate-500">
          {cantidad} {cantidad === 1 ? 'comprobante' : 'comprobantes'}
        </p>
      )}
      {error && (
        <div className="mt-3">
          <Aviso tipo="error">{error}</Aviso>
        </div>
      )}
      <div className="mt-4 flex gap-2">
        <Boton variante="secundario" className="flex-1" disabled={ocupado} onClick={onCerrar}>
          Cancelar
        </Boton>
        <Boton className="flex-1" disabled={ocupado} onClick={() => void bajar()}>
          {ocupado ? 'Preparando…' : 'Descargar'}
        </Boton>
      </div>
    </HojaInferior>
  )
}

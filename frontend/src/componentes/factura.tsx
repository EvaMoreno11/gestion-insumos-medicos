import { useState } from 'react'
import { useNavigate } from 'react-router'
import { mensajeDe } from '../api/http'
import { facturacion, rutas } from '../api/recursos'
import type { Comprobante, EstadoComprobante, FacturacionDelPedido, Pedido } from '../api/tipos'
import { dinero, fechaCorta, hora } from '../util/formato'
import { Aviso, Boton, Etiqueta, Tarjeta } from './basicos'
import { useVisorPdf } from './useVisorPdf'

const ESTADOS: Record<EstadoComprobante, { texto: string; color: 'verde' | 'ambar' | 'rojo' }> = {
  ACEPTADO: { texto: 'Aceptada', color: 'verde' },
  POR_ENVIAR: { texto: 'Por enviar', color: 'ambar' },
  RECHAZADO: { texto: 'Rechazada', color: 'rojo' },
}

/** La factura o boleta de un pedido despachado: facturarlo, verla y, si SUNAT no respondió, enviarla de nuevo. */
export function TarjetaFactura({
  pedido,
  facturacion: datos,
  onCambio,
}: {
  pedido: Pedido
  facturacion: FacturacionDelPedido
  onCambio: () => Promise<void>
}) {
  const navegar = useNavigate()
  const visorPdf = useVisorPdf()
  const [ocupado, setOcupado] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const comprobante = datos.comprobante
  const prueba = datos.ambiente === 'PRUEBAS'

  async function hacer(accion: () => Promise<unknown>) {
    setOcupado(true)
    setError(null)
    try {
      await accion()
    } catch (e) {
      setError(mensajeDe(e))
    } finally {
      setOcupado(false)
    }
  }

  const facturar = () => navegar(`/pedidos/${pedido.id}/facturar`)
  const ver = (c: Comprobante) =>
    hacer(() => visorPdf.abrir(rutas.comprobante(c.id), `${c.numero}.pdf`, c.numero))
  const titulo = comprobante?.tipo === 'BOLETA' ? 'Boleta' : 'Factura'

  return (
    <Tarjeta
      className={
        comprobante?.estado === 'POR_ENVIAR'
          ? 'border-2 border-amber-300'
          : comprobante?.estado === 'ACEPTADO'
            ? 'border-2 border-emerald-300'
            : ''
      }
    >
      <div className="flex items-start justify-between gap-3">
        <div className="min-w-0">
          <h2 className="text-xs uppercase tracking-wide text-slate-500">{titulo}</h2>
          {comprobante ? (
            <>
              <p className="text-xl font-bold">{comprobante.numero}</p>
              <p className="text-sm text-slate-600">
                {fechaCorta(comprobante.emitidoEn)}, {hora(comprobante.emitidoEn)} · {dinero(comprobante.total)}
              </p>
            </>
          ) : (
            <p className="text-xl font-bold">Sin facturar</p>
          )}
        </div>
        <div className="flex shrink-0 flex-col items-end gap-1">
          {comprobante && (
            <Etiqueta color={ESTADOS[comprobante.estado].color}>{ESTADOS[comprobante.estado].texto}</Etiqueta>
          )}
          {prueba && <Etiqueta color="gris">Prueba</Etiqueta>}
        </div>
      </div>

      {comprobante?.mensaje && (
        <p
          className={`mt-2 whitespace-pre-line text-sm ${
            comprobante.estado === 'ACEPTADO' ? 'text-slate-600' : 'text-amber-800'
          }`}
        >
          {comprobante.estado === 'POR_ENVIAR'
            ? `${comprobante.mensaje}. La app volverá a enviarla sola.`
            : comprobante.mensaje}
        </p>
      )}
      {error && (
        <div className="mt-3">
          <Aviso tipo="error">{error}</Aviso>
        </div>
      )}

      <div className="mt-3 flex gap-2">
        {!comprobante && (
          <Boton className="flex-1" disabled={ocupado} onClick={facturar}>
            Facturar
          </Boton>
        )}
        {comprobante?.estado === 'POR_ENVIAR' && (
          <Boton
            className="flex-1"
            disabled={ocupado}
            onClick={() =>
              void hacer(async () => {
                await facturacion.enviar(comprobante.id)
                await onCambio()
              })
            }
          >
            {ocupado ? 'Enviando…' : 'Enviar ahora'}
          </Boton>
        )}
        {comprobante && comprobante.estado !== 'RECHAZADO' && (
          <Boton
            variante={comprobante.estado === 'ACEPTADO' ? 'primario' : 'secundario'}
            className="flex-1"
            disabled={ocupado}
            onClick={() => void ver(comprobante)}
          >
            Ver {titulo.toLowerCase()}
          </Boton>
        )}
        {comprobante?.estado === 'RECHAZADO' && (
          <Boton className="flex-1" disabled={ocupado} onClick={facturar}>
            Facturar de nuevo
          </Boton>
        )}
      </div>
      {visorPdf.visor}
    </Tarjeta>
  )
}

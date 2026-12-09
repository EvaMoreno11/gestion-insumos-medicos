import { useState, type ReactNode } from 'react'
import { useNavigate } from 'react-router'
import { mensajeDe } from '../api/http'
import { facturacion, rutas } from '../api/recursos'
import type { Comprobante, FacturacionDelPedido, Pedido } from '../api/tipos'
import { ESTADOS } from '../util/facturas'
import { dinero, fechaCorta, hora } from '../util/formato'
import { Aviso, Boton, Campo, Etiqueta, Tarjeta } from './basicos'
import { HojaInferior } from './HojaInferior'
import { useVisorPdf } from './useVisorPdf'

/** Lo que dice SUNAT de un comprobante; si aún no responde, que la app lo vuelve a enviar sola. */
function MensajeSunat({ comprobante }: { comprobante: Comprobante }) {
  if (!comprobante.mensaje) {
    return null
  }
  return (
    <p
      className={`mt-2 whitespace-pre-line text-sm ${
        comprobante.estado === 'ACEPTADO' ? 'text-slate-600' : 'text-amber-800'
      }`}
    >
      {comprobante.estado === 'POR_ENVIAR'
        ? `${comprobante.mensaje}. La app volverá a enviarla sola.`
        : comprobante.mensaje}
    </p>
  )
}

/**
 * La factura o boleta de un pedido despachado: facturarlo, verla, enviarla de nuevo si SUNAT no respondió y
 * anularla con una nota de crédito (después se puede facturar de nuevo).
 */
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
  const [anulando, setAnulando] = useState(false)
  const comprobante = datos.comprobante
  const nota = comprobante ? datos.notaCredito : null
  const anulada = nota?.estado === 'ACEPTADO'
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
  const enviar = (c: Comprobante) =>
    hacer(async () => {
      await facturacion.enviar(c.id)
      await onCambio()
    })
  const titulo = comprobante?.tipo === 'BOLETA' ? 'Boleta' : 'Factura'
  const botonVer = (c: Comprobante, variante: 'primario' | 'secundario') => (
    <Boton variante={variante} className="flex-1" disabled={ocupado} onClick={() => void ver(c)}>
      {c.tipo === 'NOTA_CREDITO' ? 'Ver nota de crédito' : `Ver ${titulo.toLowerCase()}`}
    </Boton>
  )

  let botones: ReactNode
  if (!comprobante) {
    botones = (
      <Boton className="flex-1" disabled={ocupado} onClick={facturar}>
        Facturar
      </Boton>
    )
  } else if (comprobante.estado === 'RECHAZADO') {
    botones = (
      <Boton className="flex-1" disabled={ocupado} onClick={facturar}>
        Facturar de nuevo
      </Boton>
    )
  } else if (comprobante.estado === 'POR_ENVIAR') {
    botones = (
      <>
        <Boton className="flex-1" disabled={ocupado} onClick={() => void enviar(comprobante)}>
          {ocupado ? 'Enviando…' : 'Enviar ahora'}
        </Boton>
        {botonVer(comprobante, 'secundario')}
      </>
    )
  } else if (nota && nota.estado !== 'RECHAZADO') {
    // Anulada, o anulándose: la nota de crédito espera a SUNAT
    botones = (
      <div className="flex-1 space-y-2">
        <div className="flex gap-2">
          {botonVer(comprobante, 'secundario')}
          {botonVer(nota, 'secundario')}
        </div>
        {anulada ? (
          <Boton ancho disabled={ocupado} onClick={facturar}>
            Facturar de nuevo
          </Boton>
        ) : (
          <Boton ancho disabled={ocupado} onClick={() => void enviar(nota)}>
            {ocupado ? 'Enviando…' : 'Enviar ahora'}
          </Boton>
        )}
      </div>
    )
  } else {
    botones = (
      <>
        {botonVer(comprobante, 'primario')}
        <Boton variante="secundario" className="flex-1" disabled={ocupado} onClick={() => setAnulando(true)}>
          Anular
        </Boton>
      </>
    )
  }

  return (
    <Tarjeta
      className={
        anulada
          ? ''
          : comprobante?.estado === 'POR_ENVIAR' || nota?.estado === 'POR_ENVIAR'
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
              <p className={`text-xl font-bold ${anulada ? 'text-slate-400 line-through' : ''}`}>{comprobante.numero}</p>
              <p className="text-sm text-slate-600">
                {fechaCorta(comprobante.emitidoEn)}, {hora(comprobante.emitidoEn)} · {dinero(comprobante.total)}
              </p>
            </>
          ) : (
            <p className="text-xl font-bold">Sin facturar</p>
          )}
        </div>
        <div className="flex shrink-0 flex-col items-end gap-1">
          {comprobante &&
            (anulada ? (
              <Etiqueta color="gris">Anulada</Etiqueta>
            ) : (
              <Etiqueta color={ESTADOS[comprobante.estado].color}>{ESTADOS[comprobante.estado].texto}</Etiqueta>
            ))}
          {prueba && <Etiqueta color="gris">Prueba</Etiqueta>}
        </div>
      </div>
      {comprobante && <MensajeSunat comprobante={comprobante} />}

      {nota && (
        <div className="mt-3 border-t border-slate-200 pt-3">
          <div className="flex items-start justify-between gap-3">
            <div className="min-w-0">
              <h3 className="text-xs uppercase tracking-wide text-slate-500">Nota de crédito</h3>
              <p className="font-bold">{nota.numero}</p>
              <p className="text-sm text-slate-600">
                {fechaCorta(nota.emitidoEn)}, {hora(nota.emitidoEn)} · {dinero(nota.total)}
              </p>
              {nota.motivo && <p className="text-sm break-words text-slate-600">{nota.motivo}</p>}
            </div>
            <Etiqueta color={ESTADOS[nota.estado].color}>{ESTADOS[nota.estado].texto}</Etiqueta>
          </div>
          <MensajeSunat comprobante={nota} />
        </div>
      )}

      {error && (
        <div className="mt-3">
          <Aviso tipo="error">{error}</Aviso>
        </div>
      )}
      <div className="mt-3 flex gap-2">{botones}</div>

      {anulando && comprobante && (
        <HojaAnular
          comprobante={comprobante}
          titulo={`Anular la ${titulo.toLowerCase()} ${comprobante.numero}`}
          boton="Emitir nota de crédito"
          grave
          onCancelar={() => setAnulando(false)}
          onAnulada={async () => {
            setAnulando(false)
            await onCambio()
          }}
        >
          <p className="mt-2 text-slate-700">
            Se emite una nota de crédito por <strong>{dinero(comprobante.total)}</strong>. La {titulo.toLowerCase()}{' '}
            queda anulada y la nota de pedido se puede corregir y facturar de nuevo.
          </p>
        </HojaAnular>
      )}
      {visorPdf.visor}
    </Tarjeta>
  )
}

/**
 * Pide el motivo y emite la nota de crédito que anula el comprobante por el total. `onAnulada` recibe la nota de
 * crédito: si SUNAT no respondió o la rechazó, el comprobante sigue valiendo.
 */
export function HojaAnular({
  comprobante,
  titulo,
  motivoInicial = '',
  boton,
  grave = false,
  onCancelar,
  onAnulada,
  children,
}: {
  comprobante: Comprobante
  titulo: string
  motivoInicial?: string
  boton: string
  grave?: boolean
  onCancelar: () => void
  onAnulada: (nota: Comprobante) => Promise<void>
  children: ReactNode
}) {
  const [motivo, setMotivo] = useState(motivoInicial)
  const [ocupado, setOcupado] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function anular() {
    setOcupado(true)
    setError(null)
    try {
      await onAnulada(await facturacion.anular(comprobante.id, motivo.trim()))
    } catch (e) {
      setError(mensajeDe(e))
      setOcupado(false)
    }
  }

  return (
    <HojaInferior titulo={titulo} onCerrar={() => !ocupado && onCancelar()}>
      <form
        onSubmit={(e) => {
          e.preventDefault()
          void anular()
        }}
      >
        {children}
        <div className="mt-3">
          <Campo
            etiqueta="Motivo (sale en la nota de crédito)"
            value={motivo}
            onChange={(e) => setMotivo(e.target.value)}
            maxLength={250}
            placeholder="El cliente devolvió el pedido"
            required
            autoFocus={motivoInicial === ''}
          />
        </div>
        {error && (
          <div className="mt-3">
            <Aviso tipo="error">{error}</Aviso>
          </div>
        )}
        <div className="mt-4 flex gap-2">
          <Boton variante="secundario" className="flex-1" disabled={ocupado} onClick={onCancelar}>
            Cancelar
          </Boton>
          <Boton
            type="submit"
            variante={grave ? 'grave' : 'primario'}
            className="flex-1"
            disabled={ocupado || motivo.trim() === ''}
          >
            {ocupado ? 'Emitiendo…' : boton}
          </Boton>
        </div>
      </form>
    </HojaInferior>
  )
}

import { useEffect, useId, useState } from 'react'
import { mensajeDe } from '../api/http'
import { consulta } from '../api/recursos'
import type { ComprobanteConsultado, DatosConsulta, EmisorPublico } from '../api/tipos'
import { Aviso, Boton, Campo, Etiqueta, Tarjeta } from '../componentes/basicos'
import { estadoConsultado, referenciaConsultada, separarNumero, SERIE, TITULOS } from '../util/facturas'
import { dinero, fechaDia, hoyLocal } from '../util/formato'

/** Lo que se escribe: la serie y el número van separados, como en la consulta de SUNAT. */
interface Formulario {
  serie: string
  numero: string
  fecha: string
  total: string
  documento: string
}

const VACIO: Formulario = { serie: '', numero: '', fecha: '', total: '', documento: '' }

// Enlaces con aspecto de botón: descargan el archivo
const BOTON = 'inline-flex min-h-12 items-center justify-center rounded-xl px-4 font-semibold md:w-56'
const DESCARGA = `${BOTON} bg-marca-boton text-blanco active:bg-marca-oscuro`
const DESCARGA_SECUNDARIA = `${BOTON} border border-slate-300 bg-white text-marca active:bg-slate-100`

/**
 * Página pública (sin cuenta): el cliente ve y descarga su factura, boleta o nota de crédito con 4 datos del
 * comprobante. El resto de la app sigue pidiendo la contraseña.
 */
export default function Consulta() {
  const [emisor, setEmisor] = useState<EmisorPublico | null>(null)
  const [datos, setDatos] = useState<Formulario>(VACIO)
  const [encontrado, setEncontrado] = useState<{ datos: DatosConsulta; comprobante: ComprobanteConsultado } | null>(
    null,
  )
  const [error, setError] = useState<string | null>(null)
  const [ocupado, setOcupado] = useState(false)
  const idAyudaNumero = useId()

  useEffect(() => {
    document.title = 'Consulta tu comprobante'
    consulta
      .emisor()
      .then(setEmisor)
      .catch(() => setEmisor(null))
  }, [])

  const cambiar = (campo: keyof Formulario, valor: string) => setDatos((d) => ({ ...d, [campo]: valor }))
  const listo = datos.serie.length === 4 && datos.numero !== '' && datos.fecha !== '' && datos.total.trim() !== ''

  /** Si se pegó el número completo ("F002-000123"), se reparte solo entre la serie y el número. */
  function escribirNumero(campo: 'serie' | 'numero', texto: string) {
    const separado = separarNumero(texto)
    if (separado) {
      setDatos((d) => ({ ...d, ...separado }))
    } else if (campo === 'serie') {
      cambiar('serie', texto.toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 4))
    } else {
      cambiar('numero', texto.replace(/\D/g, '').slice(0, 8))
    }
  }

  async function consultar() {
    if (!SERIE.test(datos.serie)) {
      setEncontrado(null)
      setError('La serie empieza con F o B, por ejemplo F002')
      return
    }
    setOcupado(true)
    setError(null)
    try {
      const buscados: DatosConsulta = {
        numero: `${datos.serie}-${datos.numero}`,
        fecha: datos.fecha,
        total: datos.total,
        documento: datos.documento,
      }
      setEncontrado({ datos: buscados, comprobante: await consulta.buscar(buscados) })
    } catch (e) {
      setEncontrado(null)
      setError(mensajeDe(e))
    } finally {
      setOcupado(false)
    }
  }

  function otro() {
    setEncontrado(null)
    setDatos(VACIO)
    setError(null)
    window.scrollTo(0, 0)
  }

  return (
    <div className="min-h-dvh bg-slate-100">
      {emisor?.razonSocial && (
        <header className="border-b border-slate-200 bg-white px-4 pb-3 pt-[max(0.75rem,env(safe-area-inset-top))] md:py-4">
          <div className="mx-auto max-w-3xl md:flex md:items-baseline md:justify-between md:gap-4">
            <p className="text-lg font-bold md:text-xl">{emisor.razonSocial}</p>
            {emisor.ruc && <p className="text-slate-500 md:text-base">RUC {emisor.ruc}</p>}
          </div>
        </header>
      )}
      <main className="mx-auto max-w-3xl space-y-4 px-4 pb-10 pt-5 md:pt-7">
        <h1 className="text-2xl font-bold md:text-3xl">Consulta tu comprobante</h1>

        <form
          className={`md:rounded-2xl md:border md:border-slate-200 md:bg-white md:p-6 ${encontrado ? 'hidden md:block' : ''}`}
          onSubmit={(e) => {
            e.preventDefault()
            if (listo) {
              void consultar()
            }
          }}
        >
          <div className="grid grid-cols-2 gap-x-3 gap-y-4 md:gap-x-5">
            <div className="order-1 col-span-2 md:col-span-1">
              <div className="grid grid-cols-[38%_1fr] gap-x-3">
                <Campo
                  etiqueta="Serie"
                  placeholder="F002"
                  autoCapitalize="characters"
                  autoCorrect="off"
                  autoComplete="off"
                  aria-describedby={idAyudaNumero}
                  value={datos.serie}
                  onChange={(e) => escribirNumero('serie', e.target.value)}
                />
                <Campo
                  etiqueta="Número"
                  placeholder="123"
                  inputMode="numeric"
                  autoComplete="off"
                  aria-describedby={idAyudaNumero}
                  value={datos.numero}
                  onChange={(e) => escribirNumero('numero', e.target.value)}
                />
              </div>
              <span id={idAyudaNumero} className="mt-1 block text-sm text-slate-500">
                En el PDF, F002-000001 es serie F002 y número 1
              </span>
            </div>
            <div className="order-2 md:order-3">
              <Campo
                etiqueta="Fecha de emisión"
                type="date"
                max={hoyLocal()}
                value={datos.fecha}
                onChange={(e) => cambiar('fecha', e.target.value)}
              />
            </div>
            <div className="order-3 md:order-4">
              <Campo
                etiqueta="Total (S/)"
                inputMode="decimal"
                autoComplete="off"
                value={datos.total}
                onChange={(e) => cambiar('total', e.target.value)}
              />
            </div>
            <div className="order-4 col-span-2 md:order-2 md:col-span-1">
              <Campo
                etiqueta="Tu RUC o DNI"
                inputMode="numeric"
                autoComplete="off"
                value={datos.documento}
                onChange={(e) => cambiar('documento', e.target.value.replace(/\D/g, '').slice(0, 11))}
                ayuda="Si la boleta salió sin documento, déjalo vacío"
              />
            </div>
          </div>
          <div className="mt-5 flex md:justify-end">
            <Boton type="submit" className="w-full md:w-56" disabled={ocupado || !listo}>
              {ocupado ? 'Consultando…' : 'Consultar'}
            </Boton>
          </div>
        </form>

        {error && <Aviso tipo="error">{error}</Aviso>}

        {encontrado && (
          <>
            <Resultado comprobante={encontrado.comprobante} datos={encontrado.datos} />
            <Boton variante="secundario" ancho className="md:hidden" onClick={otro}>
              Consultar otro
            </Boton>
          </>
        )}
      </main>
    </div>
  )
}

function Resultado({ comprobante: c, datos }: { comprobante: ComprobanteConsultado; datos: DatosConsulta }) {
  const estado = estadoConsultado(c)
  const referencia = referenciaConsultada(c)
  const anulada = c.anuladoCon !== null

  return (
    <Tarjeta className="md:p-6">
      <div className="md:flex md:items-end md:justify-between md:gap-6">
        <div className="min-w-0">
          <div className="flex items-start justify-between gap-3 md:justify-start">
            <p className="text-sm text-slate-500">{TITULOS[c.tipo]}</p>
            <Etiqueta color={estado.color}>{estado.texto}</Etiqueta>
          </div>
          <p className={`text-xl font-bold md:text-2xl ${anulada ? 'text-slate-400 line-through' : ''}`}>
            {c.numero}
          </p>
          <p className="mt-1 text-slate-600">
            Emitida el {fechaDia(c.fecha)}
            <span className="hidden md:inline"> · </span>
            <br className="md:hidden" />
            {c.cliente}
            {c.documento && (
              <>
                <span className="hidden md:inline"> · </span>
                <br className="md:hidden" />
                {c.documento.length === 11 ? 'RUC' : 'DNI'} {c.documento}
              </>
            )}
          </p>
          {referencia && <p className="mt-1 font-medium text-slate-800">{referencia}</p>}
          {c.ambiente === 'PRUEBAS' && (
            <p className="mt-2">
              <Etiqueta color="gris">Prueba, sin valor legal</Etiqueta>
            </p>
          )}
        </div>
        <div className="mt-3 flex items-baseline justify-between border-t border-slate-100 pt-3 md:mt-0 md:block md:shrink-0 md:border-0 md:pt-0 md:text-right">
          <p className="text-slate-500 md:text-sm">Total</p>
          <p className="text-lg font-bold md:text-2xl">{dinero(c.total)}</p>
        </div>
      </div>
      <div className="mt-4 grid grid-cols-2 gap-2 md:flex md:justify-end md:gap-3">
        <a href={consulta.pdf(datos)} download className={anulada ? DESCARGA_SECUNDARIA : DESCARGA}>
          Descargar PDF
        </a>
        <a href={consulta.xml(datos)} download className={DESCARGA_SECUNDARIA}>
          Descargar XML
        </a>
      </div>
    </Tarjeta>
  )
}

import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { ErrorApi, mensajeDe } from '../api/http'
import { movimientos } from '../api/recursos'
import type { EntradaDetalle } from '../api/tipos'
import { Aviso, Boton, Campo, EstadoCarga, Tarjeta } from '../componentes/basicos'
import { CampoCosto } from '../componentes/costo'
import { CampoMesAnio } from '../componentes/dominio'
import { HojaInferior } from '../componentes/HojaInferior'
import { Pantalla } from '../componentes/Pantalla'
import { useCarga } from '../hooks'
import {
  diaLocal,
  dinero,
  hora,
  leerCosto,
  leerEntero,
  mesAnio,
  mesAnioAFecha,
  nombreDeFecha,
  numeroDeLote,
  unir,
} from '../util/formato'
import { hayPantallaAnterior } from '../util/lugar'

const NUMERO_VALIDO = /^[\sA-Za-z0-9./-]*$/
const LISTA = '/entrada?pestana=registradas'

/** Corregir o eliminar una entrada (compra) que se registró mal. */
export default function EditarEntrada() {
  const id = Number(useParams().id)
  const { datos: entrada, cargando, error } = useCarga(() => movimientos.entradaRegistrada(id), id)

  return (
    <Pantalla titulo="Editar entrada" volver={LISTA}>
      <EstadoCarga cargando={cargando} error={error} hayDatos={entrada !== undefined}>
        {entrada && <Formulario entrada={entrada} />}
      </EstadoCarga>
    </Pantalla>
  )
}

function Formulario({ entrada }: { entrada: EntradaDetalle }) {
  const navegar = useNavigate()
  const [numero, setNumero] = useState(entrada.numeroLote ?? '')
  const [vencimiento, setVencimiento] = useState(mesAnio(entrada.fechaVencimiento))
  const [cantidad, setCantidad] = useState(String(entrada.cantidad))
  const [costo, setCosto] = useState(entrada.costoUnitario === null ? '' : String(entrada.costoUnitario))
  const [error, setError] = useState<string | null>(null)
  /** El servidor avisó que ese número ya es de otro lote con unidades */
  const [confirmarUnion, setConfirmarUnion] = useState(false)
  const [eliminando, setEliminando] = useState(false)
  const [ocupado, setOcupado] = useState(false)

  const unidad = entrada.unidadMedida.toLowerCase()
  const salieron = entrada.cantidadMinima
  const numeroNuevo = numeroDeLote(numero)
  const fecha = mesAnioAFecha(vencimiento)
  const cantidadNueva = leerEntero(cantidad)
  const costoLeido = leerCosto(costo)
  const costoNuevo = costoLeido && 'valor' in costoLeido ? costoLeido.valor : null

  const numeroMalEscrito = !NUMERO_VALIDO.test(numero) || numero.trim().length > 50
  const cantidadValida = cantidadNueva !== null && cantidadNueva > 0 && cantidadNueva >= salieron
  // Las entradas antiguas sin costo se pueden corregir sin ponerlo
  const costoValido = costoNuevo !== null || (costoLeido === null && entrada.costoUnitario === null)
  const cambiaNumero = numeroNuevo !== entrada.numeroLote
  const cambiaVencimiento =
    fecha !== undefined && (fecha?.slice(0, 7) ?? null) !== (entrada.fechaVencimiento?.slice(0, 7) ?? null)
  const cambiaCosto = costoNuevo !== entrada.costoUnitario
  const sinCambios = !cambiaNumero && !cambiaVencimiento && cantidadNueva === entrada.cantidad && !cambiaCosto
  const listo = !numeroMalEscrito && fecha !== undefined && cantidadValida && costoValido && !sinCambios

  function volver() {
    // Igual que la flecha de la pantalla: si se abrió directo, no hay a dónde retroceder
    if (hayPantallaAnterior()) {
      navegar(-1)
    } else {
      navegar(LISTA, { replace: true })
    }
  }

  async function guardar() {
    if (!listo || fecha === undefined || cantidadNueva === null) {
      return
    }
    setOcupado(true)
    setError(null)
    try {
      await movimientos.corregirEntrada(entrada.id, {
        numeroLote: numeroNuevo,
        fechaVencimiento: fecha,
        cantidad: cantidadNueva,
        costo: costoNuevo,
        unir: confirmarUnion,
      })
      volver()
    } catch (e) {
      if (e instanceof ErrorApi && e.status === 409 && e.message.includes('Confirma para unir')) {
        setConfirmarUnion(true)
      }
      setError(mensajeDe(e))
      setOcupado(false)
    }
  }

  async function eliminar() {
    setOcupado(true)
    setError(null)
    try {
      await movimientos.eliminarEntrada(entrada.id)
      volver()
    } catch (e) {
      setEliminando(false)
      setError(mensajeDe(e))
      setOcupado(false)
    }
  }

  return (
    <div className="space-y-3">
      <Tarjeta>
        <div className="flex items-start justify-between gap-3">
          <div className="min-w-0">
            <h2 className="font-semibold leading-snug">{entrada.productoNombre}</h2>
            <p className="text-sm text-slate-500">{unir(' · ', entrada.productoPresentacion, entrada.productoMarca)}</p>
            <p className="text-sm text-slate-500">
              Ingresó: {nombreDeFecha(diaLocal(new Date(entrada.fecha))).toLowerCase()}, {hora(entrada.fecha)}
            </p>
          </div>
          <Link
            to={`/inventario/${entrada.productoId}`}
            className="-my-2 -mr-2 flex min-h-11 shrink-0 items-center rounded-xl px-2 text-sm font-semibold text-marca active:bg-marca-claro"
          >
            Ver producto
          </Link>
        </div>

        <form
          className="mt-4 space-y-3"
          onSubmit={(e) => {
            e.preventDefault()
            void guardar()
          }}
        >
          {error && <Aviso tipo={confirmarUnion ? 'alerta' : 'error'}>{error}</Aviso>}
          <div className="grid grid-cols-2 gap-3">
            <Campo
              etiqueta="N° de lote"
              autoCapitalize="characters"
              autoComplete="off"
              autoCorrect="off"
              maxLength={50}
              value={numero}
              onChange={(e) => {
                setNumero(e.target.value)
                setConfirmarUnion(false)
                setError(null)
              }}
              error={numeroMalEscrito ? 'Solo letras, números, puntos, barras y guiones' : undefined}
              ayuda="Vacío si no tiene"
            />
            <CampoMesAnio
              valor={vencimiento}
              onCambio={setVencimiento}
              error={fecha === undefined ? 'Escribe mes y año: 03/2027' : undefined}
            />
          </div>
          <div className="grid grid-cols-2 gap-3">
            <Campo
              etiqueta={`Cantidad (${unidad})`}
              inputMode="numeric"
              autoComplete="off"
              value={cantidad}
              onChange={(e) => setCantidad(e.target.value.replace(/\D/g, ''))}
              error={
                cantidadValida ? undefined : salieron > 0 ? `Mínimo ${salieron}: ya salieron` : 'Escribe cuántas entraron'
              }
              ayuda={salieron > 0 ? `Mínimo ${salieron}: ya salieron` : undefined}
            />
            <CampoCosto
              valor={costo}
              onCambio={setCosto}
              unidad={unidad}
              ayuda={cambiaCosto && salieron > 0 ? 'La ganancia de lo ya vendido no cambia' : undefined}
            />
          </div>

          {entrada.otrasEntradasDelLote > 0 && (cambiaNumero || cambiaVencimiento) && (
            <Aviso tipo="alerta">
              {cambiaNumero
                ? `El lote ${entrada.numeroLote ?? 'sin número'} tiene otras compras: solo esta cambia de número.`
                : `El lote ${entrada.numeroLote ?? 'sin número'} tiene otras compras: el vencimiento se corrige en todas.`}
            </Aviso>
          )}
          {salieron > 0 && (cambiaVencimiento || (cambiaNumero && entrada.otrasEntradasDelLote === 0)) && (
            <p className="text-sm text-slate-500">Las notas ya despachadas con este lote también se corrigen.</p>
          )}

          <p className="flex items-baseline justify-between gap-3">
            <span className="text-sm text-slate-600">Total de la compra</span>
            <strong className="text-lg">
              {dinero(cantidadNueva === null || costoNuevo === null ? null : cantidadNueva * costoNuevo)}
            </strong>
          </p>
          <div className="grid grid-cols-2 gap-3">
            <Boton variante="secundario" onClick={volver}>
              Cancelar
            </Boton>
            <Boton type="submit" disabled={!listo || ocupado}>
              {ocupado && !eliminando ? 'Guardando…' : confirmarUnion ? 'Unir y guardar' : 'Guardar'}
            </Boton>
          </div>
        </form>
      </Tarjeta>

      {salieron > 0 ? (
        <Aviso tipo="alerta">
          No se puede eliminar: {salieron === 1 ? 'ya salió 1' : `ya salieron ${salieron}`}. Puedes corregir la cantidad.
        </Aviso>
      ) : (
        <Boton variante="peligro" ancho disabled={ocupado} onClick={() => setEliminando(true)}>
          Eliminar entrada
        </Boton>
      )}

      {eliminando && (
        <HojaInferior titulo="¿Eliminar esta entrada?" onCerrar={() => !ocupado && setEliminando(false)}>
          <p className="mt-1 text-slate-600">
            {entrada.cantidad === 1 ? 'Se quita 1' : `Se quitan ${entrada.cantidad}`} del stock
            {entrada.costoUnitario !== null && ` y ${dinero(entrada.cantidad * entrada.costoUnitario)} de las compras`}. No se
            puede deshacer.
          </p>
          {entrada.unicoCosto && entrada.costoUnitario !== null && (
            <p className="mt-2 text-sm text-amber-800">
              El producto se queda con el costo {dinero(entrada.costoUnitario)}. Si no es el correcto, cámbialo en el
              producto.
            </p>
          )}
          <div className="mt-4 grid grid-cols-2 gap-3">
            <Boton variante="secundario" disabled={ocupado} onClick={() => setEliminando(false)}>
              Cancelar
            </Boton>
            <Boton variante="grave" disabled={ocupado} onClick={() => void eliminar()}>
              {ocupado ? 'Eliminando…' : 'Eliminar'}
            </Boton>
          </div>
        </HojaInferior>
      )}
    </div>
  )
}

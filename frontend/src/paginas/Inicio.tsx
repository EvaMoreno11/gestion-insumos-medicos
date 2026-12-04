import { resumen } from '../api/recursos'
import { EstadoCarga } from '../componentes/basicos'
import { DetallesDelPeriodo, IndicadoresDelPeriodo, ListaAvisos } from '../componentes/inicio'
import { Pantalla } from '../componentes/Pantalla'
import { GraficoVentasMes, SelectorPeriodo } from '../componentes/resumen'
import { useCarga, useMontosOcultos, usePeriodo } from '../hooks'
import { useSesion } from '../sesion-contexto'
import { rangoFechas } from '../util/formato'

/**
 * El inicio es el resumen del negocio: ventas, ganancia, cobrado y compras del periodo, lo que espera atención, el
 * gráfico de los últimos 12 meses y los detalles (productos, clientes, inventario y pedidos). A las secciones se llega
 * con el menú. El 👁 oculta los montos.
 */
export default function Inicio() {
  const { negocio } = useSesion()
  const [ocultos, alternarOcultos] = useMontosOcultos()
  const [consulta, setConsulta, textoParams] = usePeriodo()
  const principal = useCarga(() => resumen.obtener(consulta), textoParams)
  const detalles = useCarga(() => resumen.detalles(consulta), textoParams)

  return (
    <Pantalla
      titulo={negocio}
      marca
      ancho="amplio"
      accion={
        <button
          type="button"
          onClick={alternarOcultos}
          aria-pressed={ocultos}
          aria-label={ocultos ? 'Mostrar los montos' : 'Ocultar los montos'}
          className="flex h-10 shrink-0 items-center gap-1.5 rounded-full px-2.5 text-sm font-medium text-slate-600 active:bg-slate-100 lg:hover:bg-slate-100"
        >
          <svg viewBox="0 0 24 24" className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true">
            <path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z" strokeLinejoin="round" />
            <circle cx="12" cy="12" r="3" />
            {ocultos && <path d="M4 4l16 16" strokeLinecap="round" />}
          </svg>
          <span className="hidden lg:inline">{ocultos ? 'Mostrar montos' : 'Ocultar montos'}</span>
        </button>
      }
    >
      <div className="space-y-3">
        <SelectorPeriodo key={textoParams} consulta={consulta} onCambio={setConsulta} />
        <EstadoCarga cargando={principal.cargando} error={principal.error} hayDatos={principal.datos !== undefined}>
          {principal.datos && (
            <div className={`space-y-3 lg:space-y-4 ${principal.cargando ? 'opacity-60' : ''}`}>
              <p className="text-sm text-slate-600">
                {rangoFechas(principal.datos.periodo.desde, principal.datos.periodo.hasta)} · comparado con{' '}
                {rangoFechas(principal.datos.periodo.anteriorDesde, principal.datos.periodo.anteriorHasta)}
              </p>
              <IndicadoresDelPeriodo datos={principal.datos} oculto={ocultos} />
              <div className="space-y-3 lg:grid lg:grid-cols-3 lg:items-start lg:gap-4 lg:space-y-0">
                <div className="lg:col-span-2">
                  <GraficoVentasMes key={textoParams} meses={principal.datos.ventasPorMes} oculto={ocultos} />
                </div>
                <ListaAvisos />
              </div>
            </div>
          )}
        </EstadoCarga>
        <EstadoCarga cargando={detalles.cargando} error={detalles.error} hayDatos={detalles.datos !== undefined}>
          {detalles.datos && (
            <div className={`pt-3 ${detalles.cargando ? 'opacity-60' : ''}`}>
              <DetallesDelPeriodo datos={detalles.datos} oculto={ocultos} />
            </div>
          )}
        </EstadoCarga>
        <p className="text-sm text-slate-500">Montos con IGV. Las ventas son los pedidos despachados (con nota o solo tabla).</p>
      </div>
    </Pantalla>
  )
}

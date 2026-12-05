import { resumen } from '../api/recursos'
import { EstadoCarga } from '../componentes/basicos'
import { DetallesDelPeriodo, IndicadoresDelPeriodo, ListaAvisos } from '../componentes/inicio'
import { Pantalla } from '../componentes/Pantalla'
import { GraficoVentasMes, SelectorPeriodo } from '../componentes/resumen'
import { useCarga, useModoOscuro, useMontosOcultos, usePeriodo } from '../hooks'
import { useSesion } from '../sesion-contexto'
import { rangoFechas } from '../util/formato'

/** Los botones redondos de arriba (👁 y luna o sol), solo con el icono */
const BOTON_ICONO =
  'flex h-10 w-10 shrink-0 items-center justify-center rounded-full text-slate-600 active:bg-slate-100 lg:hover:bg-slate-100'
const ICONO = 'h-[22px] w-[22px]'

/**
 * El inicio es el resumen del negocio: ventas, ganancia, cobrado y compras del periodo, lo que espera atención, el
 * gráfico de los últimos 12 meses y los detalles (productos, clientes, inventario y pedidos). A las secciones se llega
 * con el menú. Arriba, el 👁 oculta los montos y la luna (o el sol) pasa a modo oscuro (o claro).
 */
export default function Inicio() {
  const { negocio } = useSesion()
  const [ocultos, alternarOcultos] = useMontosOcultos()
  const [oscuro, alternarModo] = useModoOscuro()
  const [consulta, setConsulta, textoParams] = usePeriodo()
  const principal = useCarga(() => resumen.obtener(consulta), textoParams)
  const detalles = useCarga(() => resumen.detalles(consulta), textoParams)

  return (
    <Pantalla
      titulo={negocio}
      marca
      ancho="amplio"
      accion={
        <div className="flex shrink-0 items-center">
          <button
            type="button"
            onClick={alternarOcultos}
            aria-pressed={ocultos}
            aria-label={ocultos ? 'Mostrar los montos' : 'Ocultar los montos'}
            title={ocultos ? 'Mostrar los montos' : 'Ocultar los montos'}
            className={BOTON_ICONO}
          >
            <svg viewBox="0 0 24 24" className={ICONO} fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true">
              <path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z" strokeLinejoin="round" />
              <circle cx="12" cy="12" r="3" />
              {ocultos && <path d="M4 4l16 16" strokeLinecap="round" />}
            </svg>
          </button>
          {/* En modo claro, la luna (pasar a oscuro); en modo oscuro, el sol (pasar a claro) */}
          <button
            type="button"
            onClick={alternarModo}
            aria-label={oscuro ? 'Pasar a modo claro' : 'Pasar a modo oscuro'}
            title={oscuro ? 'Pasar a modo claro' : 'Pasar a modo oscuro'}
            className={BOTON_ICONO}
          >
            {oscuro ? (
              <svg
                viewBox="0 0 24 24"
                className={ICONO}
                fill="none"
                stroke="currentColor"
                strokeWidth="2"
                strokeLinecap="round"
                aria-hidden="true"
              >
                <circle cx="12" cy="12" r="4" />
                <path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4" />
              </svg>
            ) : (
              <svg
                viewBox="0 0 24 24"
                className={ICONO}
                fill="none"
                stroke="currentColor"
                strokeWidth="2"
                strokeLinejoin="round"
                aria-hidden="true"
              >
                <path d="M20 14.5A8 8 0 0 1 9.5 4a8 8 0 1 0 10.5 10.5z" />
              </svg>
            )}
          </button>
        </div>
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

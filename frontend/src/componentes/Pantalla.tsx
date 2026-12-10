import { useEffect, useRef, useState, type ReactNode } from 'react'
import { NavLink, useLocation, useNavigate } from 'react-router'
import { useAvisos, type Avisos } from '../avisos-contexto'
import { useMenuLateralAbierto } from '../hooks'
import { useSesion } from '../sesion-contexto'
import { hayPantallaAnterior } from '../util/lugar'

interface Props {
  titulo: string
  /**
   * Muestra el botón "atrás" en las pantallas de detalle (un pedido, un producto…). Regresa a la pantalla anterior
   * (conservando, por ejemplo, la búsqueda); si se entró directo por un enlace, va a esta ruta. En las secciones del
   * menú (Pedidos, Inventario…) va el botón ☰ en su lugar.
   */
  volver?: string
  /** Botón o enlace a la derecha del título */
  accion?: ReactNode
  /** Barra fija en la parte inferior (totales, botón principal) */
  pie?: ReactNode
  /**
   * Ancho del contenido en pantallas grandes: "amplio" para listas, tablas y el pedido;
   * "normal" para formularios (un formulario muy ancho cuesta leerlo). En el celular no cambia nada.
   */
  ancho?: 'normal' | 'amplio'
  /** El título es el nombre del negocio, con su logo (en el inicio del celular; en la PC ya está en el menú y dice "Inicio") */
  marca?: boolean
  children: ReactNode
}

// En el celular todo ocupa como máximo 36 rem; en la PC (lg = 1024 px o más) se ensancha
const ANCHO_CONTENIDO = {
  normal: 'max-w-xl lg:max-w-3xl',
  amplio: 'max-w-xl lg:max-w-6xl',
}

interface Seccion {
  a: string
  icono: string
  titulo: string
  exacta?: boolean
  /** Qué contador lleva: lo que espera atención en esa sección */
  aviso?: keyof Avisos
  /** El contador va en rojo: algo ya se pasó de fecha */
  urgente?: boolean
  textoAviso?: (n: number) => string
  /** Solo se ve con la facturación encendida */
  conFacturacion?: boolean
}

const SECCIONES: Seccion[] = [
  { a: '/', icono: '🏠', titulo: 'Inicio', exacta: true },
  { a: '/inventario', icono: '🔎', titulo: 'Inventario' },
  { a: '/pedidos', icono: '🧾', titulo: 'Pedidos', aviso: 'pendientes', textoAviso: (n) => `${n} pendientes` },
  { a: '/entrada', icono: '📦', titulo: 'Registrar entrada' },
  { a: '/por-comprar', icono: '🛒', titulo: 'Por comprar', aviso: 'porComprar', textoAviso: (n) => `${n} por comprar` },
  {
    a: '/cobranzas',
    icono: '💰',
    titulo: 'Cobranzas',
    aviso: 'cobrosVencidos',
    urgente: true,
    textoAviso: (n) => `${n} ${n === 1 ? 'cliente' : 'clientes'} con cobros vencidos`,
  },
  { a: '/facturas', icono: '🏛️', titulo: 'Facturas', conFacturacion: true },
  {
    a: '/proveedores',
    icono: '🏭',
    titulo: 'Proveedores',
    aviso: 'deudasPorPagar',
    textoAviso: (n) => `${n} ${n === 1 ? 'deuda' : 'deudas'} por pagar`,
  },
  { a: '/alertas', icono: '🔔', titulo: 'Alertas', aviso: 'alertas', textoAviso: (n) => `${n} alertas` },
  { a: '/clientes', icono: '👥', titulo: 'Clientes' },
  { a: '/productos', icono: '🏷️', titulo: 'Productos' },
  { a: '/configuracion', icono: '⚙️', titulo: 'Configuración' },
]

const ICONO_MENU = (
  <svg viewBox="0 0 24 24" className="h-6 w-6" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true">
    <path d="M4 6h16M4 12h16M4 18h16" strokeLinecap="round" />
  </svg>
)

const BOTON_ICONO =
  'flex h-10 w-10 shrink-0 items-center justify-center rounded-full text-slate-600 active:bg-slate-100 lg:hover:bg-slate-100'

function Logo() {
  return <img src="/favicon.svg" alt="" className="h-7 w-7 shrink-0 rounded-md" />
}

/** Los enlaces del menú, con sus contadores. "compacto": solo iconos (la barra lateral cerrada de la PC). */
function EnlacesMenu({ compacto = false, onElegir }: { compacto?: boolean; onElegir?: () => void }) {
  const avisos = useAvisos()
  const { facturacion } = useSesion()
  return (
    <nav className={`flex-1 space-y-0.5 overflow-y-auto ${compacto ? 'px-2 py-2' : 'p-2'}`}>
      {SECCIONES.filter((s) => !s.conFacturacion || facturacion !== 'APAGADO').map((s) => {
        const cantidad = s.aviso ? avisos[s.aviso] : undefined
        const conAviso = cantidad !== undefined && cantidad > 0
        return (
          <NavLink
            key={s.a}
            to={s.a}
            end={s.exacta}
            onClick={onElegir}
            title={compacto ? s.titulo : undefined}
            aria-label={compacto ? s.titulo : undefined}
            className={({ isActive }) =>
              `relative flex items-center gap-3 rounded-xl font-medium leading-6 ${compacto ? 'h-10 justify-center' : 'px-3 py-2'} ${
                isActive ? 'bg-marca-claro text-marca' : 'text-slate-700 hover:bg-slate-100'
              }`
            }
          >
            <span className="w-7 text-center text-xl leading-none" aria-hidden="true">
              {s.icono}
            </span>
            {!compacto && <span className="min-w-0 flex-1 truncate">{s.titulo}</span>}
            {conAviso && (
              <span
                aria-label={s.textoAviso?.(cantidad)}
                className={`flex h-5 min-w-5 items-center justify-center rounded-full px-1.5 text-xs font-bold ${
                  s.urgente ? 'bg-red-600 text-blanco' : 'bg-amber-400 text-noche'
                } ${compacto ? 'absolute -right-0.5 -top-0.5' : ''}`}
              >
                {cantidad}
              </span>
            )}
          </NavLink>
        )
      })}
    </nav>
  )
}

function CerrarSesion({ compacto = false }: { compacto?: boolean }) {
  const { usuario, salir } = useSesion()
  return (
    <div className="border-t border-slate-200 p-2">
      {!compacto && <p className="truncate px-3 pb-1 text-sm text-slate-500">Sesión: {usuario}</p>}
      <button
        type="button"
        title={compacto ? 'Cerrar sesión' : undefined}
        aria-label={compacto ? 'Cerrar sesión' : undefined}
        onClick={() => {
          if (window.confirm('¿Cerrar sesión en este dispositivo?')) {
            void salir()
          }
        }}
        className={`flex w-full items-center gap-3 rounded-xl font-medium leading-6 text-slate-700 hover:bg-slate-100 ${
          compacto ? 'h-10 justify-center' : 'px-3 py-2'
        }`}
      >
        <span className="w-7 text-center text-xl leading-none" aria-hidden="true">
          🚪
        </span>
        {!compacto && 'Cerrar sesión'}
      </button>
    </div>
  )
}

/** Barra lateral de la PC: abierta (iconos y nombres) o cerrada (solo iconos); el ☰ la abre y la cierra. */
function MenuLateral({ abierto, onAlternar }: { abierto: boolean; onAlternar: () => void }) {
  const { negocio } = useSesion()
  return (
    <aside
      className={`fixed inset-y-0 left-0 z-30 hidden flex-col overflow-hidden border-r border-slate-200 bg-white transition-[width] duration-200 ease-out motion-reduce:transition-none lg:flex ${abierto ? 'w-56' : 'w-16'}`}
    >
      <div className={`flex h-12 shrink-0 items-center gap-2 border-b border-slate-200 ${abierto ? 'px-2' : 'justify-center'}`}>
        <button
          type="button"
          onClick={onAlternar}
          aria-label={abierto ? 'Cerrar el menú lateral' : 'Abrir el menú lateral'}
          aria-expanded={abierto}
          className={BOTON_ICONO}
        >
          {ICONO_MENU}
        </button>
        {abierto && (
          <>
            <Logo />
            <span className="min-w-0 truncate font-semibold text-marca">{negocio}</span>
          </>
        )}
      </div>
      <EnlacesMenu compacto={!abierto} />
      <CerrarSesion compacto={!abierto} />
    </aside>
  )
}

/**
 * Menú del celular: se abre con ☰ desde cualquier pantalla y se cierra con ✕, tocando afuera o eligiendo una sección.
 * Entra y sale deslizándose ("cerrando": mientras sale).
 */
function MenuDesplegable({ cerrando, onCerrar }: { cerrando: boolean; onCerrar: () => void }) {
  const { negocio } = useSesion()
  useEffect(() => {
    const alPresionar = (e: KeyboardEvent) => e.key === 'Escape' && onCerrar()
    window.addEventListener('keydown', alPresionar)
    return () => window.removeEventListener('keydown', alPresionar)
  }, [onCerrar])

  return (
    <div
      className={`fixed inset-0 z-40 lg:hidden ${cerrando ? 'pointer-events-none' : ''}`}
      role="dialog"
      aria-modal="true"
      aria-label="Menú"
    >
      <button
        type="button"
        aria-label="Cerrar el menú"
        onClick={onCerrar}
        className={`absolute inset-0 bg-noche/40 ${cerrando ? 'fondo-desaparece' : 'fondo-aparece'}`}
      />
      <div
        className={`absolute inset-y-0 left-0 flex w-[80%] max-w-xs flex-col bg-white pt-[env(safe-area-inset-top)] shadow-2xl ${
          cerrando ? 'menu-sale' : 'menu-entra'
        }`}
      >
        <div className="flex h-12 shrink-0 items-center gap-2 border-b border-slate-200 px-2">
          <button type="button" onClick={onCerrar} aria-label="Cerrar el menú" className={`${BOTON_ICONO} text-2xl`}>
            ✕
          </button>
          <Logo />
          <span className="min-w-0 truncate font-semibold text-marca">{negocio}</span>
        </div>
        <EnlacesMenu onElegir={onCerrar} />
        <div className="pb-[env(safe-area-inset-bottom)]">
          <CerrarSesion />
        </div>
      </div>
    </div>
  )
}

/** Estructura común de todas las pantallas: barra superior, contenido, pie opcional y el menú. */
export function Pantalla({ titulo, volver, accion, pie, ancho = 'normal', marca = false, children }: Props) {
  const navegar = useNavigate()
  const ubicacion = useLocation()
  const [lateralAbierto, alternarLateral] = useMenuLateralAbierto()
  const [menu, setMenu] = useState<'cerrado' | 'abierto' | 'cerrando'>('cerrado')
  // Alto de la barra fija de abajo: el contenido deja ese espacio libre para que lo último no quede tapado
  const refPie = useRef<HTMLElement>(null)
  const [altoPie, setAltoPie] = useState<number | null>(null)
  const hayPie = Boolean(pie)
  useEffect(() => {
    const barra = refPie.current
    if (!hayPie || !barra || typeof ResizeObserver === 'undefined') {
      return
    }
    const observador = new ResizeObserver(() => setAltoPie(barra.getBoundingClientRect().height))
    observador.observe(barra)
    return () => observador.disconnect()
  }, [hayPie])
  const contenedor = `mx-auto ${ANCHO_CONTENIDO[ancho]}`
  // En las secciones del menú no hay "atrás": en el celular se navega con ☰
  const esSeccion = SECCIONES.some((s) => s.a === ubicacion.pathname)
  const conAtras = volver !== undefined && !esSeccion
  const margenLateral = lateralAbierto ? 'lg:pl-56' : 'lg:pl-16'

  // El menú del celular sale deslizándose: se quita cuando termina la animación (o al instante si se pidió menos movimiento)
  useEffect(() => {
    if (menu !== 'cerrando') {
      return
    }
    const sinMovimiento = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    const temporizador = setTimeout(() => setMenu('cerrado'), sinMovimiento ? 0 : 200)
    return () => clearTimeout(temporizador)
  }, [menu])

  function irAtras() {
    if (hayPantallaAnterior()) {
      navegar(-1)
    } else if (volver) {
      navegar(volver, { replace: true })
    }
  }

  return (
    <div className={`min-h-dvh transition-[padding] duration-200 ease-out motion-reduce:transition-none ${margenLateral}`}>
      <MenuLateral abierto={lateralAbierto} onAlternar={alternarLateral} />
      {menu !== 'cerrado' && <MenuDesplegable cerrando={menu === 'cerrando'} onCerrar={() => setMenu('cerrando')} />}

      <header className="sticky top-0 z-20 border-b border-slate-200 bg-white pt-[env(safe-area-inset-top)]">
        <div className={`${contenedor} flex h-12 items-center gap-1 px-2 lg:px-6`}>
          {conAtras ? (
            <button type="button" onClick={irAtras} aria-label="Volver" className={`${BOTON_ICONO} pb-1 text-3xl leading-none`}>
              ‹
            </button>
          ) : (
            <button
              type="button"
              onClick={() => setMenu('abierto')}
              aria-label="Abrir el menú"
              className={`${BOTON_ICONO} lg:hidden`}
            >
              {ICONO_MENU}
            </button>
          )}
          {marca && (
            <span className="ml-1 lg:hidden">
              <Logo />
            </span>
          )}
          <h1
            className={`ml-1 min-w-0 flex-1 truncate text-lg font-semibold ${marca ? 'text-marca lg:text-slate-900' : 'text-slate-900'}`}
          >
            {marca ? (
              <>
                <span className="lg:hidden">{titulo}</span>
                <span className="hidden lg:inline">Inicio</span>
              </>
            ) : (
              titulo
            )}
          </h1>
          {accion}
        </div>
      </header>

      <main
        className={`${contenedor} px-4 pt-4 lg:px-6 lg:pt-6 ${pie ? 'pb-48' : 'pb-10'}`}
        style={pie && altoPie ? { paddingBottom: altoPie + 32 } : undefined}
      >
        {children}
      </main>

      {pie && (
        <footer
          ref={refPie}
          className={`fixed inset-x-0 bottom-0 z-20 border-t border-slate-200 bg-white pb-[env(safe-area-inset-bottom)] shadow-[0_-4px_12px_rgba(0,0,0,0.06)] transition-[left] duration-200 ease-out motion-reduce:transition-none ${
            lateralAbierto ? 'lg:left-56' : 'lg:left-16'
          }`}
        >
          <div className={`${contenedor} px-4 py-3 lg:px-6`}>{pie}</div>
        </footer>
      )}
    </div>
  )
}

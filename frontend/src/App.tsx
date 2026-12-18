import { useLayoutEffect } from 'react'
import { BrowserRouter, Navigate, Route, Routes, useLocation, useNavigationType } from 'react-router'
import { AvisoVersion } from './componentes/AvisoVersion'
import { AvisosProvider } from './componentes/AvisosProvider'
import { useCerrarTecladoAlDeslizar } from './hooks'
import Alertas from './paginas/Alertas'
import Categorias from './paginas/Categorias'
import { ClienteFormulario, Clientes } from './paginas/Clientes'
import Cobranzas from './paginas/Cobranzas'
import Facturas from './paginas/Facturas'
import Configuracion from './paginas/Configuracion'
import Consulta from './paginas/Consulta'
import Descargas from './paginas/Descargas'
import EditarEntrada from './paginas/EditarEntrada'
import EditarLote from './paginas/EditarLote'
import Entrada from './paginas/Entrada'
import Importar from './paginas/Importar'
import Inicio from './paginas/Inicio'
import Inventario from './paginas/Inventario'
import Facturar from './paginas/Facturar'
import PedidoDetalle from './paginas/PedidoDetalle'
import PedidoNuevo from './paginas/PedidoNuevo'
import Pedidos from './paginas/Pedidos'
import PorComprar from './paginas/PorComprar'
import ProductoDetalle from './paginas/ProductoDetalle'
import { ProductoFormulario, Productos } from './paginas/Productos'
import Proveedores from './paginas/Proveedores'
import { SesionProvider } from './sesion'
import { cambioDePantalla } from './util/lugar'

/** Rutas de la aplicación: cada pantalla tiene su propia dirección. Todas, menos /consulta, exigen haber iniciado sesión. */
export default function App() {
  // En el celular, deslizar la pantalla cierra el teclado (en todas las pantallas)
  useCerrarTecladoAlDeslizar()
  return (
    <BrowserRouter>
      <Routes>
        {/* Pública: el cliente consulta su comprobante sin cuenta */}
        <Route path="/consulta" element={<Consulta />} />
        <Route path="*" element={<LaApp />} />
      </Routes>
    </BrowserRouter>
  )
}

/** Todo lo demás pide haber iniciado sesión. */
function LaApp() {
  return (
    <>
      <VolverAlLugar />
      <AvisoVersion />
      <SesionProvider>
      <AvisosProvider>
      <Routes>
        <Route path="/" element={<Inicio />} />

        <Route path="/inventario" element={<Inventario />} />
        <Route path="/inventario/descargar" element={<Descargas />} />
        <Route path="/inventario/:id" element={<ProductoDetalle />} />
        <Route path="/inventario/:id/lotes/:loteId" element={<EditarLote />} />

        <Route path="/pedidos" element={<Pedidos />} />
        <Route path="/pedidos/nuevo" element={<PedidoNuevo />} />
        <Route path="/pedidos/:id" element={<PedidoDetalle />} />
        <Route path="/pedidos/:id/facturar" element={<Facturar />} />
        <Route path="/por-comprar" element={<PorComprar />} />
        <Route path="/alertas" element={<Alertas />} />
        <Route path="/cobranzas" element={<Cobranzas />} />
        <Route path="/facturas" element={<Facturas />} />
        <Route path="/proveedores" element={<Proveedores />} />
        {/* El resumen y sus detalles ahora son el inicio (se conserva el periodo elegido) */}
        <Route path="/resumen" element={<AlInicio />} />
        <Route path="/resumen/detalles" element={<AlInicio />} />

        <Route path="/entrada" element={<Entrada />} />
        {/* Antes era una pantalla aparte; ahora es la pestaña "Entradas registradas" */}
        <Route path="/entrada/ultimas" element={<Navigate to="/entrada?pestana=registradas" replace />} />
        <Route path="/entrada/:id" element={<EditarEntrada />} />

        <Route path="/clientes" element={<Clientes />} />
        <Route path="/clientes/nuevo" element={<ClienteFormulario />} />
        <Route path="/clientes/:id" element={<ClienteFormulario />} />

        <Route path="/productos" element={<Productos />} />
        <Route path="/productos/categorias" element={<Categorias />} />
        <Route path="/productos/nuevo" element={<ProductoFormulario />} />
        <Route path="/productos/:id" element={<ProductoFormulario />} />

        <Route path="/configuracion" element={<Configuracion />} />
        <Route path="/configuracion/importar" element={<Importar />} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
      </AvisosProvider>
      </SesionProvider>
    </>
  )
}

/** Al volver de un detalle, la pantalla queda donde estaba; una pantalla nueva empieza arriba (ver util/lugar.ts). */
function VolverAlLugar() {
  const { key, pathname } = useLocation()
  const tipo = useNavigationType()
  useLayoutEffect(() => cambioDePantalla(key, pathname, tipo), [key, pathname, tipo])
  return null
}

/** Las direcciones viejas del resumen llevan al inicio, con el mismo periodo (?periodo=…). */
function AlInicio() {
  const { search } = useLocation()
  return <Navigate to={`/${search}`} replace />
}

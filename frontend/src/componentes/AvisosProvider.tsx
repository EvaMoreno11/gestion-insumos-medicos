import { useEffect, useRef, useState, type ReactNode } from 'react'
import { useLocation } from 'react-router'
import { alertas, cobranzas, pedidos, proveedores } from '../api/recursos'
import { AvisosContexto, type Avisos } from '../avisos-contexto'

/** Fuera del inicio, como mucho una consulta por minuto aunque se cambie de pantalla seguido. */
const CADA_MILISEGUNDOS = 60_000

/**
 * Carga los contadores (pedidos pendientes, por comprar, cobros vencidos, deudas con proveedores y alertas) para el
 * menú y el inicio. Se vuelven a pedir siempre al entrar al inicio y, en las demás pantallas, como mucho una vez por
 * minuto. Si alguno falla, ese contador no se muestra y la app sigue igual.
 */
export function AvisosProvider({ children }: { children: ReactNode }) {
  const [avisos, setAvisos] = useState<Avisos>({})
  const ultima = useRef(0)
  const { pathname } = useLocation()

  useEffect(() => {
    if (pathname !== '/' && Date.now() - ultima.current < CADA_MILISEGUNDOS) {
      return
    }
    ultima.current = Date.now()
    // Sin cancelar al cambiar de pantalla: el proveedor sigue montado y los contadores llegan igual
    void Promise.allSettled([
      pedidos.listar('BORRADOR', 1),
      pedidos.porComprar(),
      cobranzas.obtener(),
      proveedores.resumen(),
      Promise.all([alertas.stockBajo(), alertas.porVencer(), alertas.vencidos()]),
    ]).then(([pendientes, porComprar, cobros, deudas, listas]) => {
      setAvisos({
        pendientes: pendientes.status === 'fulfilled' ? pendientes.value.totalElementos : undefined,
        porComprar:
          porComprar.status === 'fulfilled'
            ? porComprar.value.productos.length + porComprar.value.noRegistrados.length
            : undefined,
        cobrosVencidos: cobros.status === 'fulfilled' ? cobros.value.clientesVencidos : undefined,
        deudasPorPagar: deudas.status === 'fulfilled' ? deudas.value.deudasPorPagar : undefined,
        alertas: listas.status === 'fulfilled' ? listas.value.reduce((suma, l) => suma + l.length, 0) : undefined,
      })
    })
  }, [pathname])

  return <AvisosContexto.Provider value={avisos}>{children}</AvisosContexto.Provider>
}

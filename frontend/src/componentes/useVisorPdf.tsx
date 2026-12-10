import { useState, type ReactNode } from 'react'
import { construirUrl, descargar } from '../api/http'
import { compartirODescargar, esPantallaTactil } from '../util/archivos'
import { VisorPdf } from './VisorPdf'

interface Abierto {
  archivo: Blob
  nombre: string
  titulo: string
}

/**
 * Abrir un PDF de la API para verlo:
 * - En el celular: vista previa dentro de la app, con el botón Compartir (WhatsApp, Imprimir, Archivos).
 * - En la PC: en otra pestaña del navegador, que ya trae Imprimir y Descargar. Con `esperar`, el error (si lo hay)
 *   se avisa en la app y no en la pestaña: para los PDF que pueden no salir por lo que se escribió.
 *
 * Devuelve `abrir` y el `visor`, que la pantalla debe dibujar (no muestra nada mientras está cerrado).
 */
export function useVisorPdf(): {
  abrir: (ruta: string, nombre: string, titulo: string, opciones?: { esperar?: boolean }) => Promise<void>
  visor: ReactNode
} {
  const [abierto, setAbierto] = useState<Abierto | null>(null)

  async function abrir(ruta: string, nombre: string, titulo: string, { esperar = false } = {}) {
    if (!esPantallaTactil()) {
      if (esperar) {
        await abrirAlLlegar(ruta, nombre)
        return
      }
      // Se abre en el mismo clic (si se espera la descarga, el navegador lo bloquea como ventana emergente)
      window.open(construirUrl(ruta), '_blank', 'noopener')
      return
    }
    setAbierto({ archivo: await descargar(ruta), nombre, titulo })
  }

  const visor = abierto && (
    <VisorPdf
      archivo={abierto.archivo}
      nombre={abierto.nombre}
      titulo={abierto.titulo}
      onCerrar={() => setAbierto(null)}
      onFallo={() => {
        // Este celular no puede mostrar la vista previa: se comparte directo, como antes
        setAbierto(null)
        void compartirODescargar(abierto.archivo, abierto.nombre)
      }}
    />
  )

  return { abrir, visor }
}

/**
 * La pestaña se abre en el mismo clic (si no, el navegador la bloquea) y el PDF se pone cuando llega; si la API
 * responde con un error, la pestaña se cierra y el error sigue hacia la pantalla.
 */
async function abrirAlLlegar(ruta: string, nombre: string) {
  const pestana = window.open('', '_blank')
  if (pestana) {
    pestana.opener = null
    pestana.document.title = nombre
    pestana.document.body.textContent = 'Preparando…'
  }
  let archivo: Blob
  try {
    archivo = await descargar(ruta)
  } catch (error) {
    pestana?.close()
    throw error
  }
  if (pestana) {
    // No se libera: la pestaña lo usa al Descargar o Imprimir (es poco y se libera al cerrar la app)
    pestana.location.href = URL.createObjectURL(archivo)
  } else {
    await compartirODescargar(archivo, nombre)
  }
}

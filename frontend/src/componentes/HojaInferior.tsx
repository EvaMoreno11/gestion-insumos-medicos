import { useEffect, useId, type ReactNode } from 'react'

/**
 * Hoja que sube desde abajo (en la PC, un cuadro al centro) para confirmar algo. Con Escape se cierra: mientras
 * se espera la respuesta, `onCerrar` debe no hacer nada.
 */
export function HojaInferior({
  titulo,
  onCerrar,
  children,
}: {
  titulo: string
  onCerrar: () => void
  children: ReactNode
}) {
  const id = useId()

  useEffect(() => {
    const alPresionar = (e: KeyboardEvent) => e.key === 'Escape' && onCerrar()
    window.addEventListener('keydown', alPresionar)
    return () => window.removeEventListener('keydown', alPresionar)
  }, [onCerrar])

  return (
    <div
      className="fixed inset-0 z-50 flex items-end justify-center bg-noche/50 sm:items-center sm:p-4"
      role="dialog"
      aria-modal="true"
      aria-labelledby={id}
    >
      <div className="max-h-[92dvh] w-full max-w-lg overflow-y-auto rounded-t-2xl bg-white p-4 pb-[max(1rem,env(safe-area-inset-bottom))] sm:rounded-2xl">
        <h2 id={id} className="text-lg font-bold">
          {titulo}
        </h2>
        {children}
      </div>
    </div>
  )
}

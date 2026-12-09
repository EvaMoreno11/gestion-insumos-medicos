import { useEffect, useState } from 'react'
import { mensajeDe } from '../api/http'
import { facturacion, type DatosCuenta } from '../api/recursos'
import type { CertificadoDigital, ConfiguracionFacturacion as Configuracion, CuentaBancaria } from '../api/tipos'
import { avisoCertificado } from '../util/facturas'
import { Aviso, Boton, Campo, Etiqueta, Tarjeta } from './basicos'

/**
 * En Configuración: los datos con los que se factura y las cuentas bancarias que salen al final de la factura. Si la
 * facturación está apagada, no se muestra nada.
 */
export function ConfiguracionFacturacion() {
  const [configuracion, setConfiguracion] = useState<Configuracion | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    facturacion
      .obtener()
      .then(setConfiguracion)
      .catch((e: unknown) => setError(mensajeDe(e)))
  }, [])

  if (error) {
    return <Aviso tipo="error">{error}</Aviso>
  }
  if (!configuracion || configuracion.ambiente === 'APAGADO') {
    return null
  }
  return (
    <>
      <DatosFacturacion configuracion={configuracion} onGuardado={setConfiguracion} />
      <CuentasBancarias cuentas={configuracion.cuentas} onCambio={setConfiguracion} />
    </>
  )
}

function DatosFacturacion({
  configuracion,
  onGuardado,
}: {
  configuracion: Configuracion
  onGuardado: (c: Configuracion) => void
}) {
  const [ruc, setRuc] = useState(configuracion.ruc ?? '')
  const [razonSocial, setRazonSocial] = useState(configuracion.razonSocial ?? '')
  const [descripcion, setDescripcion] = useState(configuracion.descripcion ?? '')
  const [correo, setCorreo] = useState(configuracion.correo ?? '')
  const [serieFactura, setSerieFactura] = useState(configuracion.serieFactura)
  const [serieBoleta, setSerieBoleta] = useState(configuracion.serieBoleta)
  const [serieNotaFactura, setSerieNotaFactura] = useState(configuracion.serieNotaFactura)
  const [serieNotaBoleta, setSerieNotaBoleta] = useState(configuracion.serieNotaBoleta)
  const [ocupado, setOcupado] = useState(false)
  const [mensaje, setMensaje] = useState<{ tipo: 'error' | 'exito'; texto: string } | null>(null)

  const serieValida = (serie: string, letra: string) => new RegExp(`^${letra}[A-Z0-9]{3}$`).test(serie)
  const listo =
    /^\d{11}$/.test(ruc) &&
    razonSocial.trim() !== '' &&
    serieValida(serieFactura, 'F') &&
    serieValida(serieBoleta, 'B') &&
    serieValida(serieNotaFactura, 'F') &&
    serieValida(serieNotaBoleta, 'B')

  return (
    <Tarjeta>
      <div className="flex items-start justify-between gap-2">
        <h2 className="font-semibold">Facturación</h2>
        {configuracion.ambiente === 'PRUEBAS' && <Etiqueta color="gris">Prueba</Etiqueta>}
      </div>
      <p className="mb-3 text-sm text-slate-500">Con estos datos salen las facturas y boletas.</p>
      {configuracion.certificado && <Certificado certificado={configuracion.certificado} />}
      <form
        className="space-y-3"
        onSubmit={(e) => {
          e.preventDefault()
          if (!listo) {
            return
          }
          setOcupado(true)
          setMensaje(null)
          facturacion
            .guardar({
              ruc,
              razonSocial,
              descripcion: descripcion.trim() || null,
              correo: correo.trim() || null,
              serieFactura,
              serieBoleta,
              serieNotaFactura,
              serieNotaBoleta,
            })
            .then((c) => {
              onGuardado(c)
              setMensaje({ tipo: 'exito', texto: 'Datos de facturación guardados.' })
            })
            .catch((e: unknown) => setMensaje({ tipo: 'error', texto: mensajeDe(e) }))
            .finally(() => setOcupado(false))
        }}
      >
        {mensaje && <Aviso tipo={mensaje.tipo}>{mensaje.texto}</Aviso>}
        <Campo
          etiqueta="RUC"
          inputMode="numeric"
          value={ruc}
          onChange={(e) => setRuc(e.target.value.replace(/\D/g, '').slice(0, 11))}
        />
        <Campo
          etiqueta="Razón social"
          value={razonSocial}
          onChange={(e) => setRazonSocial(e.target.value)}
          ayuda="Como figura en la ficha RUC"
        />
        <div>
          <label htmlFor="descripcion-negocio" className="mb-1 block text-sm font-medium text-slate-700">
            Descripción del negocio
          </label>
          <textarea
            id="descripcion-negocio"
            rows={3}
            maxLength={300}
            value={descripcion}
            onChange={(e) => setDescripcion(e.target.value)}
            aria-describedby="descripcion-negocio-ayuda"
            className="block w-full rounded-xl border border-slate-300 bg-white px-3 py-3 text-slate-900 focus:border-marca focus:outline-none focus:ring-2 focus:ring-marca/20"
          />
          <span id="descripcion-negocio-ayuda" className="mt-1 block text-sm text-slate-500">
            Sale en la factura, no en la nota de pedido
          </span>
        </div>
        <Campo etiqueta="Correo" type="email" value={correo} onChange={(e) => setCorreo(e.target.value)} />
        <div className="grid grid-cols-2 gap-3">
          <Campo
            etiqueta="Serie de facturas"
            value={serieFactura}
            onChange={(e) => setSerieFactura(e.target.value.toUpperCase().slice(0, 4))}
            error={serieValida(serieFactura, 'F') ? undefined : 'F y 3 letras o números'}
          />
          <Campo
            etiqueta="Serie de boletas"
            value={serieBoleta}
            onChange={(e) => setSerieBoleta(e.target.value.toUpperCase().slice(0, 4))}
            error={serieValida(serieBoleta, 'B') ? undefined : 'B y 3 letras o números'}
          />
          <Campo
            etiqueta="Notas de crédito de facturas"
            value={serieNotaFactura}
            onChange={(e) => setSerieNotaFactura(e.target.value.toUpperCase().slice(0, 4))}
            error={serieValida(serieNotaFactura, 'F') ? undefined : 'F y 3 letras o números'}
          />
          <Campo
            etiqueta="Notas de crédito de boletas"
            value={serieNotaBoleta}
            onChange={(e) => setSerieNotaBoleta(e.target.value.toUpperCase().slice(0, 4))}
            error={serieValida(serieNotaBoleta, 'B') ? undefined : 'B y 3 letras o números'}
          />
        </div>
        <Boton type="submit" ancho disabled={ocupado || !listo}>
          Guardar datos de facturación
        </Boton>
      </form>
    </Tarjeta>
  )
}

/** Hasta cuándo vale el certificado digital; un mes antes de que venza, un aviso. */
function Certificado({ certificado }: { certificado: CertificadoDigital }) {
  const aviso = avisoCertificado(certificado)
  return aviso.tipo === 'normal' ? (
    <p className="mb-3 text-sm text-slate-600">{aviso.texto}</p>
  ) : (
    <div className="mb-3">
      <Aviso tipo={aviso.tipo}>{aviso.texto}</Aviso>
    </div>
  )
}

function CuentasBancarias({
  cuentas,
  onCambio,
}: {
  cuentas: CuentaBancaria[]
  onCambio: (c: Configuracion) => void
}) {
  const [editando, setEditando] = useState<number | 'nueva' | null>(null)

  return (
    <Tarjeta>
      <h2 className="font-semibold">Cuentas bancarias</h2>
      <p className="mb-1 text-sm text-slate-500">Salen al final de la factura.</p>
      <ul className="divide-y divide-slate-100">
        {cuentas.map((c) => (
          <li key={c.id} className="py-3">
            {editando === c.id ? (
              <FormularioCuenta
                cuenta={c}
                onListo={(configuracion) => {
                  if (configuracion) {
                    onCambio(configuracion)
                  }
                  setEditando(null)
                }}
              />
            ) : (
              <div className="flex items-start justify-between gap-3">
                <div className="min-w-0">
                  <p className="font-semibold">{c.banco}</p>
                  <p className="text-sm text-slate-500">Cuenta {c.numero}</p>
                  {c.cci && <p className="text-sm text-slate-500">CCI {c.cci}</p>}
                </div>
                <Boton variante="texto" className="-mt-2 min-h-10 shrink-0 px-2" onClick={() => setEditando(c.id)}>
                  Editar
                </Boton>
              </div>
            )}
          </li>
        ))}
      </ul>
      {editando === 'nueva' ? (
        <div className="border-t border-slate-100 pt-3">
          <FormularioCuenta
            onListo={(configuracion) => {
              if (configuracion) {
                onCambio(configuracion)
              }
              setEditando(null)
            }}
          />
        </div>
      ) : (
        <Boton variante="contorno" ancho className="mt-2" onClick={() => setEditando('nueva')}>
          + Agregar cuenta
        </Boton>
      )}
    </Tarjeta>
  )
}

/** Agregar o cambiar una cuenta, con el logo del banco. */
function FormularioCuenta({
  cuenta,
  onListo,
}: {
  cuenta?: CuentaBancaria
  /** Con la configuración nueva si se guardó algo; null si solo se cerró */
  onListo: (configuracion: Configuracion | null) => void
}) {
  const [banco, setBanco] = useState(cuenta?.banco ?? '')
  const [numero, setNumero] = useState(cuenta?.numero ?? '')
  const [cci, setCci] = useState(cuenta?.cci ?? '')
  const [logo, setLogo] = useState<string | null>(null)
  const [conLogo, setConLogo] = useState(cuenta?.conLogo ?? false)
  const [vuelta, setVuelta] = useState(0)
  const [ocupado, setOcupado] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [cambios, setCambios] = useState<Configuracion | null>(null)

  useEffect(() => {
    if (!cuenta || !conLogo) {
      return
    }
    let direccion: string | null = null
    let vigente = true
    facturacion
      .logoCuenta(cuenta.id)
      .then((imagen) => {
        if (vigente) {
          direccion = imagen && URL.createObjectURL(imagen)
          setLogo(direccion)
        }
      })
      .catch((e: unknown) => setError(mensajeDe(e)))
    return () => {
      vigente = false
      if (direccion) {
        URL.revokeObjectURL(direccion)
      }
    }
  }, [cuenta, conLogo, vuelta])

  async function hacer(accion: () => Promise<Configuracion>, cerrar: boolean) {
    setOcupado(true)
    setError(null)
    try {
      const configuracion = await accion()
      setCambios(configuracion)
      if (cerrar) {
        onListo(configuracion)
      } else if (cuenta) {
        setConLogo(configuracion.cuentas.find((c) => c.id === cuenta.id)?.conLogo ?? false)
        setVuelta((v) => v + 1)
      }
    } catch (e) {
      setError(mensajeDe(e))
    } finally {
      setOcupado(false)
    }
  }

  const logoVisible = conLogo ? logo : null
  const datos: DatosCuenta = { banco, numero, cci: cci.trim() || null }
  const listo = banco.trim() !== '' && numero.trim() !== ''

  return (
    <form
      className="space-y-3"
      onSubmit={(e) => {
        e.preventDefault()
        if (listo) {
          void hacer(
            () => (cuenta ? facturacion.cambiarCuenta(cuenta.id, datos) : facturacion.agregarCuenta(datos)),
            true,
          )
        }
      }}
    >
      {error && <Aviso tipo="error">{error}</Aviso>}
      <Campo etiqueta="Banco" value={banco} onChange={(e) => setBanco(e.target.value)} />
      <Campo etiqueta="Número de cuenta (soles)" value={numero} onChange={(e) => setNumero(e.target.value)} />
      <Campo etiqueta="CCI" value={cci} onChange={(e) => setCci(e.target.value)} />
      {cuenta && (
        <div className="space-y-2">
          {logoVisible && (
            <div className="flex justify-center rounded-xl border border-slate-200 bg-blanco p-3">
              <img src={logoVisible} alt={`Logo de ${cuenta.banco}`} className="max-h-12 max-w-full" />
            </div>
          )}
          <label className="block">
            <span className="mb-1 block text-sm font-medium text-slate-700">
              {logoVisible ? 'Cambiar logo del banco (PNG o JPG)' : 'Logo del banco (PNG o JPG)'}
            </span>
            <input
              type="file"
              accept="image/png,image/jpeg"
              disabled={ocupado}
              onChange={(e) => {
                const archivo = e.target.files?.[0]
                e.target.value = ''
                if (archivo) {
                  void hacer(() => facturacion.subirLogoCuenta(cuenta.id, archivo), false)
                }
              }}
              className="block w-full text-sm file:mr-3 file:min-h-11 file:rounded-xl file:border-0 file:bg-marca-claro file:px-4 file:font-semibold file:text-marca"
            />
          </label>
          {logoVisible && (
            <Boton
              variante="texto"
              className="min-h-10 px-1 text-sm"
              disabled={ocupado}
              onClick={() => void hacer(() => facturacion.quitarLogoCuenta(cuenta.id), false)}
            >
              Quitar logo (sale el nombre del banco)
            </Boton>
          )}
        </div>
      )}
      <div className="flex gap-2">
        <Boton type="submit" className="flex-1" disabled={ocupado || !listo}>
          {cuenta ? 'Guardar' : 'Agregar'}
        </Boton>
        <Boton variante="secundario" disabled={ocupado} onClick={() => onListo(cambios)}>
          Cancelar
        </Boton>
      </div>
      {cuenta && (
        <Boton
          variante="peligro"
          ancho
          disabled={ocupado}
          onClick={() => {
            if (window.confirm(`¿Quitar la cuenta de ${cuenta.banco} de las facturas?`)) {
              void hacer(() => facturacion.quitarCuenta(cuenta.id), true)
            }
          }}
        >
          Quitar cuenta
        </Boton>
      )}
    </form>
  )
}

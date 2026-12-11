// Facturar un pedido despachado en un iPhone emulado, con un SUNAT de mentira en esta computadora (puerto 8099);
// anular la factura con una nota de crédito, facturar de nuevo, descargar el .zip de Facturas y consultarla sin cuenta.
// La app debe estar en modo PRUEBAS y apuntar a él: SUNAT_AMBIENTE=PRUEBAS y
// SUNAT_URL_ENVIO=http://localhost:8099/envio. Si la facturación está apagada, solo revisa que no se vea nada.
import fs from 'node:fs'
import http from 'node:http'
import path from 'node:path'
import zlib from 'node:zlib'
import { devices } from 'playwright-core'
import { BASE, entrar, CAPTURAS as DIR } from '../util.mjs'

let pasos = 0
const ok = (t) => console.log('  ✓', t, ++pasos && '')

/** Un .zip con un solo archivo, sin comprimir: así responde SUNAT su constancia. */
function zip(nombre, contenido) {
  const datos = Buffer.from(contenido)
  const nombreB = Buffer.from(nombre)
  const crc = zlib.crc32(datos)
  const local = Buffer.alloc(30)
  local.writeUInt32LE(0x04034b50, 0)
  local.writeUInt16LE(20, 4)
  local.writeUInt32LE(crc, 14)
  local.writeUInt32LE(datos.length, 18)
  local.writeUInt32LE(datos.length, 22)
  local.writeUInt16LE(nombreB.length, 26)
  const central = Buffer.alloc(46)
  central.writeUInt32LE(0x02014b50, 0)
  central.writeUInt16LE(20, 4)
  central.writeUInt16LE(20, 6)
  central.writeUInt32LE(crc, 16)
  central.writeUInt32LE(datos.length, 20)
  central.writeUInt32LE(datos.length, 24)
  central.writeUInt16LE(nombreB.length, 28)
  const fin = Buffer.alloc(22)
  fin.writeUInt32LE(0x06054b50, 0)
  fin.writeUInt16LE(1, 8)
  fin.writeUInt16LE(1, 10)
  fin.writeUInt32LE(46 + nombreB.length, 12)
  fin.writeUInt32LE(30 + nombreB.length + datos.length, 16)
  return Buffer.concat([local, nombreB, datos, central, nombreB, fin])
}

const ACEPTADA = `<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><applicationResponse>${zip(
  'R-constancia.xml',
  '<ApplicationResponse><ResponseCode>0</ResponseCode><Description>Ha sido aceptada</Description></ApplicationResponse>',
).toString('base64')}</applicationResponse></s:Body></s:Envelope>`

/** Responde "no disponible" las primeras veces que se le pida y después acepta. */
function sunatDeMentira(caidas) {
  const recibidos = []
  const servidor = http.createServer((pedido, respuesta) => {
    let cuerpo = ''
    pedido.on('data', (parte) => (cuerpo += parte))
    pedido.on('end', () => {
      recibidos.push(cuerpo)
      if (recibidos.length <= caidas) {
        respuesta.writeHead(503).end('<html>Servicio no disponible</html>')
      } else {
        respuesta.writeHead(200, { 'Content-Type': 'text/xml' }).end(ACEPTADA)
      }
    })
  })
  return new Promise((listo) => servidor.listen(8099, () => listo({ recibidos, cerrar: () => servidor.close() })))
}

/** Un RUC que pasa el dígito verificador, distinto en cada corrida (el RUC de un cliente no se repite). */
function rucAlAzar() {
  const diez = '20' + String(Math.floor(Math.random() * 1e8)).padStart(8, '0')
  const suma = [5, 4, 3, 2, 7, 6, 5, 4, 3, 2].reduce((total, peso, i) => total + peso * Number(diez[i]), 0)
  return diez + ((11 - (suma % 11)) % 10)
}

export default async function prueba(navegador) {
  const contexto = await navegador.newContext({ ...devices['iPhone 14'], deviceScaleFactor: 1, locale: 'es-PE' })
  const p = await contexto.newPage()
  p.setDefaultTimeout(20000)
  const errores = []
  p.on('pageerror', (e) => errores.push(String(e)))
  p.on('dialog', (d) => d.accept()) // "¿Emitir la factura…?"
  const foto = (n) => p.screenshot({ path: path.join(DIR, `factura-${n}.png`), fullPage: true })
  const s = String(Date.now()).slice(-5)
  const ruc = rucAlAzar()

  const api = (ruta, metodo = 'GET', cuerpo) =>
    p.evaluate(
      async ({ ruta, metodo, cuerpo }) => {
        const token = document.cookie.split('; ').find((c) => c.startsWith('XSRF-TOKEN='))?.split('=')[1]
        const r = await fetch(ruta, {
          method: metodo,
          headers: { 'Content-Type': 'application/json', ...(token ? { 'X-XSRF-TOKEN': decodeURIComponent(token) } : {}) },
          body: cuerpo ? JSON.stringify(cuerpo) : undefined,
        })
        const texto = await r.text()
        if (!r.ok) throw new Error(`${metodo} ${ruta}: ${r.status} ${texto}`)
        return texto ? JSON.parse(texto) : null
      },
      { ruta, metodo, cuerpo },
    )

  await entrar(p)
  const categorias = await api('/api/categorias')
  const guantes = await api('/api/productos', 'POST', {
    nombre: `GUANTES FACT E2E ${s}`, marca: 'MARCA E2E', categoriaId: categorias[0].id,
    presentacion: 'Caja x 100', unidadMedida: 'Caja', costo: 10,
  })
  await api('/api/movimientos/entrada', 'POST', { productoId: guantes.id, numeroLote: `GF-${s}`, fechaVencimiento: '2029-06-30', cantidad: 30, costo: 10 })
  const cliente = await api('/api/clientes', 'POST', {
    nombre: `Botica Fact ${s}`, rucDni: ruc, porcentaje: 18,
    locales: [{ nombre: 'Local Norte', direccion: 'Av. Prueba 456' }, { nombre: 'Local Sur', direccion: 'Av. Prueba 789' }],
  })
  const [norte, sur] = ['Local Norte', 'Local Sur'].map((n) => cliente.locales.find((l) => l.nombre === n).id)
  const despachado = async (documento, localId = norte) => {
    const pedido = await api('/api/pedidos', 'POST', { clienteId: cliente.id, localId, documento })
    await api(`/api/pedidos/${pedido.id}/items`, 'POST', { productoId: guantes.id, cantidad: 5 })
    await api(`/api/pedidos/${pedido.id}/despachar`, 'POST', {})
    return pedido
  }
  const pedido = await despachado('NOTA')
  await api(`/api/pedidos/${pedido.id}/plazo`, 'PUT', { plazoDias: 30 })
  const tarjeta = p.getByText('Sin facturar')

  if ((await api('/api/facturacion')).ambiente === 'APAGADO') {
    await p.goto(`${BASE}/pedidos/${pedido.id}`)
    await p.getByText('Despachado el').waitFor()
    if (await tarjeta.count()) throw new Error('con la facturación apagada no debería verse la tarjeta')
    await p.goto(`${BASE}/configuracion`)
    await p.getByRole('heading', { name: 'Logo' }).waitFor()
    if (await p.getByRole('heading', { name: 'Facturación' }).count()) throw new Error('no debería verse Facturación')
    await p.getByRole('button', { name: 'Abrir el menú' }).click()
    await p.getByRole('dialog', { name: 'Menú' }).getByRole('link', { name: /Cobranzas/ }).waitFor()
    if (await p.getByRole('dialog', { name: 'Menú' }).getByRole('link', { name: /Facturas/ }).count()) {
      throw new Error('el menú no debería tener Facturas')
    }
    ok('facturación apagada: no se ve nada (para probar todo: SUNAT_AMBIENTE=PRUEBAS)')
    return
  }

  const sunat = await sunatDeMentira(1)
  try {
    // ---------------------------------------------------------------- Configuración
    await p.goto(`${BASE}/configuracion`)
    await p.getByRole('heading', { name: 'Facturación' }).waitFor()
    await p.getByLabel('RUC', { exact: true }).fill('20000000001')
    await p.getByLabel('Razón social').fill('EMPRESA DEMO S.A.C.')
    await p.getByLabel('Descripción del negocio').fill('Venta de insumos de ejemplo')
    await p.getByRole('button', { name: 'Guardar datos de facturación' }).click()
    await p.getByText('Datos de facturación guardados.').waitFor()
    await p.getByText(/^Certificado digital: vale hasta el \d\d\/\d\d\/\d{4}$/).waitFor()
    ok('en Configuración se escriben el RUC y la razón social, y se ve hasta cuándo vale el certificado')

    const cuentas = await api('/api/facturacion')
    for (const c of cuentas.cuentas) await api(`/api/facturacion/cuentas/${c.id}`, 'DELETE')
    await p.reload()
    await p.getByRole('button', { name: '+ Agregar cuenta' }).click()
    await p.getByLabel('Banco', { exact: true }).fill('Banco Demo')
    await p.getByLabel('Número de cuenta (soles)').fill('000-0000000-0-01')
    await p.getByLabel('CCI', { exact: true }).fill('002-000-000000000001-01')
    await p.getByRole('button', { name: 'Agregar', exact: true }).click()
    await p.getByText('Cuenta 000-0000000-0-01').waitFor()
    await p.getByRole('button', { name: 'Editar', exact: true }).click()
    const png = await p.evaluate(() => {
      const c = document.createElement('canvas')
      c.width = 300
      c.height = 80
      const ctx = c.getContext('2d')
      ctx.fillStyle = '#0033aa'
      ctx.fillRect(0, 0, 300, 80)
      return c.toDataURL('image/png').split(',')[1]
    })
    await p.getByLabel('Logo del banco (PNG o JPG)').setInputFiles({ name: 'banco.png', mimeType: 'image/png', buffer: Buffer.from(png, 'base64') })
    await p.getByRole('img', { name: 'Logo de Banco Demo' }).waitFor()
    await foto('configuracion')
    await p.getByRole('button', { name: 'Guardar', exact: true }).click()
    await p.getByText('Cuenta 000-0000000-0-01').waitFor()
    ok('se agrega la cuenta del banco con su logo')

    // ---------------------------------------------------------------- Facturar
    await p.goto(`${BASE}/pedidos/${pedido.id}`)
    await tarjeta.waitFor()
    await p.getByRole('button', { name: 'Facturar', exact: true }).click()
    await p.getByRole('radio', { name: 'Factura' }).and(p.locator('[aria-checked="true"]')).waitFor()
    await p.getByText(`RUC ${ruc}`).waitFor()
    await p.getByText('Local: Local Norte').waitFor()
    await p.getByText('Av. Prueba 456').waitFor()
    await p.getByText(/30 días · vence el/).waitFor()
    await p.getByText(`LOTE: GF-${s} VCTO: 06/2029`).waitFor()
    await p.getByText(/^\d+ Caja × \d+\.\d{2}$/).first().waitFor()
    await foto('facturar')
    ok('Facturar propone factura al crédito con el RUC del cliente, su local y su dirección, los lotes y la unidad de cada producto')

    await p.getByRole('button', { name: 'Ver vista previa' }).click()
    await p.getByRole('dialog').locator('canvas').first().waitFor()
    await p.screenshot({ path: path.join(DIR, 'factura-vista-previa.png') })
    await p.getByRole('dialog').getByRole('button', { name: 'Cerrar' }).click()
    if (sunat.recibidos.length !== 0) throw new Error('la vista previa no debe enviarse a SUNAT')
    ok('"Ver vista previa" muestra el PDF sin emitirlo ni enviarlo a SUNAT')

    await p.getByRole('button', { name: 'Editar', exact: true }).click()
    await p.getByLabel('RUC').fill('')
    await p.getByRole('button', { name: 'Ver vista previa' }).click()
    await p.getByText('Para una factura hace falta el RUC del cliente').waitFor()
    await p.getByLabel('RUC').fill(ruc)
    ok('la vista previa avisa lo que falta, como al emitir')

    await p.getByLabel('Razón social').fill('BOTICA EL EJEMPLO S.A.C.')
    await p.getByLabel('Dirección').fill('Av. Prueba 456 - Lima')
    await p.getByRole('button', { name: 'Emitir factura' }).click()
    await p.getByText('Por enviar').waitFor()
    await p.getByText('La app volverá a enviarla sola').waitFor()
    await foto('por-enviar')
    ok('si SUNAT no responde, queda "Por enviar" con su número')

    // En Pedidos → Despachados, la tarjeta del pedido dice cómo va su factura
    const nota = (await api(`/api/pedidos/${pedido.id}`)).numero
    const enDespachados = async (etiqueta) => {
      await p.goto(`${BASE}/pedidos?estado=DESPACHADO&buscar=${encodeURIComponent(nota)}`)
      await p.getByRole('link', { name: new RegExp(`N° ${nota}`) }).getByText(etiqueta, { exact: true }).waitFor()
    }
    await enDespachados('Por enviar a SUNAT')
    await p.screenshot({ path: path.join(DIR, 'factura-despachados-por-enviar.png') })
    await p.goto(`${BASE}/pedidos/${pedido.id}`)

    await p.getByRole('button', { name: 'Enviar ahora' }).click()
    await p.getByText('Aceptada').waitFor()
    const numero = await p.getByText(/^F002-\d{6}$/).textContent()
    if (sunat.recibidos.length !== 2) throw new Error(`SUNAT debió recibirla 2 veces: ${sunat.recibidos.length}`)
    await foto('aceptada')
    ok(`al reenviarla, SUNAT la acepta: ${numero}`)

    await enDespachados('Facturado')
    await p.screenshot({ path: path.join(DIR, 'factura-despachados-facturado.png') })
    ok('en Despachados, la tarjeta dice "Por enviar a SUNAT" y luego "Facturado"')
    await p.goto(`${BASE}/pedidos/${pedido.id}`)

    await p.getByRole('button', { name: 'Ver factura' }).click()
    await p.getByRole('dialog').locator('canvas').first().waitFor()
    await p.screenshot({ path: path.join(DIR, 'factura-pdf.png') })
    await p.getByRole('dialog').getByRole('button', { name: 'Cerrar' }).click()
    ok('"Ver factura" muestra el PDF')

    // ---------------------------------------------------------------- Anular
    await p.getByRole('button', { name: 'Corregir' }).click()
    let hoja = p.getByRole('dialog', { name: 'Esta nota ya tiene factura' })
    await hoja.getByText(`Se anula la factura ${numero}`).waitFor()
    const motivo = await hoja.getByLabel('Motivo (sale en la nota de crédito)').inputValue()
    if (motivo !== 'Corrección de la nota de pedido') throw new Error(`motivo propuesto: ${motivo}`)
    await foto('corregir-facturada')
    await hoja.getByRole('button', { name: 'Cancelar' }).click()
    await hoja.waitFor({ state: 'detached' })
    ok('Corregir una nota facturada propone anular la factura primero')

    await p.getByRole('button', { name: 'Anular', exact: true }).click()
    hoja = p.getByRole('dialog', { name: `Anular la factura ${numero}` })
    await hoja.getByLabel('Motivo (sale en la nota de crédito)').fill('El cliente devolvió el pedido')
    await foto('anular')
    await hoja.getByRole('button', { name: 'Emitir nota de crédito' }).click()
    await p.getByText('Anulada', { exact: true }).waitFor()
    const notaCredito = await p.getByText(/^FC02-\d{6}$/).textContent()
    await p.getByText('El cliente devolvió el pedido').waitFor()
    if (sunat.recibidos.length !== 3) throw new Error(`SUNAT debió recibir 3 envíos: ${sunat.recibidos.length}`)
    if (!sunat.recibidos[2].includes('-07-FC02-')) throw new Error('el tercer envío debió ser la nota de crédito')
    await foto('anulada')
    ok(`"Anular" emite la nota de crédito ${notaCredito}: la factura queda anulada`)

    await p.getByRole('button', { name: 'Ver nota de crédito' }).click()
    await p.getByRole('dialog').locator('canvas').first().waitFor()
    await p.getByRole('dialog').getByRole('button', { name: 'Cerrar' }).click()
    ok('"Ver nota de crédito" muestra su PDF')

    await p.getByRole('button', { name: 'Facturar de nuevo' }).click()
    await p.getByRole('button', { name: 'Emitir factura' }).click()
    await p.getByRole('button', { name: 'Anular', exact: true }).waitFor()
    const nueva = await p.getByText(/^F002-\d{6}$/).textContent()
    if (nueva === numero) throw new Error('debió salir otra factura')
    ok(`"Facturar de nuevo" emite otra factura: ${nueva}`)

    // "Anular y corregir": la nota de crédito y, si SUNAT la acepta, la corrección
    const otro = await despachado('NOTA')
    const propuesta = await api(`/api/facturacion/pedidos/${otro.id}`)
    const { tipo, documento, nombre, direccion, vence, total } = propuesta
    await api(`/api/facturacion/pedidos/${otro.id}`, 'POST', { tipo, documento, nombre, direccion, vence, total })
    await p.goto(`${BASE}/pedidos/${otro.id}`)
    await p.getByRole('button', { name: 'Corregir' }).click()
    await p.getByRole('dialog', { name: 'Esta nota ya tiene factura' }).getByRole('button', { name: 'Anular y corregir' }).click()
    await p.getByRole('heading', { name: /^Corregir/ }).waitFor()
    ok('"Anular y corregir" anula la factura y abre la corrección')

    // ---------------------------------------------------------------- Facturas
    await p.goto(`${BASE}/`)
    await p.getByRole('button', { name: 'Abrir el menú' }).click()
    await p.getByRole('dialog', { name: 'Menú' }).getByRole('link', { name: /Facturas/ }).click()
    await p.getByRole('tab', { name: 'Este mes', selected: true }).waitFor()
    await p.getByPlaceholder('Buscar cliente, RUC o número').fill(ruc)
    const filas = p.locator('a[href*="desde=facturas"]')
    await p.waitForFunction(() => document.querySelectorAll('a[href*="desde=facturas"]').length === 5)
    await filas.filter({ hasText: notaCredito }).getByText(`anula ${numero}`).waitFor()
    await filas.filter({ hasText: notaCredito }).getByText(/^−S\/ /).waitFor()
    await filas.filter({ has: p.getByText(numero, { exact: true }) }).getByText('Anulada').waitFor()
    // Lo facturado al cliente: solo la factura nueva (las anuladas se restan con su nota de crédito)
    const vigente = (await api(`/api/pedidos/${pedido.id}`)).facturacion.comprobante.total
    const facturado = 'S/ ' + vigente.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
    await p.getByText('Facturado', { exact: true }).locator('..').getByText(facturado, { exact: true }).waitFor()
    await foto('lista')
    ok(`Facturas lista las 5 del cliente y lo facturado (${facturado}) ya descuenta las notas de crédito`)

    await p.getByRole('button', { name: 'Descargar', exact: true }).click()
    hoja = p.getByRole('dialog', { name: /^Descargar / })
    await hoja.getByText('Registro de ventas.xlsx').waitFor()
    await foto('descargar')
    const [descarga] = await Promise.all([
      p.waitForEvent('download'),
      hoja.getByRole('button', { name: 'Descargar', exact: true }).click(),
    ])
    if (!/^facturas-.+\.zip$/.test(descarga.suggestedFilename())) throw new Error(descarga.suggestedFilename())
    const destino = path.join(DIR, 'facturas.zip')
    await descarga.saveAs(destino)
    const contenido = fs.readFileSync(destino).toString('latin1')
    for (const parte of ['Registro de ventas.xlsx', `PDF/20000000001-07-${notaCredito}.pdf`, `XML/20000000001-01-${numero}.xml`, 'Constancias/R-']) {
      if (!contenido.includes(parte)) throw new Error(`el .zip no tiene ${parte}`)
    }
    ok(`"Descargar" baja ${descarga.suggestedFilename()} con el registro de ventas, PDF, XML y constancias`)

    // ---------------------------------------------------------------- Consulta pública, sin cuenta
    const hoy = new Date().toLocaleDateString('en-CA') // aaaa-mm-dd
    const delCliente = (await api(`/api/facturacion/comprobantes?desde=${hoy}&hasta=${hoy}&buscar=${ruc}`)).comprobantes.contenido
    const datosDe = (n) => delCliente.find((c) => c.numero === n)
    const publico = await navegador.newContext({ ...devices['iPhone 14'], deviceScaleFactor: 1, locale: 'es-PE' })
    const c = await publico.newPage()
    c.setDefaultTimeout(20000)
    c.on('pageerror', (e) => errores.push(String(e)))
    /** Como la consulta de SUNAT: la serie y el número sin los ceros; o el número completo pegado en la serie. */
    const consultar = async (n, total = datosDe(n).total, pegado = false) => {
      const [serie, correlativo] = n.split('-')
      if (pegado) {
        await c.getByLabel('Serie').fill(n.toLowerCase())
        const separado = [await c.getByLabel('Serie').inputValue(), await c.getByLabel('Número').inputValue()]
        if (separado.join('-') !== `${serie}-${Number(correlativo)}`) throw new Error(`no se separó: ${separado}`)
      } else {
        await c.getByLabel('Serie').fill(serie.toLowerCase())
        await c.getByLabel('Número').fill(String(Number(correlativo)))
      }
      await c.getByLabel('Fecha de emisión').fill(hoy)
      await c.getByLabel('Total (S/)').fill(String(total))
      await c.getByLabel('Tu RUC o DNI').fill(ruc)
      await c.getByRole('button', { name: 'Consultar' }).click()
    }
    await c.goto(`${BASE}/consulta`)
    await c.getByRole('heading', { name: 'Consulta tu comprobante' }).waitFor()
    await c.getByText('RUC 20000000001').waitFor()
    await consultar(nueva)
    await c.getByText('Aceptada por SUNAT').waitFor()
    await c.getByText(nueva, { exact: true }).waitFor()
    await c.getByText(`RUC ${ruc}`).waitFor()
    await c.screenshot({ path: path.join(DIR, 'consulta-aceptada.png'), fullPage: true })
    const [pdf] = await Promise.all([c.waitForEvent('download'), c.getByRole('link', { name: 'Descargar PDF' }).click()])
    if (pdf.suggestedFilename() !== `20000000001-01-${nueva}.pdf`) throw new Error(pdf.suggestedFilename())
    const [xml] = await Promise.all([c.waitForEvent('download'), c.getByRole('link', { name: 'Descargar XML' }).click()])
    if (!fs.readFileSync(await xml.path(), 'utf8').includes(nueva)) throw new Error('el XML no es de la factura')
    ok(`sin cuenta, el cliente consulta ${nueva} con la serie y el número sin ceros, y descarga el PDF y el XML`)

    await c.getByRole('button', { name: 'Consultar otro' }).click()
    await consultar(numero, undefined, true)
    await c.getByText(`Anulada con la nota de crédito ${notaCredito}`).waitFor()
    await c.screenshot({ path: path.join(DIR, 'consulta-anulada.png'), fullPage: true })
    await c.getByRole('button', { name: 'Consultar otro' }).click()
    await consultar(nueva, datosDe(nueva).total + 1)
    await c.getByText('No encontramos un comprobante con esos datos.').waitFor()
    ok('pegando el número completo se separa solo; la anulada dice con qué nota de crédito; con un dato equivocado no dice cuál')

    await c.goto(`${BASE}/facturas`)
    await c.getByText('Inicia sesión para continuar').waitFor()
    await publico.close()
    ok('sin cuenta, el resto de la app pide la contraseña')

    await p.goto(`${BASE}/pedidos/${(await despachado('NOTA')).id}/facturar`)
    await p.getByText('BOTICA EL EJEMPLO S.A.C.').waitFor()
    await p.getByText('Av. Prueba 456 - Lima').waitFor()
    await p.goto(`${BASE}/pedidos/${(await despachado('NOTA', sur)).id}/facturar`)
    await p.getByText('Local: Local Sur').waitFor()
    await p.getByText('BOTICA EL EJEMPLO S.A.C.').waitFor()
    await p.getByText('Av. Prueba 789').waitFor()
    await foto('facturar-otro-local')
    ok('la siguiente factura trae la razón social del cliente y la dirección de su local: la escrita en su última factura o la del local')

    await p.goto(`${BASE}/pedidos/${(await despachado('SOLO_TABLA')).id}`)
    await p.getByText('Despachado el').waitFor()
    if (await tarjeta.count()) throw new Error('un pedido "Solo tabla" no debería tener Facturar')
    ok('un pedido "Solo tabla" no se factura')
  } finally {
    sunat.cerrar()
  }
  if (errores.length) throw new Error('errores en la página: ' + errores.join(' | '))
  console.log(`\n${pasos} comprobaciones OK`)
}

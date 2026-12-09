// El logo se sube en Configuración, sale en el PDF de la nota y se puede quitar.
import path from 'node:path'
import { devices } from 'playwright-core'
import { BASE, entrar, sql, CAPTURAS as DIR } from '../util.mjs'

let pasos = 0
const ok = (t) => console.log('  ✓', t, ++pasos && '')

export default async function prueba(navegador) {
  const contexto = await navegador.newContext({ ...devices['iPhone 14'], locale: 'es-PE' })
  const p = await contexto.newPage()
  p.setDefaultTimeout(20000)
  const errores = []
  p.on('pageerror', (e) => errores.push(String(e)))
  p.on('dialog', (d) => d.accept()) // "¿Quitar el logo de los documentos?"
  const s = String(Date.now()).slice(-5)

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
  // Si la base de desarrollo ya tenía un logo, se deja como estaba al terminar
  const [anterior] = await sql('SELECT imagen FROM negocio_logo')
  await api('/api/negocio/logo', 'DELETE')

  const categoriaId = (await api('/api/categorias'))[0].id
  const producto = await api('/api/productos', 'POST', {
    nombre: `GASA LOGO E2E${s}`, marca: 'MARCA E2E', categoriaId, presentacion: 'Paquete', unidadMedida: 'Paquete', costo: 2,
  })
  await api('/api/movimientos/entrada', 'POST', { productoId: producto.id, numeroLote: `L${s}`, fechaVencimiento: '2029-03-31', cantidad: 10, costo: 2 })
  const cliente = await api('/api/clientes', 'POST', { nombre: `Botica Logo E2E ${s}`, porcentaje: 15, locales: [{ nombre: 'Principal', direccion: 'Av. Prueba 1' }] })
  const pedido = await api('/api/pedidos', 'POST', { clienteId: cliente.id })
  await api(`/api/pedidos/${pedido.id}/items`, 'POST', { productoId: producto.id, cantidad: 5 })
  await api(`/api/pedidos/${pedido.id}/despachar`, 'POST', {})

  /** Abre el PDF de la nota y cuenta los puntos fucsia: el resto del documento es blanco y negro. */
  const fucsiaEnLaNota = async (captura) => {
    await p.goto(`${BASE}/pedidos/${pedido.id}`)
    await p.getByRole('button', { name: 'PDF', exact: true }).click()
    const lienzo = p.getByRole('dialog').locator('canvas').first()
    await lienzo.waitFor()
    const puntos = await lienzo.evaluate((c) => {
      const datos = c.getContext('2d').getImageData(0, 0, c.width, c.height).data
      let fucsia = 0
      let oscuros = 0
      for (let i = 0; i < datos.length; i += 4) {
        if (datos[i] > 180 && datos[i + 1] < 60 && datos[i + 2] > 180) fucsia++
        else if (datos[i] < 128) oscuros++
      }
      return { fucsia, oscuros }
    })
    await p.screenshot({ path: path.join(DIR, captura) })
    if (puntos.oscuros < 500) throw new Error('la nota parece vacía: ' + JSON.stringify(puntos))
    return puntos.fucsia
  }

  if ((await fucsiaEnLaNota('nota-sin-logo.png')) !== 0) throw new Error('sin logo, la nota no debería tener color')
  ok('sin logo, la nota sale en blanco y negro')

  // ---------------------------------------------------------------- subir
  await p.goto(`${BASE}/configuracion`)
  const png = await p.evaluate(() => {
    const c = document.createElement('canvas')
    c.width = 1200
    c.height = 400
    const ctx = c.getContext('2d')
    ctx.fillStyle = '#ff00ff'
    ctx.fillRect(0, 0, c.width, c.height)
    return c.toDataURL('image/png').split(',')[1]
  })
  const logo = p.getByRole('img', { name: 'Logo del negocio' })
  await p.getByLabel('Subir logo (PNG o JPG)').setInputFiles({ name: 'nota.png', mimeType: 'image/png', buffer: Buffer.from('no es una imagen') })
  await p.getByText('No se pudo leer la imagen').waitFor()
  if (await logo.count()) throw new Error('un archivo que no es imagen no debería quedar de logo')
  ok('un archivo que no es una imagen se rechaza con un aviso')

  await p.getByLabel('Subir logo (PNG o JPG)').setInputFiles({ name: 'logo.png', mimeType: 'image/png', buffer: Buffer.from(png, 'base64') })
  await logo.waitFor()
  await p.getByLabel('Cambiar logo (PNG o JPG)').waitFor()
  if (await p.getByText('No se pudo leer la imagen').count()) throw new Error('el aviso anterior debería irse')
  await logo.scrollIntoViewIfNeeded()
  await p.screenshot({ path: path.join(DIR, 'configuracion-logo.png') })
  ok('al subir el logo se ve en Configuración')

  const conLogo = await fucsiaEnLaNota('nota-con-logo.png')
  if (conLogo < 500) throw new Error(`el logo no se ve en la nota (${conLogo} puntos)`)
  ok('la nota ya despachada sale con el logo')

  // ---------------------------------------------------------------- quitar
  await p.goto(`${BASE}/configuracion`)
  await p.getByRole('button', { name: 'Quitar logo' }).click()
  await logo.waitFor({ state: 'detached' })
  await p.getByLabel('Subir logo (PNG o JPG)').waitFor()
  if ((await fucsiaEnLaNota('nota-sin-logo.png')) !== 0) throw new Error('el logo sigue en la nota después de quitarlo')
  ok('al quitarlo, la nota vuelve a salir sin logo')

  if (anterior) {
    await sql('INSERT INTO negocio_logo (id, imagen, actualizado_en) VALUES (1, $1, now())', [anterior.imagen])
  }
  if (errores.length) throw new Error('errores en la página: ' + errores.join(' | '))
  console.log(`\n${pasos} comprobaciones OK`)
}

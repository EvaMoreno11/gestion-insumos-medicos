// Modo oscuro "azul noche": sigue al celular hasta que se elige con la luna o el sol del inicio, y se recuerda.
// El 👁 queda solo con el icono. El PDF no cambia (siempre blanco).
import path from 'node:path'
import { devices } from 'playwright-core'
import { BASE, entrar, CAPTURAS as DIR } from '../util.mjs'

let pasos = 0
const ok = (t) => console.log('  ✓', t, ++pasos && '')
const igual = (real, esperado, que) => {
  if (real !== esperado) throw new Error(`${que}: «${real}» (esperaba «${esperado}»)`)
}

export default async function prueba(navegador) {
  // El celular está en modo oscuro
  const contexto = await navegador.newContext({ ...devices['iPhone 14'], locale: 'es-PE', colorScheme: 'dark' })
  const p = await contexto.newPage()
  p.setDefaultTimeout(20000)
  const errores = []
  p.on('pageerror', (e) => errores.push(String(e)))
  const s = String(Date.now()).slice(-5)

  const oscuro = () => p.evaluate(() => document.documentElement.classList.contains('oscuro'))
  const color = (elemento, propiedad) => elemento.evaluate((e, prop) => getComputedStyle(e)[prop], propiedad)
  const barraDelCelular = () => p.evaluate(() => document.querySelector('meta[name="theme-color"]').content)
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

  // ---------------------------------------------------------------- sigue al celular
  await p.goto(BASE + '/')
  await p.getByText('Ventas por mes').waitFor()
  igual(await oscuro(), true, 'modo oscuro con el celular en oscuro')
  igual(await color(p.locator('body'), 'backgroundColor'), 'rgb(15, 23, 42)', 'fondo de la pantalla')
  igual(await color(p.locator('header'), 'backgroundColor'), 'rgb(30, 41, 59)', 'barra de arriba')
  igual(await barraDelCelular(), '#1e293b', 'color de la barra del celular')
  const ojo = p.getByRole('button', { name: 'Ocultar los montos' })
  igual((await ojo.innerText()).trim(), '', 'el 👁 sin texto')
  await p.getByRole('button', { name: 'Pasar a modo claro' }).waitFor()
  await p.screenshot({ path: path.join(DIR, 'modo-oscuro-inicio.png') })
  ok('con el celular en oscuro, la app también (fondo azul noche, barra #1e293b), el 👁 sin texto y el sol al lado')

  // ---------------------------------------------------------------- sin destello blanco al abrir
  const sinApp = await contexto.newPage()
  await sinApp.route('**/*', (r) => (r.request().resourceType() === 'script' ? r.abort() : r.continue()))
  await sinApp.goto(BASE + '/')
  igual(await sinApp.evaluate(() => document.documentElement.classList.contains('oscuro')), true, 'clase antes de cargar la app')
  await sinApp.close()
  ok('index.html pone el modo oscuro antes de que cargue la app (sin destello blanco)')

  // ---------------------------------------------------------------- el sol: claro, y se recuerda
  await p.getByRole('button', { name: 'Pasar a modo claro' }).click()
  await p.getByRole('button', { name: 'Pasar a modo oscuro' }).waitFor()
  igual(await oscuro(), false, 'modo claro después del sol')
  igual(await color(p.locator('header'), 'backgroundColor'), 'rgb(255, 255, 255)', 'barra de arriba en claro')
  igual(await barraDelCelular(), '#ffffff', 'color de la barra del celular en claro')
  await p.reload()
  await p.getByRole('button', { name: 'Pasar a modo oscuro' }).waitFor()
  igual(await oscuro(), false, 'modo claro al volver a abrir')
  await p.getByText('Ventas por mes').waitFor()
  await p.screenshot({ path: path.join(DIR, 'modo-oscuro-claro-elegido.png') })
  ok('el sol pasa a claro y se recuerda al volver a abrir, aunque el celular siga en oscuro')

  // ---------------------------------------------------------------- la luna: oscuro; sin elección, sigue al celular
  await p.getByRole('button', { name: 'Pasar a modo oscuro' }).click()
  await p.getByRole('button', { name: 'Pasar a modo claro' }).waitFor()
  igual(await oscuro(), true, 'modo oscuro después de la luna')
  await p.emulateMedia({ colorScheme: 'light' })
  await p.reload()
  await p.getByRole('button', { name: 'Pasar a modo claro' }).waitFor()
  igual(await oscuro(), true, 'lo elegido gana aunque el celular pase a claro')
  await p.evaluate(() => localStorage.removeItem('tema'))
  await p.reload()
  await p.getByRole('button', { name: 'Pasar a modo oscuro' }).waitFor()
  await p.emulateMedia({ colorScheme: 'dark' })
  await p.getByRole('button', { name: 'Pasar a modo claro' }).waitFor()
  igual(await oscuro(), true, 'sin elección, cambia con el celular')
  ok('la luna vuelve a oscuro; sin nada elegido, la app cambia junto con el celular')

  // ---------------------------------------------------------------- un pedido y su PDF
  const categoriaId = (await api('/api/categorias'))[0].id
  const producto = await api('/api/productos', 'POST', {
    nombre: `GASA MODO OSCURO E2E${s}`,
    marca: 'MARCA E2E',
    categoriaId,
    presentacion: 'Unidad',
    unidadMedida: 'Unidad',
    costo: 2,
  })
  await api('/api/movimientos/entrada', 'POST', {
    productoId: producto.id,
    numeroLote: `MO${s}`,
    fechaVencimiento: '2031-10-31',
    cantidad: 10,
    costo: 2,
  })
  const cliente = await api('/api/clientes', 'POST', {
    nombre: `Botica Oscura E2E${s}`,
    porcentaje: 10,
    locales: [{ nombre: 'Principal', direccion: 'Av. Prueba 1' }],
  })
  const pedido = await api('/api/pedidos', 'POST', { clienteId: cliente.id })
  await api(`/api/pedidos/${pedido.id}/items`, 'POST', { productoId: producto.id, cantidad: 4 })

  await p.goto(`${BASE}/pedidos/${pedido.id}`)
  await p.getByText(`4 · lote MO${s} · vence 10/2031`).waitFor()
  const despachar = p.getByRole('button', { name: 'Despachar', exact: true })
  igual(await color(despachar, 'backgroundColor'), 'rgb(47, 111, 173)', 'fondo del botón Despachar')
  igual(await color(despachar, 'color'), 'rgb(255, 255, 255)', 'letras del botón Despachar')
  igual(await color(p.getByText(`GASA MODO OSCURO E2E${s}`), 'color'), 'rgb(241, 245, 249)', 'letras del ítem')
  await p.screenshot({ path: path.join(DIR, 'modo-oscuro-pedido.png') })
  ok('en un pedido: Despachar azul con letras blancas y las letras claras sobre el fondo oscuro')

  await p.getByRole('button', { name: 'Alistar', exact: true }).click()
  const visor = p.getByRole('dialog', { name: 'Para alistar' })
  await visor.locator('canvas').first().waitFor()
  await p.waitForTimeout(500)
  igual(await color(visor, 'backgroundColor'), 'rgb(51, 65, 85)', 'fondo del visor de PDF')
  igual(await color(visor.locator('header'), 'backgroundColor'), 'rgb(15, 23, 42)', 'barra del visor de PDF')
  await p.screenshot({ path: path.join(DIR, 'modo-oscuro-pdf.png') })
  await visor.getByRole('button', { name: 'Cerrar' }).click()
  await visor.waitFor({ state: 'detached' })
  ok('el visor de PDF se ve igual que en modo claro y la hoja sigue blanca')

  if (errores.length) throw new Error('errores en la página: ' + errores.join(' | '))
  console.log(`\n${pasos} comprobaciones OK`)
}

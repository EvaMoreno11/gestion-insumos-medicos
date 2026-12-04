// Rediseño: barra blanca, menú ☰ en el celular, barra lateral plegable en la PC, el inicio es el resumen y el 👁
// oculta los montos (y se recuerda).
import path from 'node:path'
import { devices } from 'playwright-core'
import { BASE, entrar, CAPTURAS as DIR } from '../util.mjs'

let pasos = 0
const ok = (t) => console.log('  ✓', t, ++pasos && '')
const igual = (real, esperado, que) => {
  if (real !== esperado) throw new Error(`${que}: «${real}» (esperaba «${esperado}»)`)
}

export default async function prueba(navegador) {
  const contexto = await navegador.newContext({ ...devices['iPhone 14'], locale: 'es-PE', timezoneId: 'America/Lima' })
  const p = await contexto.newPage()
  p.setDefaultTimeout(20000)
  const errores = []
  p.on('pageerror', (e) => errores.push(String(e)))

  await entrar(p)

  // ------------------------------------------------------------------ celular: inicio = resumen, barra blanca
  await p.goto(BASE + '/')
  await p.getByText('Ventas por mes').waitFor()
  await p.getByRole('heading', { name: 'Mejores clientes' }).waitFor()
  await p.getByRole('heading', { name: 'Productos más vendidos' }).waitFor()
  const fondo = await p.locator('header').evaluate((h) => getComputedStyle(h).backgroundColor)
  igual(fondo, 'rgb(255, 255, 255)', 'color de la barra superior')
  const alto = await p.locator('header > div').evaluate((d) => d.getBoundingClientRect().height)
  igual(alto, 48, 'alto de la barra superior')
  ok('el inicio es el resumen (gráfico, mejores clientes, más vendidos) con la barra blanca de 48 px')

  // ------------------------------------------------------------------ celular: 👁 oculta los montos y se recuerda
  await p.getByRole('button', { name: 'Ocultar los montos' }).click()
  await p.getByText('S/ •••').first().waitFor()
  await p.reload()
  await p.getByRole('button', { name: 'Mostrar los montos' }).waitFor()
  await p.getByText('S/ •••').first().waitFor()
  await p.screenshot({ path: path.join(DIR, 'inicio-montos-ocultos.png') })
  await p.getByRole('button', { name: 'Mostrar los montos' }).click()
  await p.getByRole('button', { name: 'Ocultar los montos' }).waitFor()
  igual(await p.getByText('S/ •••').count(), 0, 'montos ocultos después de mostrarlos')
  ok('el ojo oculta los montos (S/ •••), sigue así al volver a abrir y los vuelve a mostrar')

  // ------------------------------------------------------------------ celular: menú ☰ y "atrás" en los detalles
  await p.getByRole('button', { name: 'Abrir el menú' }).click()
  const menu = p.getByRole('dialog', { name: 'Menú' })
  await menu.getByRole('link', { name: /Inventario/ }).click()
  await p.waitForURL('**/inventario')
  await menu.waitFor({ state: 'detached', timeout: 2000 }) // sale deslizándose y desaparece
  await p.getByRole('button', { name: 'Abrir el menú' }).waitFor() // en una sección: ☰, no "atrás"
  await p.getByRole('link').filter({ hasText: 'Hay stock' }).first().click()
  await p.getByRole('button', { name: 'Volver' }).click() // en un detalle: "atrás"
  await p.waitForURL('**/inventario')
  ok('☰ abre el menú, elegir una sección lo cierra; las secciones tienen ☰ y los detalles "atrás"')

  await p.goto(BASE + '/resumen?periodo=ANIO')
  await p.waitForURL((u) => u.pathname === '/' && u.search === '?periodo=ANIO')
  await p.getByRole('tab', { name: 'Este año', selected: true }).waitFor()
  ok('la dirección vieja /resumen lleva al inicio con el mismo periodo')

  // ------------------------------------------------------------------ PC: barra lateral plegable y recordada
  const pc = await (await navegador.newContext({
    viewport: { width: 1366, height: 768 }, locale: 'es-PE', timezoneId: 'America/Lima', storageState: await contexto.storageState(),
  })).newPage()
  pc.on('pageerror', (e) => errores.push(String(e)))
  await pc.goto(BASE + '/pedidos')
  const lateral = pc.getByRole('complementary')
  await lateral.getByRole('link', { name: /Pedidos/ }).waitFor()
  const ancho = async () => {
    let antes = -1
    for (let i = 0; i < 20; i++) {
      const ahora = Math.round((await lateral.boundingBox()).width)
      if (ahora === antes) return ahora
      antes = ahora
      await pc.waitForTimeout(60)
    }
    return antes
  }
  const transicion = await lateral.evaluate((a) => getComputedStyle(a).transitionProperty)
  if (!transicion.includes('width')) throw new Error('la barra lateral debería abrirse y cerrarse con animación: ' + transicion)
  const abierta = await ancho()
  await pc.getByRole('button', { name: 'Cerrar el menú lateral' }).click()
  const cerrada = await ancho()
  if (!(abierta > 200 && cerrada < 90)) throw new Error(`barra lateral: abierta ${abierta} px, cerrada ${cerrada} px`)
  await lateral.getByRole('link', { name: 'Inventario' }).click() // solo icono, con su nombre para lectores
  await pc.waitForURL('**/inventario')
  await pc.reload()
  await pc.getByRole('button', { name: 'Abrir el menú lateral' }).waitFor()
  igual(await ancho(), cerrada, 'barra lateral después de recargar')
  await pc.screenshot({ path: path.join(DIR, 'pc-barra-cerrada.png') })
  await pc.getByRole('button', { name: 'Abrir el menú lateral' }).click()
  igual(await ancho(), abierta, 'barra lateral vuelta a abrir')
  ok(`PC: ☰ cierra la barra lateral deslizándose (de ${abierta} a ${cerrada} px, solo iconos), se recuerda al recargar y se vuelve a abrir`)

  // ------------------------------------------------------------------ PC: Pendientes centrado y botón "+ Nuevo pedido" gris
  await pc.setViewportSize({ width: 1260, height: 900 })
  await pc.goto(BASE + '/pedidos')
  const lista = pc.getByRole('main').getByRole('list').first()
  await lista.getByRole('listitem').first().waitFor()
  const margenes = await lista.evaluate((ul) => {
    const r = ul.getBoundingClientRect()
    const m = document.querySelector('main').getBoundingClientRect()
    return [Math.round(r.left - m.left), Math.round(m.right - r.right)]
  })
  if (Math.abs(margenes[0] - margenes[1]) > 4) throw new Error(`Pendientes no está centrado: ${margenes.join(' / ')} px`)
  const boton = pc.getByRole('link', { name: '+ Nuevo pedido' })
  const estilo = await boton.evaluate((b) => [getComputedStyle(b).backgroundColor, getComputedStyle(b).color])
  igual(estilo[0], 'rgb(255, 255, 255)', 'fondo del botón + Nuevo pedido')
  if (estilo[1] === 'rgb(255, 255, 255)') throw new Error('las letras del botón no deberían ser blancas')
  const cajaBoton = await boton.boundingBox()
  const cajaLista = await lista.boundingBox()
  if (Math.abs(cajaBoton.x - cajaLista.x) > 4 || Math.abs(cajaBoton.width - cajaLista.width) > 4) {
    throw new Error('en la PC el botón debería ir centrado y del ancho de la lista')
  }
  await pc.screenshot({ path: path.join(DIR, 'pedidos-centrado-pc.png') })
  ok(`PC: Pendientes centrado (${margenes.join(' / ')} px a cada lado) y "+ Nuevo pedido" blanco, gris y del ancho de la lista`)

  if (errores.length) throw new Error('errores en la página: ' + errores.join(' | '))
  console.log(`\n${pasos} comprobaciones OK`)
}

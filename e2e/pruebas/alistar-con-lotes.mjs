// Pedido pendiente con lotes: de qué lotes sacar antes de despachar, hoja "Para alistar" y cotización.
import fs from 'node:fs'
import path from 'node:path'
import { devices } from 'playwright-core'
import { BASE, entrar, CAPTURAS as DIR } from '../util.mjs'

let pasos = 0
const ok = (t) => console.log('  ✓', t, ++pasos && '')

export default async function prueba(navegador) {
  const contexto = await navegador.newContext({ ...devices['iPhone 14'], locale: 'es-PE' })
  const p = await contexto.newPage()
  p.setDefaultTimeout(20000)
  const errores = []
  p.on('pageerror', (e) => errores.push(String(e)))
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

  const categoriaId = (await api('/api/categorias'))[0].id
  const producto = (nombre, costo) =>
    api('/api/productos', 'POST', { nombre, marca: 'MARCA E2E', categoriaId, presentacion: 'Caja', unidadMedida: 'Caja', costo })
  const entrada = (productoId, lote, fechaVencimiento, cantidad, costo) =>
    api('/api/movimientos/entrada', 'POST', { productoId, numeroLote: lote, fechaVencimiento, cantidad, costo })
  const cliente = (nombre) =>
    api('/api/clientes', 'POST', { nombre, porcentaje: 10, locales: [{ nombre: 'Principal', direccion: 'Av. Prueba 1' }] })

  const guante = await producto(`GUANTE ALISTAR E2E${s}`, 20)
  const jeringa = await producto(`JERINGA ALISTAR E2E${s}`, 10)
  const gasa = await producto(`GASA ALISTAR E2E${s}`, 5)
  const venda = await producto(`VENDA ALISTAR E2E${s}`, 4)
  await entrada(guante.id, `GV${s}`, '2027-03-31', 14, 20)
  await entrada(guante.id, `GN${s}`, '2028-09-30', 50, 20)
  await entrada(jeringa.id, `JA${s}`, '2027-01-31', 20, 10)
  await entrada(jeringa.id, `JB${s}`, '2027-06-30', 10, 10)
  await entrada(venda.id, `VE${s}`, '2027-08-31', 10, 4)

  // Primero en la fila: 20 guantes, 30 jeringas, 20 gasas (no hay) y 5 vendas. Después, otro con 40 guantes
  const primero = await api('/api/pedidos', 'POST', { clienteId: (await cliente(`Botica Alistar E2E${s}`)).id })
  await api(`/api/pedidos/${primero.id}/items`, 'POST', { productoId: guante.id, cantidad: 20 })
  await api(`/api/pedidos/${primero.id}/items`, 'POST', { productoId: jeringa.id, cantidad: 30 })
  await api(`/api/pedidos/${primero.id}/items`, 'POST', { productoId: gasa.id, cantidad: 20 })
  await api(`/api/pedidos/${primero.id}/items`, 'POST', { productoId: venda.id, cantidad: 5 })
  const segundo = await api('/api/pedidos', 'POST', { clienteId: (await cliente(`Botica Segunda E2E${s}`)).id })
  await api(`/api/pedidos/${segundo.id}/items`, 'POST', { productoId: guante.id, cantidad: 40 })

  // ---------------------------------------------------------------- los lotes del pendiente
  await p.goto(`${BASE}/pedidos/${primero.id}`)
  await p.getByText(`14 · lote GV${s} · vence 03/2027`).waitFor()
  await p.getByText(`6 · lote GN${s} · vence 09/2028`).waitFor()
  await p.getByText(`20 · lote JA${s} · vence 01/2027`).waitFor()
  await p.getByText(`10 · lote JB${s} · vence 06/2027`).waitFor()
  const gasaFila = p.locator('li', { hasText: `GASA ALISTAR E2E${s}` })
  if (await gasaFila.getByText(/· lote/).count()) throw new Error('la gasa no tiene stock: no debería tener lotes')
  ok('el pendiente muestra de qué lotes sacar: guantes 14 + 6 (primero el que vence antes), jeringas 20 + 10, gasa sin lotes')

  // Violeta si el producto tiene guardado más de un lote (hay que buscarlo); gris si tiene uno solo
  const clase = (texto) => p.getByText(texto).evaluate((e) => e.className)
  for (const texto of [`14 · lote GV${s} · vence 03/2027`, `20 · lote JA${s} · vence 01/2027`]) {
    if (!(await clase(texto)).includes('bg-violet-100')) throw new Error(`"${texto}" debería verse violeta`)
  }
  if (!(await clase(`5 · lote VE${s} · vence 08/2027`)).includes('bg-slate-200')) throw new Error('la venda debería verse gris')
  ok('burbujas: violeta para guantes y jeringas (dos lotes guardados), gris para la venda (un solo lote)')

  if (await p.getByRole('button', { name: 'PDF', exact: true }).count()) throw new Error('el pendiente ya no tiene PDF')
  if (await p.getByRole('button', { name: 'Excel', exact: true }).count()) throw new Error('el pendiente ya no tiene Excel')
  await p.getByRole('button', { name: 'Alistar', exact: true }).waitFor()
  await p.getByRole('button', { name: 'Cotización', exact: true }).waitFor()
  await p.screenshot({ path: path.join(DIR, 'alistar-pendiente.png') })
  await p.screenshot({ path: path.join(DIR, 'alistar-pendiente-completo.png'), fullPage: true })
  ok('botones del pendiente: Despachar · Anular / Alistar · Cotización (sin PDF ni Excel)')

  // La barra de abajo es más alta (dos filas de botones): al bajar hasta el final, nada queda tapado
  await p.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight))
  await p.waitForTimeout(300)
  const medida = await p.evaluate(() => ({
    fin: document.querySelector('main').lastElementChild.getBoundingClientRect().bottom,
    pie: document.querySelector('footer').getBoundingClientRect().top,
  }))
  if (medida.fin > medida.pie) throw new Error(`el final del pedido queda tapado (${medida.fin} > ${medida.pie})`)
  await p.screenshot({ path: path.join(DIR, 'alistar-pendiente-abajo.png') })
  ok(`al bajar hasta el final, nada queda tapado (el pedido termina en ${Math.round(medida.fin)}, la barra empieza en ${Math.round(medida.pie)})`)

  // ---------------------------------------------------------------- las dos hojas
  for (const [boton, titulo, archivo] of [
    ['Alistar', 'Para alistar', 'alistar'],
    ['Cotización', 'Cotización', 'cotizacion'],
  ]) {
    await p.getByRole('button', { name: boton, exact: true }).click()
    const visor = p.getByRole('dialog', { name: titulo })
    await visor.locator('canvas').first().waitFor()
    await p.waitForTimeout(500)
    await p.screenshot({ path: path.join(DIR, `alistar-hoja-${archivo}.png`) })
    await visor.getByRole('button', { name: 'Cerrar' }).click()
    await visor.waitFor({ state: 'detached' })
    const { bytes, cabecera } = await p.evaluate(async (ruta) => {
      const r = await fetch(ruta)
      return { bytes: Array.from(new Uint8Array(await r.arrayBuffer())), cabecera: r.headers.get('content-disposition') }
    }, `/api/pedidos/${primero.id}/${archivo}.pdf`)
    if (!cabecera.includes(`${archivo}-pedido-${primero.id}.pdf`)) throw new Error('nombre del archivo: ' + cabecera)
    fs.writeFileSync(path.join(DIR, `${archivo}-pedido.pdf`), Buffer.from(bytes))
    ok(`${boton} → vista previa "${titulo}" (${cabecera})`)
  }

  // ---------------------------------------------------------------- despachar fuera de turno
  await p.goto(`${BASE}/pedidos/${segundo.id}`)
  await p.getByText(`40 · lote GN${s} · vence 09/2028`).waitFor()
  p.once('dialog', (d) => d.accept()) // "¿Despachar el pedido?"
  await p.getByRole('button', { name: 'Despachar', exact: true }).click()
  await p.getByRole('button', { name: 'Corregir' }).waitFor()
  const despachado = await api(`/api/pedidos/${segundo.id}`)
  const salieron = despachado.items[0].lotes.map((l) => `${l.numeroLote} × ${l.cantidad}`).join(', ')
  if (salieron !== `GN${s} × 40`) throw new Error('deberían salir los lotes que se veían: ' + salieron)
  await p.getByRole('button', { name: 'PDF', exact: true }).waitFor()
  if (await p.getByRole('button', { name: 'Alistar', exact: true }).count()) throw new Error('el despachado no tiene Alistar')
  if (!(await clase(`40 · lote GN${s} · vence 09/2028`)).includes('bg-slate-200')) {
    throw new Error('en un despachado los lotes se ven grises')
  }
  ok(`el segundo se despacha antes (fuera de turno): salen los lotes que mostraba (${salieron}), no los del primero; ya en gris`)

  await p.goto(`${BASE}/pedidos/${primero.id}`)
  await p.getByText(`14 · lote GV${s} · vence 03/2027`).waitFor()
  await p.getByText(`6 · lote GN${s} · vence 09/2028`).waitFor()
  ok('el primero conserva sus lotes')

  if (errores.length) throw new Error('errores en la página: ' + errores.join(' | '))
  console.log(`\n${pasos} comprobaciones OK`)
}

// Editar o eliminar una entrada registrada: vencimiento, cantidad y costo, lo que ya salió, unir lotes y eliminar.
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

  const nombre = `GUANTE EDITAR E2E${s}`
  const categoriaId = (await api('/api/categorias'))[0].id
  const producto = await api('/api/productos', 'POST', {
    nombre, marca: 'MARCA E2E', categoriaId, presentacion: 'Caja x 100', unidadMedida: 'Caja', costo: 17,
  })
  const entrada = (numeroLote, fechaVencimiento, cantidad, costo) =>
    api('/api/movimientos/entrada', 'POST', { productoId: producto.id, numeroLote, fechaVencimiento, cantidad, costo })
  const ficha = () => api(`/api/productos/${producto.id}`)

  await entrada(`EA-${s}`, '2029-03-31', 10, 17)
  await entrada(`EB-${s}`, '2025-03-31', 200, 173) // eran 20 a 17.30 y vencía en 2029

  // ------------------------------------------------------------------ corregir
  const buscador = p.getByPlaceholder('Buscar producto o N° de lote…')
  const estado = p.getByRole('status')
  const vence = p.getByLabel('Vencimiento')
  const cantidad = p.getByLabel('Cantidad (caja)')
  const costo = p.getByLabel('Costo por caja (S/)')
  const guardar = p.getByRole('button', { name: 'Guardar', exact: true })
  const tarjeta = (lote) => p.getByRole('link').filter({ hasText: `Lote ${lote}` })

  await p.goto(`${BASE}/entrada?pestana=registradas`)
  await buscador.fill(nombre)
  await estado.filter({ hasText: '2 entradas · S/ 34,770.00' }).waitFor()
  await p.screenshot({ path: path.join(DIR, 'editar-entrada-lista.png') })
  await tarjeta(`EB-${s}`).click()
  await p.getByRole('heading', { name: 'Editar entrada' }).waitFor()
  igual(await vence.inputValue(), '03/2025', 'vencimiento guardado')
  igual(await guardar.isDisabled(), true, 'guardar sin cambios')
  await vence.fill('')
  await vence.pressSequentially('032029')
  await cantidad.fill('20')
  await costo.fill('17.30')
  await p.getByText('S/ 346.00').waitFor()
  await p.screenshot({ path: path.join(DIR, 'editar-entrada.png') })
  await guardar.click()
  await estado.filter({ hasText: '2 entradas · S/ 516.00' }).waitFor()
  igual(await buscador.inputValue(), nombre, 'la búsqueda al volver')
  const corregido = await ficha()
  igual(corregido.stockDisponible, 30, 'stock')
  igual(corregido.costo, 17.3, 'costo del producto')
  igual(corregido.lotes.find((l) => l.numeroLote === `EB-${s}`).fechaVencimiento, '2029-03-31', 'vencimiento')
  ok('corrige vencimiento, cantidad y costo: la lista vuelve con el total nuevo y cambian el stock y el costo del producto')

  // ------------------------------------------------------------------ ya salió una parte
  await api('/api/movimientos/salida', 'POST', {
    productoId: producto.id, loteId: corregido.lotes.find((l) => l.numeroLote === `EB-${s}`).id, cantidad: 4,
  })
  await tarjeta(`EB-${s}`).click()
  await p.getByText('No se puede eliminar: ya salieron 4').waitFor()
  igual(await p.getByRole('button', { name: 'Eliminar entrada' }).count(), 0, 'botón Eliminar')
  await cantidad.fill('3')
  igual(await guardar.isDisabled(), true, 'guardar con menos de lo que salió')
  await costo.fill('18')
  await p.getByText('La ganancia de lo ya vendido no cambia').waitFor()
  await p.screenshot({ path: path.join(DIR, 'editar-entrada-ya-salio.png') })
  await cantidad.fill('20')
  await guardar.click()
  await estado.filter({ hasText: '2 entradas · S/ 530.00' }).waitFor()
  const movimientos = (await api(`/api/movimientos?productoId=${producto.id}`)).contenido
  igual(movimientos.find((m) => m.tipo === 'SALIDA').costoUnitario, 17.3, 'costo de lo ya vendido')
  ok('con 4 ya vendidas no deja eliminar ni poner menos de 4, y corregir el costo no cambia el de lo vendido')

  // ------------------------------------------------------------------ el número ya es de otro lote
  await entrada(`EC-${s}`, '2029-03-31', 5, 18)
  await p.reload()
  await estado.filter({ hasText: '3 entradas' }).waitFor()
  await tarjeta(`EC-${s}`).click()
  await p.getByLabel('N° de lote').fill(`ea-${s}`)
  await guardar.click()
  await p.getByText(/Confirma para unir los dos en uno solo/).waitFor()
  await p.getByRole('button', { name: 'Unir y guardar' }).click()
  await p.getByRole('heading', { name: 'Registrar entrada' }).waitFor()
  await estado.filter({ hasText: '3 entradas' }).waitFor()
  igual((await ficha()).lotes.find((l) => l.numeroLote === `EA-${s}`).cantidad, 15, 'lotes unidos')
  ok('si el número corregido ya es de otro lote, pide confirmar y los une')

  // ------------------------------------------------------------------ eliminar
  await entrada(`ED-${s}`, '2029-03-31', 50, 99)
  await p.reload()
  await estado.filter({ hasText: '4 entradas' }).waitFor()
  igual((await ficha()).costo, 99, 'costo con la entrada equivocada')
  await tarjeta(`ED-${s}`).click()
  await p.getByRole('button', { name: 'Eliminar entrada' }).click()
  const hoja = p.getByRole('dialog')
  await hoja.getByText(/Se quitan 50 del stock y S\/ 4,950\.00 de las compras/).waitFor()
  await p.screenshot({ path: path.join(DIR, 'editar-entrada-eliminar.png') })
  await hoja.getByRole('button', { name: 'Cancelar' }).click()
  await hoja.waitFor({ state: 'detached' })
  await p.getByRole('button', { name: 'Eliminar entrada' }).click()
  await hoja.getByRole('button', { name: 'Eliminar' }).click()
  await estado.filter({ hasText: '3 entradas' }).waitFor()
  const final = await ficha()
  igual(final.stockDisponible, 31, 'stock sin la eliminada')
  igual(final.costo, 18, 'vuelve el costo de la compra anterior')
  igual(final.lotes.some((l) => l.numeroLote === `ED-${s}`), false, 'el lote de la eliminada')
  ok('eliminar pide confirmación, quita el stock y la compra, y vuelve el costo de la compra anterior')

  // ------------------------------------------------------------------ ver producto
  await tarjeta(`EB-${s}`).click()
  await p.getByRole('link', { name: 'Ver producto' }).click()
  await p.waitForURL(`**/inventario/${producto.id}`)
  ok('"Ver producto" abre la ficha')

  if (errores.length) throw new Error('errores en la página: ' + errores.join(' | '))
  console.log(`\n${pasos} comprobaciones OK`)
}

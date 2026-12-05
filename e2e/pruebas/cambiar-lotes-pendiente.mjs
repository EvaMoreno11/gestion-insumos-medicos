// "Cambiar lotes" en un pedido pendiente: elegir a mano de qué lotes sale un producto (por ejemplo, todo de uno).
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
  const nombre = `ALCOHOL CAMBIAR LOTES E2E${s}`
  const alcohol = await api('/api/productos', 'POST', { nombre, marca: 'MARCA E2E', categoriaId, presentacion: 'Unidad', unidadMedida: 'Unidad', costo: 1.2 })
  const entrada = (lote, fechaVencimiento, cantidad) =>
    api('/api/movimientos/entrada', 'POST', { productoId: alcohol.id, numeroLote: lote, fechaVencimiento, cantidad, costo: 1.2 })
  await entrada(`AA${s}`, '2031-10-31', 12)
  await entrada(`AB${s}`, '2031-11-30', 30)
  const cliente = await api('/api/clientes', 'POST', { nombre: `Botica Lotes Pendiente E2E${s}`, porcentaje: 10, locales: [{ nombre: 'Principal', direccion: 'Av. Prueba 1' }] })
  const pedido = await api('/api/pedidos', 'POST', { clienteId: cliente.id })
  await api(`/api/pedidos/${pedido.id}/items`, 'POST', { productoId: alcohol.id, cantidad: 24 })

  // ---------------------------------------------------------------- automático: primero el que vence antes
  await p.goto(`${BASE}/pedidos/${pedido.id}`)
  await p.getByText(`12 · lote AA${s} · vence 10/2031`).waitFor()
  await p.getByText(`12 · lote AB${s} · vence 11/2031`).waitFor()
  if (await p.getByText('elegido a mano').count()) throw new Error('todavía no se eligió nada a mano')
  await p.screenshot({ path: path.join(DIR, 'cambiar-lotes-pendiente-antes.png') })
  ok('automático: 12 del lote que vence antes y 12 del siguiente, con "Cambiar lotes" al lado')

  // ---------------------------------------------------------------- elegir: todo de un lote
  await p.getByRole('button', { name: 'Cambiar lotes', exact: true }).click()
  await p.getByText('¿De qué lotes salen las 24?').waitFor()
  const guardar = p.getByRole('button', { name: 'Guardar lotes' })
  const otroLote = p.getByLabel(`Unidades de ${nombre} del lote AB${s}`)
  await otroLote.fill('30')
  await p.getByText('Sobran 18').waitFor()
  if (!(await guardar.isDisabled())) throw new Error('si no suman 24 no se puede guardar')
  ok('si los lotes no suman 24 dice "Sobran 18" y no deja guardar')

  await p.locator('li li', { hasText: `Lote AB${s}` }).getByRole('button', { name: 'Todo de este' }).click()
  await p.getByText('Asignadas 24 de 24 ✓').waitFor()
  if (await p.locator('li li', { hasText: `Lote AA${s}` }).getByRole('button', { name: 'Todo de este' }).count()) {
    throw new Error('el lote de 12 no alcanza solo: no debería tener "Todo de este"')
  }
  if (await p.getByRole('button', { name: 'Volver a lo automático' }).count()) throw new Error('todavía es automático')
  await p.screenshot({ path: path.join(DIR, 'cambiar-lotes-pendiente-elegir.png') })
  await guardar.click()
  await p.getByText(`24 · lote AB${s} · vence 11/2031`).waitFor()
  await p.getByText('elegido a mano').waitFor()
  if (await p.getByText(`lote AA${s}`).count()) throw new Error('ya no debería salir del otro lote')
  await p.screenshot({ path: path.join(DIR, 'cambiar-lotes-pendiente-guardado.png') })
  ok('"Todo de este" + "Guardar lotes": queda 24 · lote AB (elegido a mano)')

  // ---------------------------------------------------------------- volver a lo automático
  await p.getByRole('button', { name: 'Cambiar lotes', exact: true }).click()
  await p.getByRole('button', { name: 'Volver a lo automático' }).click()
  await p.getByText(`12 · lote AA${s} · vence 10/2031`).waitFor()
  await p.getByText('elegido a mano').waitFor({ state: 'detached' })
  ok('"Volver a lo automático": otra vez primero el que vence antes')

  // ---------------------------------------------------------------- al despachar salen los elegidos
  await p.getByRole('button', { name: 'Cambiar lotes', exact: true }).click()
  await p.locator('li li', { hasText: `Lote AB${s}` }).getByRole('button', { name: 'Todo de este' }).click()
  await p.getByRole('button', { name: 'Guardar lotes' }).click()
  await p.getByText('elegido a mano').waitFor()
  p.once('dialog', (d) => d.accept()) // "¿Despachar el pedido?"
  await p.getByRole('button', { name: 'Despachar', exact: true }).click()
  await p.getByRole('button', { name: 'Corregir' }).waitFor()
  const despachado = await api(`/api/pedidos/${pedido.id}`)
  const salieron = despachado.items[0].lotes.map((l) => `${l.numeroLote} × ${l.cantidad}`).join(', ')
  if (salieron !== `AB${s} × 24`) throw new Error('deberían salir los lotes elegidos: ' + salieron)
  ok(`al despachar salen los lotes elegidos (${salieron})`)

  if (errores.length) throw new Error('errores en la página: ' + errores.join(' | '))
  console.log(`\n${pasos} comprobaciones OK`)
}

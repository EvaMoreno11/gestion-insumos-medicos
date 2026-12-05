// Unir un saldo a su nota: cuando llega lo que faltaba, pasa a la nota original en vez de salir en otra nota.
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

  const guante = await producto(`GUANTE UNIR E2E${s}`, 20)
  const gasa = await producto(`GASA UNIR E2E${s}`, 5)
  await entrada(guante.id, `GV${s}`, '2028-01-31', 14, 20)

  // Se despacha lo que hay: 14 guantes; quedan 36 guantes y 20 gasas en el saldo
  const cliente = await api('/api/clientes', 'POST', { nombre: `Botica Unir E2E${s}`, porcentaje: 10, locales: [{ nombre: 'Principal', direccion: 'Av. Prueba 1' }] })
  let nota = await api('/api/pedidos', 'POST', { clienteId: cliente.id })
  await api(`/api/pedidos/${nota.id}/items`, 'POST', { productoId: guante.id, cantidad: 50 })
  await api(`/api/pedidos/${nota.id}/items`, 'POST', { productoId: gasa.id, cantidad: 20 })
  nota = await api(`/api/pedidos/${nota.id}/despachar`, 'POST', { entregarLoDisponible: true })
  const saldo = nota.grupo.pedidos.find((x) => x.esSaldo).id

  // Sin stock nuevo no aparece el botón
  await p.goto(`${BASE}/pedidos/${saldo}`)
  await p.getByText(/Es el saldo/).waitFor()
  if (await p.getByRole('button', { name: /Unir lo que hay/ }).count()) throw new Error('sin stock no debería poder unir')
  ok('sin stock nuevo, el saldo no muestra "Unir lo que hay"')

  // Llegan los guantes (otro lote); las gasas todavía no
  await entrada(guante.id, `GN${s}`, '2029-06-30', 50, 20)
  await p.reload()
  await p.getByRole('button', { name: `Unir lo que hay a la nota ${nota.numero}` }).click()
  const dialogo = p.getByRole('dialog', { name: `Unir a la nota ${nota.numero}` })
  await dialogo.getByText('Pasa a la nota').waitFor()
  await dialogo.getByText('Sigue en el saldo').waitFor()
  const pasa = await dialogo.locator('section').first().innerText()
  if (!pasa.includes(`GUANTE UNIR E2E${s}`) || !pasa.includes('S/ 792.00')) throw new Error('pasa: ' + pasa)
  const sigue = await dialogo.locator('section').nth(1).innerText()
  if (!sigue.includes(`GASA UNIR E2E${s}`) || !sigue.includes('20')) throw new Error('sigue: ' + sigue)
  await p.screenshot({ path: path.join(DIR, 'unir-saldo-confirmar.png') })
  ok('confirmación: "Pasa a la nota" 36 guantes (S/ 792.00) y "Sigue en el saldo" 20 gasas')

  await dialogo.getByRole('button', { name: 'Unir', exact: true }).click()
  await p.waitForURL(`**/pedidos/${nota.id}`)
  await p.getByText('Se unió el saldo').waitFor()
  await p.getByText(`14 · lote GV${s}`).waitFor()
  await p.getByText(`36 · lote GN${s}`).waitFor()
  await p.getByText('50 × S/ 22.00').waitFor()
  await p.screenshot({ path: path.join(DIR, 'unir-saldo-nota.png'), fullPage: true })
  ok(`va a la nota ${nota.numero}: 50 guantes (14 del lote viejo + 36 del nuevo) y "Se unió el saldo" en Correcciones`)

  // Las gasas siguen en el saldo, sin botón (no hay stock)
  await p.goto(`${BASE}/pedidos/${saldo}`)
  await p.getByText(`GASA UNIR E2E${s}`).waitFor()
  if (await p.getByText(`GUANTE UNIR E2E${s}`).count()) throw new Error('los guantes ya no deberían estar en el saldo')
  if (await p.getByRole('button', { name: /Unir lo que hay/ }).count()) throw new Error('sin gasas no debería poder unir')
  ok('el saldo se queda solo con las 20 gasas')

  // Llegan las gasas: se unen y el saldo desaparece
  await entrada(gasa.id, `GA${s}`, '2029-12-31', 20, 5)
  await p.reload()
  await p.getByRole('button', { name: /Unir lo que hay/ }).click()
  const otro = p.getByRole('dialog', { name: `Unir a la nota ${nota.numero}` })
  if (await otro.getByText('Sigue en el saldo').count()) throw new Error('no queda nada pendiente')
  await otro.getByRole('button', { name: 'Unir', exact: true }).click()
  await p.waitForURL(`**/pedidos/${nota.id}`)
  await p.getByText(`20 · lote GA${s}`).waitFor()
  const pendientes = await api(`/api/pedidos?estado=BORRADOR&clienteId=${cliente.id}`)
  if (pendientes.contenido.length !== 0) throw new Error('el saldo debería haber desaparecido')
  ok('llegan las gasas: pasan a la nota y el saldo desaparece')

  if (errores.length) throw new Error('errores en la página: ' + errores.join(' | '))
  console.log(`\n${pasos} comprobaciones OK`)
}

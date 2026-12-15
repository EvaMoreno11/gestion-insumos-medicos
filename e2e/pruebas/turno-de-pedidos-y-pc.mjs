// Pendientes en orden de atención con la flecha ⬆, y en la PC: una sola columna, bajar al producto recién agregado
// y la lista de resultados del buscador con su propia barra.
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

  const categoriaId = (await api('/api/categorias'))[0].id
  const crear = async (nombre, cantidad) => {
    const prod = await api('/api/productos', 'POST', { nombre, marca: 'MARCA E2E', categoriaId, presentacion: 'Caja x 100', unidadMedida: 'Caja', costo: 10 })
    await api('/api/movimientos/entrada', 'POST', { productoId: prod.id, numeroLote: `F${s}-${prod.id}`, fechaVencimiento: '2029-01-31', cantidad, costo: 10 })
    return prod
  }
  const nuevoPedido = async (nombreCliente, productoId, cantidad) => {
    const cliente = await api('/api/clientes', 'POST', { nombre: nombreCliente, porcentaje: 10, locales: [{ nombre: 'Principal', direccion: 'Av. Prueba 1' }] })
    const pedido = await api('/api/pedidos', 'POST', { clienteId: cliente.id })
    await api(`/api/pedidos/${pedido.id}/items`, 'POST', { productoId, cantidad })
    return pedido
  }

  // Una cotización (más antigua) separa los 5 guantes; el pedido urgente, que llega después, no tiene nada
  const guantes = await crear(`GUANTES FILA E2E${s}`, 5)
  const cotizacion = await nuevoPedido(`Botica Cotización E2E${s}`, guantes.id, 5)
  const urgente = await nuevoPedido(`Clínica Urgente E2E${s}`, guantes.id, 5)

  // ------------------------------------------------------------------ celular: la flecha
  await p.goto(`${BASE}/pedidos`)
  const tarjetas = p.getByRole('listitem')
  const tarjeta = (cliente) => tarjetas.filter({ hasText: cliente })
  await tarjeta(`Clínica Urgente E2E${s}`).getByText('Faltan unidades en 1').waitFor()
  const indice = async (cliente) => (await tarjetas.allInnerTexts()).findIndex((t) => t.includes(cliente))
  if (!((await indice(`Botica Cotización E2E${s}`)) < (await indice(`Clínica Urgente E2E${s}`)))) {
    throw new Error('la cotización (más antigua) debería ir antes que el pedido urgente')
  }
  ok('Pendientes en orden de atención: la cotización (más antigua) va antes y el urgente dice "Faltan unidades en 1"')

  await p.getByRole('button', { name: `Atender primero: Clínica Urgente E2E${s}` }).click()
  await tarjeta(`Clínica Urgente E2E${s}`).getByText('Completo').waitFor()
  await tarjeta(`Botica Cotización E2E${s}`).getByText('Faltan unidades en 1').waitFor()
  igual(await indice(`Clínica Urgente E2E${s}`), 0, 'lugar del pedido urgente')
  const flechas = async (cliente) => (await tarjeta(cliente).getByRole('button').evaluateAll((b) => b.map((x) => x.getAttribute('aria-label').split(':')[0]))).join(', ')
  igual(await flechas(`Clínica Urgente E2E${s}`), 'Bajar un lugar', 'flechas del primero')
  igual(await flechas(`Botica Cotización E2E${s}`), 'Atender primero', 'flechas del último')
  igual((await api(`/api/pedidos/${urgente.id}`)).listoParaDespachar, true, 'el urgente se puede despachar')
  ok('⤒ pasa el pedido urgente al primer lugar (solo le queda ⬇), queda "Completo" y la cotización muestra lo que le falta')
  igual((await api(`/api/pedidos/${cotizacion.id}`)).items[0].faltante, 5, 'faltante de la cotización')

  // ⬇ baja un lugar: con la cotización primero y el urgente segundo, la cotización baja y el urgente recupera el stock
  await p.getByRole('button', { name: `Atender primero: Botica Cotización E2E${s}` }).click()
  await tarjeta(`Botica Cotización E2E${s}`).getByText('Completo').waitFor()
  igual(await indice(`Botica Cotización E2E${s}`), 0, 'lugar de la cotización')
  igual(await indice(`Clínica Urgente E2E${s}`), 1, 'lugar del urgente')
  await p.getByRole('button', { name: `Bajar un lugar: Botica Cotización E2E${s}` }).click()
  await tarjeta(`Clínica Urgente E2E${s}`).getByText('Completo').waitFor()
  await tarjeta(`Botica Cotización E2E${s}`).getByText('Faltan unidades en 1').waitFor()
  igual(await indice(`Clínica Urgente E2E${s}`), 0, 'lugar del urgente tras ⬇')
  igual(await indice(`Botica Cotización E2E${s}`), 1, 'lugar de la cotización tras ⬇')
  await p.screenshot({ path: path.join(DIR, 'pendientes-flecha-celular.png') })
  ok('⬇ baja un pedido un lugar: el que le seguía pasa antes y se queda con el stock')

  // ------------------------------------------------------------------ PC: una sola columna
  const pc = await (await navegador.newContext({
    viewport: { width: 1366, height: 700 }, locale: 'es-PE', timezoneId: 'America/Lima', storageState: await contexto.storageState(),
  })).newPage()
  pc.on('pageerror', (e) => errores.push(String(e)))
  await pc.goto(`${BASE}/pedidos`)
  const cajaPc = async (cliente) => pc.getByRole('listitem').filter({ hasText: cliente }).boundingBox()
  await pc.getByRole('listitem').filter({ hasText: `Clínica Urgente E2E${s}` }).waitFor()
  const primera = await cajaPc(`Clínica Urgente E2E${s}`)
  const segunda = await cajaPc(`Botica Cotización E2E${s}`)
  if (Math.abs(primera.x - segunda.x) > 1 || !(segunda.y > primera.y)) throw new Error('en la PC deberían ir en una sola columna')
  await pc.screenshot({ path: path.join(DIR, 'pendientes-pc.png') })
  ok('PC: los pendientes van en una sola columna, como una fila')

  // ------------------------------------------------------------------ PC: bajar al recién agregado y lista con barra
  const varios = []
  for (let i = 1; i <= 12; i++) varios.push(await crear(`PRODUCTO FILA E2E${s} N${String(i).padStart(2, '0')}`, 20))
  const largo = await nuevoPedido(`Botica Pedido Largo E2E${s}`, varios[0].id, 1)
  for (const prod of varios.slice(1, 10)) await api(`/api/pedidos/${largo.id}/items`, 'POST', { productoId: prod.id, cantidad: 1 })

  await pc.goto(`${BASE}/pedidos/${largo.id}`)
  const buscador = pc.getByPlaceholder('Agregar producto: jer 5ml, guantes m…')
  await buscador.fill(`producto fila e2e${s}`)
  const lista = pc.getByRole('list', { name: 'Productos encontrados' })
  await lista.getByRole('button').first().waitFor()
  // Hasta donde se ve: el borde de la pantalla o la barra fija de abajo (total y "Despachar")
  const medida = await lista.evaluate((ul) => ({
    abajo: ul.getBoundingClientRect().bottom,
    limite: Math.min(window.innerHeight, document.querySelector('footer')?.getBoundingClientRect().top ?? Infinity),
    conBarra: ul.scrollHeight > ul.clientHeight,
  }))
  if (medida.abajo > medida.limite) throw new Error(`la lista queda tapada (${medida.abajo} > ${medida.limite})`)
  if (!medida.conBarra) throw new Error('con 8 resultados la lista debería tener su propia barra')
  const ultimo = lista.getByRole('button').last()
  await ultimo.scrollIntoViewIfNeeded()
  const cajaUltimo = await ultimo.boundingBox()
  if (cajaUltimo.y + cajaUltimo.height > medida.limite) throw new Error('el último resultado queda tapado')
  await pc.screenshot({ path: path.join(DIR, 'buscador-lista-con-barra-pc.png') })
  ok('PC: la lista de resultados llega hasta la barra de abajo sin quedar tapada y tiene su propia barra (se ve el último)')

  await buscador.fill(`producto fila e2e${s} n11`)
  await lista.getByRole('button', { name: /N11/ }).click()
  const nuevo = pc.getByText('Recién agregado')
  await nuevo.waitFor()
  await pc.waitForTimeout(800) // termina de bajar
  const cajaNuevo = await nuevo.boundingBox()
  if (cajaNuevo.y < 0 || cajaNuevo.y + cajaNuevo.height > 700) throw new Error(`el producto agregado no quedó a la vista (y=${cajaNuevo.y})`)
  await pc.screenshot({ path: path.join(DIR, 'pc-recien-agregado.png') })
  ok('PC: al agregar el producto 11, la pantalla baja sola hasta él ("Recién agregado")')

  if (errores.length) throw new Error('errores en la página: ' + errores.join(' | '))
  console.log(`\n${pasos} comprobaciones OK`)
}

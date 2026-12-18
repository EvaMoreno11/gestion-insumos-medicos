// Volver al mismo lugar: al regresar de un detalle, la pantalla queda donde estaba (lo que se había bajado, "Ver más",
// el día desplegado y la búsqueda). Además: los clientes numerados del 1 al n (todos, aunque sean más de 100) y la
// ganancia de los productos más vendidos, con Ventas | Ganancia y "Ver 10 más". Y en Pedidos se ven todos los
// pendientes y anulados, aunque sean más de 100.
import path from 'node:path'
import { devices } from 'playwright-core'
import { BASE, entrar, sql, CAPTURAS as DIR } from '../util.mjs'

let pasos = 0
const ok = (t) => console.log('  ✓', t, ++pasos && '')
const igual = (real, esperado, que) => {
  if (real !== esperado) throw new Error(`${que}: «${real}» (esperaba «${esperado}»)`)
}

/** Los clientes y pedidos de relleno se borran y la venta se manda a hace años, para que la siguiente vez no estorben. */
async function limpiar() {
  await sql(`DELETE FROM pedido WHERE estado <> 'DESPACHADO'
             AND cliente_id IN (SELECT id FROM cliente WHERE nombre LIKE 'Botica Compradora E2E%')`)
  await sql(`DELETE FROM cliente WHERE nombre LIKE 'Cliente Fila% E2E %'`)
  await sql(`UPDATE pedido SET despachado_en = now() - interval '5 years'
             WHERE cliente_id IN (SELECT id FROM cliente WHERE nombre LIKE 'Botica Compradora E2E%')`)
}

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
  const altura = async (fila) => Math.round((await fila.boundingBox())?.y ?? -9999)
  const bajado = () => p.evaluate(() => Math.round(window.scrollY))

  /** Lleva la fila al centro, entra en ella, regresa y comprueba que quedó a la misma altura de la pantalla. */
  async function entrarYVolver(fila, enDetalle, regresar, que) {
    await fila.evaluate((e) => e.scrollIntoView({ block: 'center' }))
    await p.waitForTimeout(150)
    const antes = { y: await bajado(), fila: await altura(fila) }
    if (antes.y < 300) throw new Error(`${que}: para probar hay que haber bajado (${antes.y})`)
    await fila.click()
    await enDetalle.waitFor()
    igual(await bajado(), 0, `${que}: el detalle empieza arriba`)
    await regresar()
    await fila.waitFor()
    await p.waitForTimeout(600)
    const despues = { y: await bajado(), fila: await altura(fila) }
    if (Math.abs(despues.fila - antes.fila) > 2) {
      throw new Error(`${que}: no volvió al mismo lugar: ${JSON.stringify(antes)} → ${JSON.stringify(despues)}`)
    }
    return antes.y
  }
  const flecha = () => p.getByRole('button', { name: 'Volver' }).click()
  const navegadorAtras = () => p.evaluate(() => window.history.back())

  await entrar(p)
  await limpiar()

  // ---------------------------------------------------------------- datos: 105 clientes, 45 productos, 12 vendidos
  const tres = (n) => String(n).padStart(3, '0')
  const numeros = (n) => Array.from({ length: n }, (_, i) => i + 1)
  for (const n of numeros(105)) {
    await api('/api/clientes', 'POST', { nombre: `Cliente Fila${s} E2E ${tres(n)}`, porcentaje: 15 })
  }
  const categoriaId = (await api('/api/categorias'))[0].id
  const productos = []
  for (const n of numeros(45)) {
    const producto = await api('/api/productos', 'POST', {
      nombre: `FILA${s} E2E ${tres(n)}`,
      marca: 'MARCA E2E',
      categoriaId,
      presentacion: 'Unidad',
      unidadMedida: 'Unidad',
      costo: 10,
    })
    await api('/api/movimientos/entrada', 'POST', {
      productoId: producto.id,
      numeroLote: `F${s}${n}`,
      fechaVencimiento: '2031-10-31',
      cantidad: 1000,
      costo: 10,
    })
    productos.push(producto)
  }
  const comprador = await api('/api/clientes', 'POST', {
    nombre: `Botica Compradora E2E${s}`,
    porcentaje: 10,
    locales: [{ nombre: 'Principal', direccion: 'Av. Prueba 1' }],
  })
  const pedido = await api('/api/pedidos', 'POST', { clienteId: comprador.id })
  // Del 001 al 012 cada uno vende menos, pero deja más: el 001 vende más y el 012 gana más
  for (const n of numeros(12)) {
    const { items } = await api(`/api/pedidos/${pedido.id}/items`, 'POST', { productoId: productos[n - 1].id, cantidad: 1 })
    const item = items.find((i) => i.productoId === productos[n - 1].id) ?? items.at(-1)
    // cantidad 900 − 50n a un precio que deja 1000 + 100n de ganancia
    const cantidad = 900 - 50 * n
    const precio = Math.round((10 + (1000 + 100 * n) / cantidad) * 100) / 100
    await api(`/api/pedidos/${pedido.id}/items/${item.id}`, 'PUT', { cantidad, precio })
  }
  await api(`/api/pedidos/${pedido.id}/despachar`, 'POST')

  // ---------------------------------------------------------------- clientes numerados, todos
  await p.goto(`${BASE}/clientes`)
  const filas = p.getByRole('main').getByRole('listitem')
  await filas.first().waitFor()
  const total = await filas.count()
  if (total < 106) throw new Error(`faltan clientes en la lista: ${total}`)
  await p.getByText(`${total} clientes`, { exact: true }).waitFor()
  const deLaLista = (await filas.allInnerTexts()).map((t) => parseInt(t, 10))
  igual(deLaLista.findIndex((n, i) => n !== i + 1), -1, 'primer número fuera de orden')
  await p.screenshot({ path: path.join(DIR, 'clientes-numerados.png') })
  ok(`Clientes: están los ${total}, numerados del 1 al ${total}, con "${total} clientes" arriba`)

  const cliente = filas.filter({ hasText: `Cliente Fila${s} E2E 100` })
  const numero = parseInt(await cliente.innerText(), 10)
  const ficha = p.getByText('Este año todavía no tiene pedidos despachados')
  const y = await entrarYVolver(cliente.getByRole('link'), ficha, flecha, 'Clientes')
  ok(`Clientes: se entra al cliente ${numero} (bajando ${y} px) y ‹ vuelve justo ahí`)
  await entrarYVolver(cliente.getByRole('link'), ficha, navegadorAtras, 'Clientes con el botón del navegador')
  ok('Clientes: lo mismo con el atrás del navegador (o deslizando en el iPhone)')

  await p.reload()
  await cliente.waitFor()
  await p.waitForTimeout(600)
  if (Math.abs((await bajado()) - y) > 2) throw new Error(`al recargar no volvió al lugar: ${await bajado()} (esperaba ${y})`)
  ok('Clientes: al recargar la página también se queda en el lugar')

  await p.evaluate(() => window.scrollTo(0, 0))
  await p.getByPlaceholder(/Buscar por nombre/).fill(`fila${s} 100`)
  await p.getByText('1 cliente', { exact: true }).waitFor()
  igual(parseInt(await filas.first().innerText(), 10), numero, 'número al buscar')
  await filas.first().getByRole('link').click()
  await ficha.waitFor()
  await flecha()
  await p.getByText('1 cliente', { exact: true }).waitFor()
  igual(await p.getByPlaceholder(/Buscar por nombre/).inputValue(), `fila${s} 100`, 'búsqueda al volver')
  ok(`Clientes: al buscar conserva su número (${numero}) y al volver sigue la búsqueda`)

  // ---------------------------------------------------------------- inventario con "Ver más"
  await p.goto(`${BASE}/inventario?buscar=FILA${s}`)
  await p.getByText('45 productos', { exact: true }).waitFor()
  await p.getByRole('button', { name: 'Ver más', exact: true }).click()
  const enInventario = p.getByRole('link', { name: new RegExp(`FILA${s} E2E 040`) }).first()
  await enInventario.waitFor()
  const enProducto = p.getByRole('heading', { name: 'Producto', exact: true })
  await entrarYVolver(enInventario, enProducto, flecha, 'Inventario')
  igual(await p.evaluate(() => document.activeElement?.tagName), 'BODY', 'el buscador no se enfoca al volver a media lista')
  ok('Inventario: con "Ver más" abierto, ‹ vuelve al producto 40 de la lista y no abre el teclado')

  // ---------------------------------------------------------------- entradas de un día desplegado
  await p.goto(`${BASE}/entrada?pestana=registradas`)
  await p.getByPlaceholder(/Buscar/).fill(`FILA${s}`)
  await p.getByText(`«FILA${s}» · 45 entradas`).waitFor()
  await p.getByRole('button', { name: /^Ver 42 más/ }).click()
  const entrada = p.getByRole('link', { name: new RegExp(`FILA${s} E2E 020`) }).first()
  await entrarYVolver(entrada, p.getByRole('heading', { name: 'Editar entrada' }), flecha, 'Entradas')
  ok('Entradas registradas: el día desplegado sigue desplegado al volver, en el mismo lugar')

  // ---------------------------------------------------------------- inicio: productos más vendidos
  await p.goto(`${BASE}/`)
  const tarjeta = p.getByRole('heading', { name: 'Productos más vendidos' }).locator('xpath=ancestor::div[contains(@class, "rounded-2xl")][1]')
  await tarjeta.getByRole('listitem').first().waitFor()
  igual(await tarjeta.getByRole('listitem').count(), 10, 'productos al empezar')
  igual((await tarjeta.getByRole('listitem').first().innerText()).includes(`FILA${s} E2E 001`), true, 'el 001 es el que más vendió')
  await tarjeta.getByRole('listitem').first().getByText('gana S/ 1,096.50 · 11.4 %').waitFor() // 850 a S/ 11.29, costó 10
  await tarjeta.scrollIntoViewIfNeeded()
  await tarjeta.screenshot({ path: path.join(DIR, 'productos-mas-vendidos.png') })
  await tarjeta.getByRole('radio', { name: 'Ganancia' }).click()
  igual((await tarjeta.getByRole('listitem').first().innerText()).includes(`FILA${s} E2E 012`), true, 'el 012 es el que más gana')
  ok('Productos más vendidos: cada uno con "gana S/ X · N %", y por Ganancia va primero el que más deja')

  await tarjeta.getByRole('button', { name: /^Ver \d+ más$/ }).click()
  const vendido = tarjeta.getByRole('link', { name: new RegExp(`FILA${s} E2E 001`) })
  await entrarYVolver(vendido, enProducto, flecha, 'Inicio')
  igual(await tarjeta.getByRole('radio', { name: 'Ganancia' }).getAttribute('aria-checked'), 'true', 'sigue en Ganancia')
  await tarjeta.getByRole('button', { name: 'Ver solo los primeros 10' }).click()
  igual(await tarjeta.getByRole('listitem').count(), 10, 'productos después de "Ver solo los primeros 10"')
  ok('Inicio: al volver del producto sigue en Ganancia, con "Ver 10 más" abierto y en el mismo lugar')

  // ---------------------------------------------------------------- abierta directo, ‹ lleva a la lista
  await p.goto(`${BASE}/clientes/${comprador.id}`)
  await p.getByText('Este año', { exact: true }).waitFor()
  await p.waitForTimeout(500) // la ficha guarda su búsqueda en la dirección
  await flecha()
  await p.getByText(`${total} clientes`, { exact: true }).waitFor()
  ok('una ficha abierta directo (sin pantalla anterior): ‹ lleva a Clientes')

  // ---------------------------------------------------------------- pedidos: todos los pendientes y anulados
  for (let i = 0; i < 105; i++) {
    await api('/api/pedidos', 'POST', { clienteId: comprador.id })
  }
  const deRelleno = p.getByRole('main').getByRole('listitem').filter({ hasText: `Botica Compradora E2E${s}` })
  await p.goto(`${BASE}/pedidos`)
  await deRelleno.first().waitFor()
  igual(await deRelleno.count(), 105, 'pendientes en la lista')
  await entrarYVolver(
    deRelleno.nth(99).getByRole('link'),
    p.getByRole('button', { name: 'Despachar', exact: true }),
    flecha,
    'Pendientes',
  )
  await sql(`UPDATE pedido SET estado = 'ANULADO' WHERE estado = 'BORRADOR' AND cliente_id = ${comprador.id}`)
  await p.goto(`${BASE}/pedidos?estado=ANULADO`)
  await deRelleno.first().waitFor()
  igual(await deRelleno.count(), 105, 'anulados en la lista')
  ok('Pedidos: se ven los 105 pendientes y los 105 anulados, y ‹ vuelve al pedido 100')

  // ---------------------------------------------------------------- por el menú se empieza arriba
  await p.getByRole('button', { name: 'Abrir el menú' }).click()
  await p.getByRole('navigation').getByRole('link', { name: 'Clientes' }).click()
  await p.getByText(`${total} clientes`, { exact: true }).waitFor()
  igual(await bajado(), 0, 'Clientes desde el menú')
  ok('por el menú, la pantalla empieza arriba y sin búsqueda')

  await limpiar()

  if (errores.length) throw new Error('errores en la página: ' + errores.join(' | '))
  console.log(`\n${pasos} comprobaciones OK`)
}

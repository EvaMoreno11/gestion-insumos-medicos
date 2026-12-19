// Registrar entrada de un lote que ya existe con otro vencimiento: se elige la fecha que dice la caja y se guarda.
import path from 'node:path'
import { devices } from 'playwright-core'
import { BASE, entrar, CAPTURAS as DIR } from '../util.mjs'

let pasos = 0
const ok = (t) => console.log('  ✓', t, ++pasos && '')
const igual = (real, esperado, que) => {
  if (real !== esperado) throw new Error(`${que}: «${real}» (esperaba «${esperado}»)`)
}

export default async function prueba(navegador) {
  const contexto = await navegador.newContext({
    ...devices['iPhone 14'], locale: 'es-PE', timezoneId: 'America/Lima', colorScheme: 'dark',
  })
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

  const nombre = `SUERO OTRA FECHA E2E${s}`
  const categoriaId = (await api('/api/categorias'))[0].id
  const producto = await api('/api/productos', 'POST', {
    nombre, marca: 'MARCA E2E', categoriaId, presentacion: 'Unidad', unidadMedida: 'Unidad', costo: 4,
  })
  const entrada = (numeroLote, fechaVencimiento, cantidad) =>
    api('/api/movimientos/entrada', 'POST', { productoId: producto.id, numeroLote, fechaVencimiento, cantidad, costo: 4 })
  const ficha = () => api(`/api/productos/${producto.id}`)
  const lote = `LF-${s}`

  // Un lote que se vendió entero y otro con unidades (el de la última compra)
  const vendido = (await entrada(lote, '2029-01-31', 6)).movimientos[0]
  await api('/api/movimientos/salida', 'POST', { productoId: producto.id, loteId: vendido.loteId, cantidad: 6 })
  await entrada(`LG-${s}`, '2029-08-31', 10)
  const hoy = await p.evaluate(() => {
    const d = new Date()
    return [d.getDate(), d.getMonth() + 1].map((n) => String(n).padStart(2, '0')).join('/') + '/' + d.getFullYear()
  })

  const guardar = p.getByRole('button', { name: 'Guardar y siguiente' })
  const aviso = p.getByRole('alert')
  const vence = p.getByLabel('Vencimiento')
  const llenar = async (numero, fecha, cantidad) => {
    await p.getByPlaceholder('¿Qué producto llegó?').fill(nombre)
    await p.getByRole('button', { name: new RegExp(nombre) }).click()
    await p.getByLabel('N° de lote').fill(numero)
    await vence.fill('')
    await vence.pressSequentially(fecha)
    await p.getByLabel('Cantidad (unidad)').fill(String(cantidad))
    await guardar.click()
  }
  const ingresada = p.getByRole('listitem').filter({ hasText: nombre })

  // ------------------------------------------------------------------ la fecha mala era la anterior
  await p.goto(BASE + '/entrada')
  await llenar(lote.toLowerCase(), '072029', 40)
  await aviso.getByText('Este lote ya está registrado con vencimiento 01/2029').waitFor()
  await aviso.getByText(`Entraron 6 el ${hoy} y ya salieron todas.`).waitFor()
  igual(await guardar.count(), 0, 'botón Guardar mientras se pregunta')
  await p.waitForTimeout(600) // termina de bajar hasta el aviso
  const caja = await aviso.boundingBox()
  const alto = p.viewportSize().height
  if (caja.y < 0 || caja.y + caja.height > alto) {
    throw new Error(`el aviso no se ve entero: de ${caja.y} a ${caja.y + caja.height} en ${alto}`)
  }
  await p.screenshot({ path: path.join(DIR, 'lote-otra-fecha.png') })
  ok('el lote ya vendido con otra fecha: dice cuándo entró, que ya salieron todas y ofrece las dos fechas')

  await vence.fill('')
  await vence.pressSequentially('082029')
  await guardar.waitFor()
  igual(await aviso.count(), 0, 'aviso al cambiar la fecha')
  await vence.fill('')
  await vence.pressSequentially('072029')
  ok('si se cambia la fecha a mano, la pregunta se va y vuelve el botón Guardar')

  await aviso.getByRole('button', { name: '07/2029 · Corregir y guardar' }).click()
  await ingresada.getByText('+40').waitFor()
  await ingresada.getByText('ahora hay 50').waitFor()
  await ingresada.getByText(`✓ También se corrigió la del ${hoy}`).waitFor()
  await p.screenshot({ path: path.join(DIR, 'lote-otra-fecha-corregido.png') })
  const corregido = (await ficha()).lotes.find((l) => l.numeroLote === lote)
  igual(corregido.fechaVencimiento, '2029-07-31', 'vencimiento del lote')
  igual(corregido.cantidad, 40, 'unidades del lote')
  ok('"Corregir y guardar" corrige la fecha anterior y registra la entrada de una vez')

  // ------------------------------------------------------------------ la fecha mala es la nueva
  await llenar(lote, '012029', 5)
  await aviso.getByText('Este lote ya está registrado con vencimiento 07/2029').waitFor()
  await aviso.getByText(`Última entrada: ${hoy}. Quedan 40.`).waitFor()
  await p.screenshot({ path: path.join(DIR, 'lote-otra-fecha-quedan.png') })
  await aviso.getByRole('button', { name: '07/2029 · Guardar con esta' }).click()
  const segunda = ingresada.filter({ hasText: '+5' })
  await segunda.getByText('vence 07/2029').waitFor()
  igual(await segunda.getByText(/También se corrigió/).count(), 0, 'nota de corregido')
  igual((await ficha()).lotes.find((l) => l.numeroLote === lote).cantidad, 45, 'unidades del lote')
  ok('"Guardar con esta" registra la entrada con la fecha que el lote ya tenía')

  // ------------------------------------------------------------------ sin número de lote
  await entrada(null, '2029-03-31', 2)
  await llenar('', '042029', 3)
  await aviso.getByText('El lote (sin número) ya está registrado con vencimiento 03/2029; revisa la fecha').waitFor()
  igual(await aviso.getByRole('button').count(), 0, 'botones sin número de lote')
  await guardar.waitFor()
  ok('sin número de lote solo avisa, sin ofrecer corregir')

  if (errores.length) throw new Error('errores en la página: ' + errores.join(' | '))
  console.log(`\n${pasos} comprobaciones OK`)
}

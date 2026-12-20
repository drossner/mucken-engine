import { test, expect } from '@playwright/test'

test('packaged Ktor app serves JavaScript and CSS and boots after a deep-link refresh', async ({ page }) => {
  const errors: string[] = []
  page.on('pageerror', error => errors.push(error.message))
  await page.goto('/')

  const script = await page.locator('script[type="module"][src]').first().getAttribute('src')
  const stylesheet = await page.locator('link[rel="stylesheet"]').first().getAttribute('href')
  expect(script).toMatch(/^\/_nuxt\/.*\.js$/)
  expect(stylesheet).toMatch(/^\/_nuxt\/.*\.css$/)
  for (const [asset, type] of [[script!, 'javascript'], [stylesheet!, 'text/css']]) {
    const response = await page.request.get(asset!)
    expect(response.status()).toBe(200)
    expect(response.headers()['content-type']).toContain(type)
    expect(await response.text()).not.toContain('<!DOCTYPE html>')
  }
  const missing = await page.request.get('/_nuxt/nonexistent.js')
  expect(missing.status()).toBe(404)
  expect(await missing.text()).not.toContain('id="__nuxt"')

  await page.getByRole('textbox', { name: 'Dein Name' }).fill('Anna')
  await page.getByRole('button', { name: 'Neues Spiel erstellen' }).click()
  await expect(page).toHaveURL(/\/room\/[A-Z2-9]{4}$/)
  await expect(page.getByRole('button', { name: 'Spiel starten', exact: true })).toBeVisible()
  await page.reload()
  await expect(page.getByRole('button', { name: 'Spiel starten', exact: true })).toBeEnabled()
  await page.getByRole('button', { name: 'Spiel starten', exact: true }).click()
  await expect.poll(async () => {
    if (await page.locator('.game-table').count()) return true
    const bid = page.getByRole('button', { name: 'Wenz!', exact: true })
    return await bid.count() > 0 && await bid.isEnabled()
  }).toBe(true)
  if (!await page.locator('.game-table').count()) {
    await page.getByRole('button', { name: 'Wenz!', exact: true }).click()
  }
  await expect(page.locator('.table-seat')).toHaveCount(4)
  await expect(page.locator('.seat-north .table-player-role')).toContainText('Dein Partner')
  await expect(page.locator('.turn-guide')).toBeVisible()
  await expect(page.locator('.hand button')).toHaveCount(6)
  expect(errors).toEqual([])
})

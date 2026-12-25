import { test, expect, type Page } from '@playwright/test'

async function create(page: Page, name = 'Anna') {
  await page.goto('/')
  await page.getByRole('textbox', { name: 'Dein Name' }).fill(name)
  await page.getByRole('button', { name: 'Neues Spiel erstellen' }).click()
  await expect(page).toHaveURL(/\/room\/[A-Z2-9]{4}$/)
  await expect(page.getByRole('button', { name: 'Spiel starten', exact: true })).toBeVisible()
  return page.url()
}

test('invite links, remembered names, refresh and keyboard seat selection', async ({ page, context, baseURL }) => {
  const url = await create(page)
  await page.getByRole('button', { name: /Platz 3, Team M, frei/ }).focus()
  await page.keyboard.press('Enter')
  await expect(page.getByRole('button', { name: /Platz 3, Team M, Anna/ })).toBeVisible()
  await page.reload()
  await expect(page.getByRole('button', { name: /Platz 3, Team M, Anna/ })).toBeVisible()
  await expect(page.getByRole('button', { name: 'Spiel starten', exact: true })).toBeEnabled()
  const guest = await context.browser()!.newContext({ baseURL })
  try {
    const joiner = await guest.newPage()
    await joiner.goto(url)
    await expect(joiner.getByRole('textbox', { name: 'Raum-Code' })).toHaveValue(url.split('/').pop()!)
    await joiner.getByRole('textbox', { name: 'Dein Name' }).fill('Bert')
    await joiner.getByRole('button', { name: 'Beitreten', exact: true }).click()
    await expect(joiner).toHaveURL(url)
    await expect(joiner.getByText('Warte auf Host...', { exact: true })).toBeVisible()
    await page.getByRole('button', { name: 'Menü', exact: true }).click()
    await page.getByRole('button', { name: 'Einladung kopieren' }).click()
    await expect(page.getByRole('status')).toContainText(/Einladungslink/)
    await page.getByRole('button', { name: 'Raum verlassen', exact: true }).click()
    await expect(joiner.getByRole('button', { name: 'Spiel starten', exact: true })).toBeVisible()
    await page.reload()
    await expect(page.getByRole('textbox', { name: 'Dein Name' })).toHaveValue('Anna')
  } finally { await guest.close() }
})

test('four browsers complete a game with reconnects, hints settings and trick review', async ({ browser, page, baseURL }) => {
  const url = await create(page)
  const contexts = await Promise.all([1, 2, 3].map(() => browser.newContext({ baseURL })))
  try {
    const guests = await Promise.all(contexts.map(async (context, index) => {
      const guest = await context.newPage()
      await guest.goto(url)
      await guest.getByRole('textbox', { name: 'Dein Name' }).fill(`Gast ${index + 1}`)
      await guest.getByRole('button', { name: 'Beitreten', exact: true }).click()
      await expect(guest).toHaveURL(url)
      return guest
    }))
    const pages = [page, ...guests]
    await page.getByRole('button', { name: 'Spieleinstellungen', exact: true }).click()
    await page.getByLabel('Spieltempo').selectOption('fast')
    await expect(page.getByLabel('Spieltempo')).toBeEnabled()
    await page.getByRole('dialog', { name: 'Spieleinstellungen', exact: true }).getByRole('button', { name: 'Schließen' }).click()
    await page.getByRole('button', { name: 'Spiel starten', exact: true }).click()
    let restoredBid = false
    let restoredPlay = false
    for (let action = 0; action < 40; action++) {
      if (await page.getByRole('heading', { name: 'Spiel vorbei!' }).isVisible()) break
      // Wait for either an enabled bid/card or the result across all four players.
      await expect.poll(async () => {
        if (await page.getByRole('heading', { name: 'Spiel vorbei!' }).isVisible()) return true
        for (const p of pages) {
          const bid = p.getByRole('button', { name: 'Wenz!', exact: true })
          if (await bid.count() && await bid.isEnabled()) return true
          const pass = p.getByRole('button', { name: 'Weiter', exact: true })
          if (await pass.count() && await pass.isEnabled()) return true
          if (await p.locator('.hand button.playable').count()) return true
        }
        return false
      }).toBe(true)
      if (await page.getByRole('heading', { name: 'Spiel vorbei!' }).isVisible()) break
      let acted = false
      for (const p of pages) {
        const bid = p.getByRole('button', { name: 'Wenz!', exact: true })
        if (await bid.count() && await bid.isEnabled()) {
          if (!restoredBid) {
            await p.reload()
            await expect(bid).toBeEnabled()
            restoredBid = true
          }
          await bid.click()
          acted = true
          break
        }
        const pass = p.getByRole('button', { name: 'Weiter', exact: true })
        if (await pass.count() && await pass.isEnabled()) {
          await pass.click()
          acted = true
          break
        }
        const cards = p.locator('.hand button.playable')
        if (await cards.count()) {
          if (!restoredPlay) {
            await p.reload()
            await expect(p.locator('.hand button.playable').first()).toBeVisible()
            await expect(p.getByRole('button', { name: 'Tipp', exact: true })).toBeDisabled()
            restoredPlay = true
          }
          const invalid = p.locator('.hand button[aria-disabled="true"]')
          if (await invalid.count()) {
            // aria-disabled cards remain focusable to explain why they cannot be played.
            await invalid.first().focus()
            await p.keyboard.press('Enter')
            await expect(p.getByRole('status').last()).toContainText(/bedienen/)
            await p.keyboard.press('Escape')
          }
          await p.locator('.hand button.playable').first().focus()
          await p.keyboard.press('Enter')
          acted = true
          break
        }
      }
      expect(acted).toBe(true)
    }
    await expect(page.getByRole('heading', { name: 'Spiel vorbei!' })).toBeVisible()
    expect(restoredBid && restoredPlay).toBe(true)
    await page.getByRole('button', { name: 'Verlauf', exact: true }).click()
    await expect(page.locator('.review-cards .playing-card')).toHaveCount(4)
    await expect(page.locator('.trick-review')).toContainText(/Augen für Team/)
    await page.keyboard.press('Escape')
    await page.getByRole('button', { name: 'Regeln', exact: true }).click()
    await expect(page.getByRole('heading', { name: 'Bedienen', exact: true })).toBeVisible()
  } finally { await Promise.all(contexts.map(c => c.close())) }
})

test('a dropped socket reconnects and the landing page can resume a saved seat', async ({ page }) => {
  await page.addInitScript(() => {
    const NativeWebSocket = window.WebSocket
    let connections = 0
    window.WebSocket = class extends NativeWebSocket {
      constructor(url: string | URL, protocols?: string | string[]) {
        super(url, protocols)
        if (String(url).endsWith('/game')) {
          Object.assign(window, { gameTestSocket: this, gameTestConnections: ++connections })
        }
      }
    }
  })
  const url = await create(page)
  await page.evaluate(() => (window as unknown as { gameTestSocket: WebSocket }).gameTestSocket.close())
  await expect.poll(() => page.evaluate(() => (window as unknown as { gameTestConnections: number }).gameTestConnections)).toBe(2)
  await expect(page.getByRole('button', { name: 'Spiel starten', exact: true })).toBeEnabled()
  await expect(page.locator('.reconnecting-banner')).toHaveCount(0)
  await page.goto('/')
  await page.getByRole('button', { name: /Spiel in Raum .* fortsetzen/ }).click()
  await expect(page).toHaveURL(url)
  await expect(page.getByRole('button', { name: /Platz 1, Team M, Anna/ })).toBeVisible()
  await expect(page.getByRole('button', { name: 'Spiel starten', exact: true })).toBeEnabled()
})

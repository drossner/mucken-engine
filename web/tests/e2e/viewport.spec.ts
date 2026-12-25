import { test, expect, type Page } from '@playwright/test'
import { mockRoom, playingState } from '../fixtures/room'

async function enterRoom(page: Page) {
  await page.goto('/')
  await page.getByRole('textbox', { name: 'Dein Name' }).fill('Anna')
  await page.getByRole('button', { name: 'Neues Spiel erstellen' }).click()
  await expect(page).toHaveURL(/\/room\/ABCD$/)
}

async function expectGameFits(page: Page, bidding: boolean) {
  await expect.poll(async () => page.evaluate(() => {
    const root = document.documentElement
    return root.scrollHeight <= window.innerHeight + 1 && root.scrollWidth <= window.innerWidth + 1
  })).toBe(true)
  for (const selector of ['.game-table', '.hand-dock', ...(bidding ? ['.bid-controls'] : ['.turn-guide'])]) {
    const bounds = await page.locator(selector).boundingBox()
    const size = page.viewportSize()!
    expect(bounds, selector).not.toBeNull()
    expect(bounds!.x, selector).toBeGreaterThanOrEqual(-1)
    expect(bounds!.y, selector).toBeGreaterThanOrEqual(-1)
    expect(bounds!.x + bounds!.width, selector).toBeLessThanOrEqual(size.width + 1)
    expect(bounds!.y + bounds!.height, selector).toBeLessThanOrEqual(size.height + 1)
  }
  const cards = await page.locator('.hand .playing-card').evaluateAll(elements => elements.map(element => {
    const rect = element.getBoundingClientRect()
    return { fits: rect.top >= -1 && rect.bottom <= window.innerHeight + 1 &&
      rect.left >= -1 && rect.right <= window.innerWidth + 1 && rect.height >= 44,
      x: rect.x, y: rect.y, right: rect.right, bottom: rect.bottom, height: rect.height,
      viewport: `${window.innerWidth}x${window.innerHeight}` }
  }))
  expect(cards.every(card => card.fits), `cards must really fit: ${JSON.stringify(cards)}`).toBe(true)
}

test('bidding and card play fit desktop laptop portrait and landscape windows without page scrolling', async ({ page }, testInfo) => {
  const room = await mockRoom(page)
  await enterRoom(page)
  await page.getByRole('button', { name: 'Spiel starten', exact: true }).click()
  for (const [width, height] of [[1920, 1080], [1440, 900], [1366, 768], [1280, 600], [1024, 768], [390, 844], [320, 568], [844, 390], [667, 375]]) {
    await page.setViewportSize({ width, height })
    room.push({ phase: 'bidding', gameState: null, validBids: ['PASS', 'MUCK', 'WENZ'], activeBidderIndex: 0 })
    await expect(page.locator('.table-bidding')).toBeVisible()
    await expectGameFits(page, true)
    if (width === 1366 || width === 844 || width === 320) {
      await page.screenshot({ path: testInfo.outputPath(`bidding-${width}x${height}.png`) })
    }
    room.push({ phase: 'playing', gameState: playingState(), validCards: [playingState().hand[3]!], validBids: [] })
    await expect(page.locator('.turn-guide')).toBeVisible()
    await expectGameFits(page, false)
  }
})

test('rules use a scrollable accessible modal and closing restores the table unchanged', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 568 })
  await mockRoom(page)
  await enterRoom(page)
  await page.getByRole('button', { name: 'Spiel starten', exact: true }).click()
  const handBefore = await page.locator('.hand-dock').boundingBox()
  await page.getByRole('button', { name: 'Regeln', exact: true }).click()
  const dialog = page.getByRole('dialog', { name: 'Mucken · Regeln & Trumpfreihenfolge', exact: true })
  await expect(dialog).toBeVisible()
  const size = await dialog.boundingBox()
  expect(size!.height).toBeLessThanOrEqual(568)
  const scrollable = await dialog.locator('.game-dialog-body').evaluate(element => element.scrollHeight > element.clientHeight)
  expect(scrollable).toBe(true)
  await page.keyboard.press('Escape')
  await expect(dialog).toBeHidden()
  await expect(page.getByRole('button', { name: 'Regeln', exact: true })).toBeFocused()
  expect((await page.locator('.hand-dock').boundingBox())!.y).toBeCloseTo(handBefore!.y, 0)
  await expectGameFits(page, true)
})

test('advanced bids and contract details do not push the hand out of the viewport', async ({ page }) => {
  await page.setViewportSize({ width: 844, height: 390 })
  const room = await mockRoom(page)
  await enterRoom(page)
  await page.getByRole('button', { name: 'Spiel starten', exact: true }).click()
  const before = await page.locator('.hand-dock').boundingBox()
  await page.getByRole('button', { name: 'Schneider oder Schwarz ansagen', exact: true }).click()
  const advanced = page.getByRole('dialog', { name: 'Schneider oder Schwarz ansagen', exact: true })
  await expect(advanced).toBeVisible()
  await advanced.getByRole('button', { name: 'Schließen', exact: true }).click()
  expect((await page.locator('.hand-dock').boundingBox())!.y).toBeCloseTo(before!.y, 0)
  room.push({ contract: { bid: 'MUCK', label: 'Muck', gameType: 'MUCK', declarerIndex: 1, declaringTeam: 'D', targetTeam: 'D', requirement: 'NORMAL', basePoints: 2, multiplier: 1, minimumPoints: 2, counters: [] }, legalCounters: ['KONTRA'] })
  await page.getByRole('button', { name: 'Ziel & Wertung', exact: true }).click()
  const details = page.getByRole('dialog', { name: 'Ziel & Wertung', exact: true })
  await expect(details).toBeVisible()
  await expect(details.locator('.contract-target')).toContainText('Team D')
  await page.keyboard.press('Escape')
  await expectGameFits(page, true)
})

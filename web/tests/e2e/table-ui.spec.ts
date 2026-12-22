import { test, expect, type Page } from '@playwright/test'
import { mockRoom, players, playingState } from '../fixtures/room'

async function enterRoom(page: Page) {
  await page.goto('/')
  await page.getByRole('textbox', { name: 'Dein Name' }).fill('Anna')
  await page.getByRole('button', { name: 'Neues Spiel erstellen' }).click()
  await expect(page).toHaveURL(/\/room\/ABCD$/)
}

async function expectNoOverflow(page: Page) {
  const widths = await page.evaluate(() => ({ content: document.documentElement.scrollWidth, viewport: window.innerWidth }))
  expect(widths.content).toBeLessThanOrEqual(widths.viewport)
}

test('bidding keeps the illustrated hand visible and the table puts partners opposite', async ({ page }, testInfo) => {
  const room = await mockRoom(page)
  await enterRoom(page)
  await page.getByRole('button', { name: 'Spiel starten', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Spielansage', exact: true })).toBeVisible()
  await expect(page.getByRole('region', { name: 'Spieltisch', exact: true })).toBeVisible()
  await expect(page.locator('.seat-north .table-player-role')).toContainText('Dein Partner')
  await expect(page.locator('.seat-south')).toHaveClass(/seat-active/)
  await expect(page.locator('.seat-west')).toHaveClass(/seat-next/)
  await expect(page.locator('.auction-next')).toContainText('Bert')
  await expect(page.locator('.compact-match-score')).toContainText('Wir 4 : 6 Gegner')
  await expect(page.locator('.bidding-hand .playing-card')).toHaveCount(6)
  await expect(page.locator('.bidding-hand .card-portrait')).toHaveCount(3)
  await expect(page.getByRole('img', { name: 'Eichel Ober', exact: true })).toBeVisible()
  await expect(page.getByRole('button', { name: 'Wenz!', exact: true })).toHaveAccessibleDescription(/Nur die vier Unter/)
  await expect(page.getByRole('button', { name: 'Weiter', exact: true })).toHaveAccessibleDescription(/Wenn alle passen/)
  await expectNoOverflow(page)
  await page.screenshot({ path: testInfo.outputPath('bidding.png'), fullPage: true })
  await page.getByRole('button', { name: 'Wenz!', exact: true }).click()

  await expect(page.locator('.seat-north .table-player-name')).toHaveText('Leni')
  await expect(page.locator('.seat-south .table-player-name')).toHaveText('Anna')
  await expect(page.locator('.seat-west .table-player-name')).toHaveText('Bert')
  await expect(page.locator('.seat-east .table-player-name')).toHaveText('Max')
  await expect(page.locator('.seat-east .seat-round-role')).toHaveText('G')
  await expect(page.locator('.seat-self .seat-round-role')).toHaveText('V')
  await expect(page.locator('.turn-guide')).toContainText('Schellen bedienen')
  await expect(page.locator('.seat-self')).toHaveClass(/seat-active/)
  await expect(page.locator('.hand button.playable')).toHaveCount(1)
  await expect(page.locator('.table-played-card')).toHaveCount(3)
  await expectNoOverflow(page)
  await page.screenshot({ path: testInfo.outputPath('table.png'), fullPage: true })

  await page.locator('.hand button.playable').focus()
  await page.keyboard.press('Enter')
  await expect(page.locator('.turn-guide')).toContainText('Leni gewinnt den Stich')
  await expect(page.locator('.turn-guide')).toContainText('34 Augen für euer Team')
  await expect(page.locator('.seat-north')).toHaveClass(/seat-trick-winner/)
  await expect(page.locator('.table-played-card')).toHaveCount(4)
  const current = room.current().gameState!
  room.push({ gameState: { ...current, board: [] } })
  await expect(page.locator('.table-played-card')).toHaveCount(0)
  await expect(page.locator('.turn-guide')).toContainText('Leni ist am Zug')
  await expect(page.locator('.seat-north')).toHaveClass(/seat-active/)
})

test('bids stay at their seats across renewed rounds and a refresh', async ({ page }, testInfo) => {
  const room = await mockRoom(page)
  await enterRoom(page)
  await page.getByRole('button', { name: 'Spiel starten', exact: true }).click()
  room.push({
    auctionRound: 2, activeBidderIndex: 1, validBids: [],
    contract: { bid: 'WENZ', label: 'Wenz', gameType: 'WENZ', declarerIndex: 2, declaringTeam: 'M', targetTeam: 'M', requirement: 'NORMAL', basePoints: 3, multiplier: 1, minimumPoints: 3, counters: [] },
    biddingHistory: [
      { playerIndex: 0, declaredType: 'PASS', round: 1 },
      { playerIndex: 1, declaredType: 'MUCK', round: 1 },
      { playerIndex: 2, declaredType: 'WENZ', round: 1 },
      { playerIndex: 3, declaredType: 'PASS', round: 1 },
      { playerIndex: 0, declaredType: 'PASS', round: 2 }
    ]
  })
  await expect(page.locator('.seat-north .seat-bids')).toContainText('Wenz!')
  await expect(page.locator('.seat-west .seat-bids')).toContainText('Muck')
  await expect(page.locator('.seat-south .seat-bids li')).toHaveCount(2)
  await expect(page.locator('.seat-west')).toHaveClass(/seat-active/)
  await expect(page.locator('.seat-north')).toHaveClass(/seat-next/)
  await expect(page.locator('.auction-next')).toContainText('Dein Partner')
  await expect(page.getByRole('button', { name: 'Weiter', exact: true })).toBeDisabled()
  await page.screenshot({ path: testInfo.outputPath('auction-overcalls.png'), fullPage: true })
  await page.reload()
  await expect(page.locator('.seat-north .seat-bids')).toContainText('Wenz!')
  await expect(page.locator('.seat-west')).toHaveClass(/seat-active/)
  await expectNoOverflow(page)
})

test('320px screens and reduced motion keep gameplay readable and functional', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 740 })
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await mockRoom(page)
  await enterRoom(page)
  await page.getByRole('button', { name: 'Spiel starten', exact: true }).click()
  await expectNoOverflow(page)
  await page.getByRole('button', { name: 'Wenz!', exact: true }).click()
  await expect(page.locator('.hand button.playable')).toHaveCount(1)
  await expectNoOverflow(page)
  const duration = await page.locator('.hand .playing-card').first().evaluate(element => getComputedStyle(element).transitionDuration)
  expect(duration.split(',').every(value => parseFloat(value) === 0)).toBe(true)
  await page.locator('.hand button.playable').focus()
  await page.keyboard.press('Enter')
  await expect(page.locator('.turn-guide')).toContainText('34 Augen')
})

test('higher bids and Kontra show the announced requirement and doubled stake', async ({ page }) => {
  const room = await mockRoom(page)
  await enterRoom(page)
  await page.getByRole('button', { name: 'Spiel starten', exact: true }).click()
  await expect(page.getByRole('button', { name: 'Muck', exact: true })).toBeEnabled()
  await page.getByText('Schneider oder Schwarz ansagen', { exact: true }).click()
  await expect(page.getByRole('button', { name: 'Schneider Muck', exact: true })).toBeEnabled()
  room.push({
    auctionRound: 2,
    contract: { bid: 'SCHNEIDER_MUCK', label: 'Schneider Muck', gameType: 'MUCK', declarerIndex: 1, declaringTeam: 'D', targetTeam: 'D', requirement: 'SCHNEIDER', basePoints: 4, multiplier: 1, minimumPoints: 4, counters: [] },
    validBids: ['PASS', 'SCHNEIDER_WENZ', 'SCHWARZ_MUCK', 'SCHWARZ_WENZ'],
    legalCounters: ['KONTRA']
  })
  await expect(page.getByRole('button', { name: 'Muck', exact: true })).toBeDisabled()
  await expect(page.getByRole('button', { name: 'Wenz!', exact: true })).toBeDisabled()
  await expect(page.getByRole('button', { name: 'Schneider Wenz', exact: true })).toBeEnabled()
  await expect(page.locator('.contract-target')).toContainText('Team D')
  await page.getByRole('button', { name: 'Kontra', exact: true }).click()
  await expect(page.locator('.contract-stake')).toContainText('8')
  await expect(page.locator('.contract-target')).toContainText('Team D')
  await expect(page.locator('.counter-history')).toContainText('×2')
  await expectNoOverflow(page)
})

test('a failed Schneider declaration awards the opponents despite their lower card score', async ({ page }) => {
  const room = await mockRoom(page)
  await enterRoom(page)
  const contract = { bid: 'SCHNEIDER_MUCK', label: 'Schneider Muck', gameType: 'MUCK', declarerIndex: 0, declaringTeam: 'M', targetTeam: 'M', requirement: 'SCHNEIDER', basePoints: 4, multiplier: 2, minimumPoints: 8, counters: [{ playerIndex: 1, counter: 'KONTRA' }] }
  room.push({ phase: 'finished', gameState: playingState(), contract, gameOver: {
    scores: { M: 80, D: 40 }, winningTeam: 'D', players, gamePoints: 8, matchScores: { M: 4, D: 14 }, matchWinner: null, contract,
    scoring: { basePoints: 4, schneiderBonus: 0, schwarzBonus: 0, multiplier: 2, declarationSucceeded: false,
      explanation: 'Team M musste die Gegner bei höchstens 30 Punkten halten. Ansage verloren; dieses Ziel bleibt auch nach Kontra/Re bestehen.' }
  } })
  await expect(page.locator('.round-winner .scorecard-team')).toContainText('Team D')
  await expect(page.locator('.result-explanation')).toContainText('Ansage verloren')
  await expect(page.locator('.score-breakdown')).toContainText('×2')
  await expect(page.locator('.score-breakdown')).toContainText('8 Matchpunkte')
})

test('Re doubles again without moving an announced Schneider goal to the opponents', async ({ page }) => {
  const room = await mockRoom(page)
  await enterRoom(page)
  room.push({
    phase: 'playing', gameState: playingState(), legalCounters: ['RE'],
    contract: { bid: 'SCHNEIDER_MUCK', label: 'Schneider Muck', gameType: 'MUCK', declarerIndex: 0, declaringTeam: 'M', targetTeam: 'M', requirement: 'SCHNEIDER', basePoints: 4, multiplier: 2, minimumPoints: 8, counters: [{ playerIndex: 1, counter: 'KONTRA' }] }
  })
  await page.getByRole('button', { name: 'Re', exact: true }).click()
  await expect(page.locator('.contract-stake')).toContainText('16')
  await expect(page.locator('.contract-target')).toContainText('Team M')
  await expect(page.locator('.contract-target')).toContainText('30 Punkten')
  await expect(page.locator('.counter-history')).toContainText('×4')
  await expect(page.getByRole('button', { name: 'Re', exact: true })).toHaveCount(0)
})

for (const outcome of ['win', 'loss', 'draw', 'match'] as const) {
  test(`round summary explains ${outcome} without misleading point awards`, async ({ page }, testInfo) => {
    const room = await mockRoom(page)
    await enterRoom(page)
    const winner = outcome === 'draw' ? 'draw' : outcome === 'loss' ? 'D' : 'M'
    room.push({
      phase: 'finished',
      gameState: playingState(),
      gameOver: {
        scores: outcome === 'draw' ? { M: 60, D: 60 } : outcome === 'loss' ? { M: 40, D: 80 } : { M: 82, D: 38 },
        winningTeam: winner,
        players,
        gamePoints: 3,
        matchScores: outcome === 'match' ? { M: 22, D: 6 } : { M: 4, D: 9 },
        matchWinner: outcome === 'match' ? 'M' : null
      }
    })
    await expect(page.getByRole('heading', { name: 'Spiel vorbei!', exact: true })).toBeVisible()
    await expect(page.getByRole('progressbar', { name: 'Matchpunkte Team M' })).toHaveAttribute('aria-valuenow', outcome === 'match' ? '21' : '4')
    if (outcome === 'draw') {
      await expect(page.locator('.result-explanation')).toContainText('keine Matchpunkte')
      await expect(page.locator('.scorecard-award', { hasText: '+3' })).toHaveCount(0)
    } else {
      await expect(page.locator('.round-winner .scorecard-team')).toContainText(`Team ${winner}`)
      await expect(page.locator('.round-winner .scorecard-award')).toHaveText('+3 Matchpunkte')
    }
    await expectNoOverflow(page)
    await page.screenshot({ path: testInfo.outputPath(`summary-${outcome}.png`), fullPage: true })
    if (outcome === 'match') {
      await expect(page.locator('.result-title')).toHaveText('Match gewonnen!')
      await page.getByRole('button', { name: 'Neuer Match' }).click()
      await expect(page).toHaveURL('/')
    } else {
      await page.getByRole('button', { name: 'Nächste Runde' }).click()
      await expect(page.getByRole('heading', { name: 'Spielansage', exact: true })).toBeVisible()
    }
  })
}

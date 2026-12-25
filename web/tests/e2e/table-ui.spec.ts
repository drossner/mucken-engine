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

test('named AI seats appear in the lobby table and announcements without replacing humans', async ({ page }) => {
  const room = await mockRoom(page)
  await enterRoom(page)
  room.push({ lobby: { ...room.current().lobby, players: [{ index: 0, name: 'Anna', isHost: true }] } })
  await expect(page.locator('.seat-empty', { hasText: 'Magic Mike' })).toBeVisible()
  await expect(page.locator('.seat-empty', { hasText: 'Saach Kadder' })).toBeVisible()
  await expect(page.locator('.seat-empty', { hasText: 'Berry' })).toBeVisible()
  await page.getByRole('button', { name: 'Spiel starten', exact: true }).click()
  await expect(page.locator('.seat-south .table-player-name')).toHaveText('Anna')
  await expect(page.locator('.seat-west .table-player-name')).toHaveText('Magic Mike')
  await expect(page.locator('.seat-north .table-player-name')).toHaveText('Saach Kadder')
  await expect(page.locator('.seat-east .table-player-name')).toHaveText('Berry')
  room.push({ activeBidderIndex: 2, validBids: [],
    biddingHistory: [{ playerIndex: 1, declaredType: 'WENZ', round: 1 }],
    contract: { bid: 'WENZ', label: 'Wenz', gameType: 'WENZ', declarerIndex: 1, declaringTeam: 'D', targetTeam: 'D', requirement: 'NORMAL', basePoints: 3, multiplier: 1, minimumPoints: 3, counters: [] } })
  await expect(page.locator('.contract-heading')).toContainText('Angesagt von Magic Mike')
  await expect(page.locator('.auction-last')).toContainText('Magic Mike sagt Wenz!')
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

test('trick points and changing turn controls never shift the hand down', async ({ page }) => {
  const room = await mockRoom(page)
  await enterRoom(page)
  const state = playingState()
  const cards = [
    { color: 'EICHEL', value: 'OBER' },
    { color: 'HERZ', value: 'UNTER' },
    { color: 'GRUEN', value: 'KOENIG' },
    { color: 'SCHELLEN', value: 'ZEHN' }
  ]
  for (const width of [1366, 393, 320]) {
    await page.setViewportSize({ width, height: 900 })
    room.push({ phase: 'playing', gameState: state, validCards: [state.hand[3]!], lastTrick: null,
      turnDeadline: Date.now() + 30_000, lobby: { ...room.current().lobby, hintsAllowed: true } })
    await expect(page.getByRole('button', { name: 'Tipp', exact: true })).toBeVisible()
    const before = (await page.locator('.hand-dock').boundingBox())!.y
    room.push({
      gameState: { ...state, board: cards.map((card, playerIndex) => ({ card, playerIndex, playerName: players[playerIndex]!.name })),
        activePlayerIndex: 1, round: 2, hand: state.hand.slice(1) },
      validCards: [], turnDeadline: null,
      lastTrick: { winnerIndex: 1, winnerName: 'Bert', cards, scores: { M: 12, D: 43 }, explanation: '19 Augen für Team D.' }
    })
    await expect(page.locator('.turn-guide')).toContainText('19 Augen für Team D')
    await expect(page.getByRole('button', { name: 'Tipp', exact: true })).toBeHidden()
    await expect.poll(async () => (await page.locator('.hand-dock').boundingBox())!.y).toBeCloseTo(before, 0)
    room.push({ gameState: { ...state, board: [], activePlayerIndex: 1, round: 2 }, validCards: [],
      lobby: { ...room.current().lobby, hintsAllowed: false } })
    await expect(page.locator('.turn-guide')).toContainText('Bert ist am Zug')
    await expect.poll(async () => (await page.locator('.hand-dock').boundingBox())!.y).toBeCloseTo(before, 0)
    await expectNoOverflow(page)
  }
})

test('wide desktop uses the available space with readable names and larger cards', async ({ page }, testInfo) => {
  await page.setViewportSize({ width: 1920, height: 1080 })
  await mockRoom(page)
  await enterRoom(page)
  await page.getByRole('button', { name: 'Spiel starten', exact: true }).click()
  const table = await page.locator('.game-table').boundingBox()
  const hand = await page.locator('.hand-dock').boundingBox()
  const controls = await page.locator('.bid-controls').boundingBox()
  const card = await page.locator('.bidding-hand .playing-card').first().boundingBox()
  const felt = await page.locator('.table-felt').boundingBox()
  expect(table!.width).toBeGreaterThan(1550)
  expect(felt!.height).toBeGreaterThan(card!.height * 2.4)
  expect(card!.width).toBeGreaterThanOrEqual(128)
  expect(controls!.x).toBeGreaterThanOrEqual(hand!.x + hand!.width)
  const fontSize = await page.locator('.seat-north .table-player-name').evaluate(element => parseFloat(getComputedStyle(element).fontSize))
  expect(fontSize).toBeGreaterThanOrEqual(16)
  await expectNoOverflow(page)
  await page.screenshot({ path: testInfo.outputPath('wide-table.png'), fullPage: true })
})

test('latest bid remains clear and the final announcement is visible before the first card', async ({ page }) => {
  const room = await mockRoom(page)
  await enterRoom(page)
  await page.getByRole('button', { name: 'Spiel starten', exact: true }).click()
  room.push({
    activeBidderIndex: 3, validBids: [],
    biddingHistory: [{ playerIndex: 2, declaredType: 'WENZ', round: 1 }]
  })
  await expect(page.locator('.auction-last')).toContainText('Leni sagt Wenz!')
  await expect(page.locator('.auction-center > strong')).toContainText('Max sagt an')
  room.push({ biddingHistory: [
    { playerIndex: 2, declaredType: 'WENZ', round: 1 },
    { playerIndex: 3, declaredType: 'PASS', round: 1 }
  ] })
  await expect(page.locator('.auction-last')).toContainText('Max passt')
  room.push({ phase: 'playing', gameState: { ...playingState(), board: [], round: 0 } })
  await expect(page.locator('.table-opening')).toContainText('Max passt')
  room.push({ gameState: playingState() })
  await expect(page.locator('.table-opening')).toHaveCount(0)
  await expectNoOverflow(page)
})

test('tablet and landscape layouts remain usable without horizontal scrolling', async ({ page }) => {
  await page.setViewportSize({ width: 1024, height: 800 })
  await mockRoom(page)
  await enterRoom(page)
  await page.getByRole('button', { name: 'Spiel starten', exact: true }).click()
  await expectNoOverflow(page)
  await page.setViewportSize({ width: 844, height: 390 })
  await expectNoOverflow(page)
  await page.getByRole('button', { name: 'Wenz!', exact: true }).click()
  await expect(page.locator('.hand button.playable')).toHaveCount(1)
  await expectNoOverflow(page)
})

test('higher bids and Kontra show the announced requirement and doubled stake', async ({ page }) => {
  const room = await mockRoom(page)
  await enterRoom(page)
  await page.getByRole('button', { name: 'Spiel starten', exact: true }).click()
  await expect(page.getByRole('button', { name: 'Muck', exact: true })).toBeEnabled()
  await page.getByRole('button', { name: 'Schneider oder Schwarz ansagen', exact: true }).click()
  await expect(page.getByRole('button', { name: 'Schneider Muck', exact: true })).toBeEnabled()
  room.push({
    auctionRound: 2,
    contract: { bid: 'SCHNEIDER_MUCK', label: 'Schneider Muck', gameType: 'MUCK', declarerIndex: 1, declaringTeam: 'D', targetTeam: 'D', requirement: 'SCHNEIDER', basePoints: 4, multiplier: 1, minimumPoints: 4, counters: [] },
    validBids: ['PASS', 'SCHNEIDER_WENZ', 'SCHWARZ_MUCK', 'SCHWARZ_WENZ'],
    legalCounters: ['KONTRA']
  })
  await expect(page.getByRole('button', { name: 'Schneider Wenz', exact: true })).toBeEnabled()
  await page.getByRole('dialog', { name: 'Schneider oder Schwarz ansagen', exact: true }).getByRole('button', { name: 'Schließen' }).click()
  await expect(page.getByRole('button', { name: 'Muck', exact: true })).toBeDisabled()
  await expect(page.getByRole('button', { name: 'Wenz!', exact: true })).toBeDisabled()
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

import { test } from 'node:test'
import assert from 'node:assert/strict'
import { bidLabel, bidOptions, contractTarget } from '../../app/utils/contracts.ts'

test('bid labels keep passing separate from Muck and preserve the house-rule values', () => {
  assert.equal(bidLabel('PASS'), 'Weiter')
  assert.equal(bidLabel('MUCK'), 'Muck')
  assert.deepEqual(bidOptions.map(b => b.points), [2, 3, 4, 5, 7, 8])
  assert.equal(bidLabel('PFLICHT_MUCK'), 'Pflichtmuck')
})

test('normal obligations switch but announced goals remain explicit in the UI', () => {
  assert.match(contractTarget({ requirement: 'NORMAL', targetTeam: 'D' }), /Team D.*61/)
  assert.match(contractTarget({ requirement: 'SCHNEIDER', targetTeam: 'M' }), /Team M.*30.*auch nach Kontra/)
  assert.match(contractTarget({ requirement: 'SCHWARZ', targetTeam: 'M' }), /Team M.*sechs Stiche/)
  assert.match(contractTarget({ requirement: 'PFLICHT' }), /60:60.*keinen Matchpunkt/)
})

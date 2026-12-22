import { test } from 'node:test'
import assert from 'node:assert/strict'
import { nextBidder } from '../../app/utils/bidding.ts'

test('bidding order is clockwise, including wrapping past seat four', () => {
  assert.equal(nextBidder([], 0, 0, 1), 1)
  assert.equal(nextBidder([], 3, 2, 1), 0)
  assert.equal(nextBidder([], null, 0, 1), null)
})

test('last seat is not falsely promised another round without an overcall', () => {
  assert.equal(nextBidder([], 3, 0, 1), null)
  const history = [{ playerIndex: 1, declaredType: 'MUCK', round: 1 }]
  assert.equal(nextBidder(history, 3, 0, 1), null)
  history.push({ playerIndex: 2, declaredType: 'WENZ', round: 1 })
  assert.equal(nextBidder(history, 3, 0, 1), 0)
  assert.equal(nextBidder(history, 3, 0, 2), null)
  history.push({ playerIndex: 1, declaredType: 'SCHNEIDER_MUCK', round: 2 })
  assert.equal(nextBidder(history, 3, 0, 2), 0)
})

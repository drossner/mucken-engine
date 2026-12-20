import { test } from 'node:test'
import assert from 'node:assert/strict'
import { cardLabel, isTrump, moveExplanation } from '../../app/utils/cards.ts'

const card = (color, value) => ({ color, value })

test('cards have German accessible names', () => {
  assert.equal(cardLabel(card('GRUEN', 'KOENIG')), 'Grün König')
})

test('Muck and Wenz trump definitions match the backend', () => {
  const suits = ['EICHEL', 'GRUEN', 'HERZ', 'SCHELLEN']
  const values = ['NEUN', 'ZEHN', 'UNTER', 'OBER', 'KOENIG', 'ASS']
  for (const suit of suits) for (const value of values) {
    assert.equal(isTrump(card(suit, value), 'WENZ'), value === 'UNTER')
    assert.equal(isTrump(card(suit, value), 'MUCK'), value === 'UNTER' || value === 'OBER' || suit === 'HERZ')
  }
})

test('move explanations distinguish waiting, leading, following trump and suit', () => {
  const c = card('SCHELLEN', 'NEUN')
  assert.match(moveExplanation(c, false, false, undefined, 'MUCK'), /Warte/)
  assert.match(moveExplanation(c, true, true, undefined, 'MUCK'), /jede Karte/)
  assert.match(moveExplanation(c, false, true, card('HERZ', 'ASS'), 'MUCK'), /Trumpf/)
  assert.match(moveExplanation(c, false, true, card('GRUEN', 'ASS'), 'WENZ'), /Grün/)
})

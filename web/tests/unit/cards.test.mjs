import { test } from 'node:test'
import assert from 'node:assert/strict'
import { cardLabel, cardPoints, isTrump, moveExplanation, playGuidance } from '../../app/utils/cards.ts'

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

test('turn guidance distinguishes leading, following suit and following trump', () => {
  const hand = [card('GRUEN', 'ASS'), card('HERZ', 'NEUN'), card('EICHEL', 'UNTER')]
  assert.equal(playGuidance(hand, undefined, 'MUCK').title, 'Du spielst aus')
  assert.equal(playGuidance(hand, card('GRUEN', 'ZEHN'), 'MUCK').title, 'Grün bedienen')
  assert.equal(playGuidance(hand, card('HERZ', 'ZEHN'), 'MUCK').title, 'Trumpf bedienen')
  assert.equal(playGuidance(hand, card('SCHELLEN', 'NEUN'), 'MUCK').title, 'Freie Kartenwahl')
})

test('Wenz guidance does not treat hearts or Ober as trump', () => {
  const hand = [card('HERZ', 'OBER'), card('GRUEN', 'ASS')]
  assert.equal(playGuidance(hand, card('HERZ', 'ZEHN'), 'WENZ').title, 'Herz bedienen')
  assert.equal(playGuidance(hand, card('HERZ', 'ZEHN'), 'MUCK').title, 'Trumpf bedienen')
  assert.equal(playGuidance(hand, card('EICHEL', 'UNTER'), 'WENZ').title, 'Freie Kartenwahl')
})

test('a same-suit trump does not count as following a non-trump suit', () => {
  const hand = [card('EICHEL', 'OBER'), card('EICHEL', 'UNTER')]
  assert.equal(playGuidance(hand, card('EICHEL', 'ASS'), 'MUCK').title, 'Freie Kartenwahl')
  assert.equal(playGuidance(hand, card('EICHEL', 'ASS'), 'WENZ').title, 'Eichel bedienen')
})

test('trick points match the rules and correctly include zero-point cards', () => {
  assert.equal(['NEUN', 'ZEHN', 'UNTER', 'OBER', 'KOENIG', 'ASS'].reduce((sum, value) => sum + cardPoints(card('HERZ', value)), 0), 30)
  assert.equal(cardPoints(card('HERZ', 'NEUN')), 0)
  assert.equal([card('SCHELLEN', 'ZEHN'), card('HERZ', 'UNTER'), card('GRUEN', 'ASS'), card('SCHELLEN', 'ASS')].reduce((sum, c) => sum + cardPoints(c), 0), 34)
})

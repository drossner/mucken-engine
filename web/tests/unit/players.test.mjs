import { test } from 'node:test'
import assert from 'node:assert/strict'
import { aiName } from '../../app/utils/players.ts'

test('AI names stay assigned to their absolute seats', () => {
  assert.deepEqual([0, 1, 2, 3].map(aiName), ['Wolfgang', 'Magic Mike', 'Saach Kadder', 'Berry'])
  assert.equal(aiName(-1), 'KI')
})

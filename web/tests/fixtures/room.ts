import type { Page, WebSocketRoute } from '@playwright/test'
import type { CardDto, GameState, Snapshot } from '../../app/composables/useGameSocket'

export const hand: CardDto[] = [
  { color: 'EICHEL', value: 'OBER' },
  { color: 'GRUEN', value: 'UNTER' },
  { color: 'HERZ', value: 'KOENIG' },
  { color: 'SCHELLEN', value: 'ASS' },
  { color: 'EICHEL', value: 'ZEHN' },
  { color: 'GRUEN', value: 'NEUN' }
]
export const players = ['Anna', 'Bert', 'Leni', 'Max'].map((name, index) => ({
  index, name, isAI: false, team: index % 2 === 0 ? 'M' : 'D', cardsRemaining: 6
}))

export function playingState(): GameState {
  return {
    hand: [...hand],
    board: [
      { playerIndex: 1, playerName: 'Bert', card: { color: 'SCHELLEN', value: 'ZEHN' } },
      { playerIndex: 2, playerName: 'Leni', card: { color: 'HERZ', value: 'UNTER' } },
      { playerIndex: 3, playerName: 'Max', card: { color: 'GRUEN', value: 'ASS' } }
    ],
    scores: { M: 12, D: 24 },
    activePlayerIndex: 0,
    round: 1,
    players: [...players],
    matchScores: { M: 4, D: 6 },
    gameType: 'WENZ'
  }
}

/** Deterministic UI states complement the live four-browser gameplay tests. */
export async function mockRoom(page: Page) {
  let socket: WebSocketRoute | undefined
  let state: Snapshot = {
    type: 'snapshot', phase: 'lobby', playerIndex: 0,
    lobby: {
      players: players.map(p => ({ index: p.index, name: p.name, isHost: p.index === 0 })),
      hostIndex: 0, seatAI: {}, hintsAllowed: true, turnSeconds: 0, pace: 'normal'
    },
    gameState: null, biddingHand: [], biddingHistory: [], validBids: [], validCards: [],
    gameOver: null, lastTrick: null, turnDeadline: null, aiAvailable: true
  }
  function push(update: Partial<Snapshot>) {
    state = { ...state, ...update }
    socket?.send(JSON.stringify(state))
  }
  await page.routeWebSocket('**/game', route => {
    socket = route
    route.onMessage(raw => {
      const message = JSON.parse(String(raw)) as { type: string; color?: string; value?: string }
      if (message.type === 'create_room' || message.type === 'rejoin_room') {
        route.send(JSON.stringify({ type: message.type === 'create_room' ? 'room_created' : 'room_rejoined', roomCode: 'ABCD', playerIndex: 0, reconnectToken: 'test-only-token' }))
        push({})
      } else if (message.type === 'start_game') {
        push({ phase: 'bidding', biddingHand: [...hand], validBids: ['MUCK', 'WENZ'], gameOver: null })
      } else if (message.type === 'declare_bid') {
        push({ phase: 'playing', gameState: playingState(), validCards: [{ color: 'SCHELLEN', value: 'ASS' }], validBids: [], biddingHand: [] })
      } else if (message.type === 'play_card' && state.gameState) {
        const card = state.gameState.hand.find(c => c.color === message.color && c.value === message.value)
        if (!card) return
        const board = [...state.gameState.board, { playerIndex: 0, playerName: 'Anna', card }]
        push({
          gameState: { ...state.gameState, hand: state.gameState.hand.filter(c => c !== card), board, activePlayerIndex: 2, scores: { M: 46, D: 24 }, round: 2 },
          validCards: [],
          lastTrick: { winnerIndex: 2, winnerName: 'Leni', cards: board.map(b => b.card), scores: { M: 46, D: 24 }, explanation: 'Herz Unter gewinnt als höchster Trumpf. 34 Augen für Team M.' }
        })
      }
    })
  })
  return { push, current: () => state }
}

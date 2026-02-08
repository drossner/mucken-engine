import { ref, readonly } from 'vue'

// Server message types
export interface CardDto {
  color: string
  value: string
}

export interface BoardCardDto {
  card: CardDto
  playerIndex: number
  playerName: string
}

export interface PlayerInfo {
  index: number
  name: string
  isHost: boolean
}

export interface GamePlayerInfo {
  index: number
  name: string
  isAI: boolean
  team: string
  cardsRemaining: number
}

export interface GameState {
  hand: CardDto[]
  board: BoardCardDto[]
  scores: Record<string, number>
  activePlayerIndex: number
  round: number
  players: GamePlayerInfo[]
  matchScores: Record<string, number>
  gameType: string
}

export interface TrickWon {
  winnerIndex: number
  winnerName: string
  cards: CardDto[]
  scores: Record<string, number>
}

export interface GameOver {
  scores: Record<string, number>
  winningTeam: string
  players: GamePlayerInfo[]
  gamePoints: number
  matchScores: Record<string, number>
  matchWinner: string | null
}

type ServerMessage =
  | { type: 'room_created'; roomCode: string; playerIndex: number }
  | { type: 'room_joined'; roomCode: string; playerIndex: number }
  | { type: 'lobby_update'; players: PlayerInfo[]; hostIndex: number }
  | { type: 'bidding_started'; hand: CardDto[] }
  | { type: 'bid_request'; validBids: string[] }
  | { type: 'bid_update'; playerIndex: number; declaredType: string }
  | { type: 'game_started' }
  | { type: 'game_state' } & GameState
  | { type: 'your_turn'; validCards: CardDto[] }
  | { type: 'card_played'; playerIndex: number; playerName: string; card: CardDto }
  | { type: 'trick_won' } & TrickWon
  | { type: 'game_over' } & GameOver
  | { type: 'error'; message: string }

// Module-level singleton state so it persists across page navigations
const connected = ref(false)
const roomCode = ref<string | null>(null)
const myPlayerIndex = ref<number | null>(null)
const isHost = ref(false)
const lobbyPlayers = ref<PlayerInfo[]>([])
const gameState = ref<GameState | null>(null)
const validCards = ref<CardDto[]>([])
const isMyTurn = ref(false)
const gameOver = ref<GameOver | null>(null)
const lastTrickWon = ref<TrickWon | null>(null)
const lastCardPlayed = ref<{ playerIndex: number; playerName: string; card: CardDto } | null>(null)
const error = ref<string | null>(null)
const phase = ref<'landing' | 'lobby' | 'bidding' | 'playing' | 'finished'>('landing')

// Bidding state
const biddingHand = ref<CardDto[]>([])
const isBiddingTurn = ref(false)
const biddingValidBids = ref<string[]>([])
const biddingHistory = ref<Array<{ playerIndex: number; declaredType: string }>>([])

// Match state
const matchScores = ref<Record<string, number>>({ M: 0, D: 0 })
const matchWinner = ref<string | null>(null)

let ws: WebSocket | null = null

export function useGameSocket() {

  function connect() {
    const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
    const host = window.location.host
    // In dev, Nuxt runs on 3000 but backend is on 8080
    const wsHost = import.meta.dev ? 'localhost:8080' : host
    const url = `${protocol}//${wsHost}/game`

    ws = new WebSocket(url)

    ws.onopen = () => {
      connected.value = true
      error.value = null
    }

    ws.onclose = () => {
      connected.value = false
    }

    ws.onerror = () => {
      error.value = 'Connection lost'
      connected.value = false
    }

    ws.onmessage = (event) => {
      const msg = JSON.parse(event.data) as ServerMessage
      handleMessage(msg)
    }
  }

  function handleMessage(msg: ServerMessage) {
    error.value = null

    switch (msg.type) {
      case 'room_created':
        roomCode.value = msg.roomCode
        myPlayerIndex.value = msg.playerIndex
        isHost.value = true
        phase.value = 'lobby'
        break

      case 'room_joined':
        roomCode.value = msg.roomCode
        myPlayerIndex.value = msg.playerIndex
        phase.value = 'lobby'
        break

      case 'lobby_update':
        lobbyPlayers.value = msg.players
        isHost.value = msg.hostIndex === myPlayerIndex.value
        break

      case 'bidding_started':
        biddingHand.value = msg.hand
        biddingHistory.value = []
        isBiddingTurn.value = false
        biddingValidBids.value = []
        phase.value = 'bidding'
        break

      case 'bid_request':
        biddingValidBids.value = msg.validBids
        isBiddingTurn.value = true
        break

      case 'bid_update':
        biddingHistory.value.push({ playerIndex: msg.playerIndex, declaredType: msg.declaredType })
        isBiddingTurn.value = false
        break

      case 'game_started':
        phase.value = 'playing'
        gameOver.value = null
        validCards.value = []
        isMyTurn.value = false
        biddingHand.value = []
        biddingHistory.value = []
        isBiddingTurn.value = false
        break

      case 'game_state':
        gameState.value = {
          hand: msg.hand,
          board: msg.board,
          scores: msg.scores,
          activePlayerIndex: msg.activePlayerIndex,
          round: msg.round,
          players: msg.players,
          matchScores: msg.matchScores,
          gameType: msg.gameType
        }
        if (msg.matchScores) {
          matchScores.value = msg.matchScores
        }
        break

      case 'your_turn':
        validCards.value = msg.validCards
        isMyTurn.value = true
        break

      case 'card_played':
        lastCardPlayed.value = {
          playerIndex: msg.playerIndex,
          playerName: msg.playerName,
          card: msg.card
        }
        // Clear my turn if someone played
        if (msg.playerIndex === myPlayerIndex.value) {
          isMyTurn.value = false
          validCards.value = []
        }
        break

      case 'trick_won':
        lastTrickWon.value = msg
        break

      case 'game_over':
        gameOver.value = {
          scores: msg.scores,
          winningTeam: msg.winningTeam,
          players: msg.players,
          gamePoints: msg.gamePoints,
          matchScores: msg.matchScores,
          matchWinner: msg.matchWinner
        }
        matchScores.value = msg.matchScores
        matchWinner.value = msg.matchWinner
        phase.value = 'finished'
        isMyTurn.value = false
        validCards.value = []
        break

      case 'error':
        error.value = msg.message
        break
    }
  }

  function send(msg: object) {
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify(msg))
    }
  }

  function createRoom(playerName: string) {
    connect()
    // Wait for connection then send
    const interval = setInterval(() => {
      if (connected.value) {
        send({ type: 'create_room', playerName })
        clearInterval(interval)
      }
    }, 100)
  }

  function joinRoom(code: string, playerName: string) {
    connect()
    const interval = setInterval(() => {
      if (connected.value) {
        send({ type: 'join_room', roomCode: code.toUpperCase(), playerName })
        clearInterval(interval)
      }
    }, 100)
  }

  function startGame() {
    send({ type: 'start_game' })
  }

  function playCard(card: CardDto) {
    send({ type: 'play_card', color: card.color, value: card.value })
  }

  function switchSeat(targetIndex: number) {
    send({ type: 'switch_seat', targetIndex })
  }

  function declareBid(gameType: string) {
    send({ type: 'declare_bid', gameType })
  }

  function disconnect() {
    ws?.close()
    ws = null
    connected.value = false
    phase.value = 'landing'
    roomCode.value = null
    myPlayerIndex.value = null
    gameState.value = null
    gameOver.value = null
    biddingHand.value = []
    biddingHistory.value = []
    isBiddingTurn.value = false
    biddingValidBids.value = []
    matchScores.value = { M: 0, D: 0 }
    matchWinner.value = null
  }

  return {
    connected: readonly(connected),
    roomCode: readonly(roomCode),
    myPlayerIndex: readonly(myPlayerIndex),
    isHost: readonly(isHost),
    lobbyPlayers: readonly(lobbyPlayers),
    gameState: readonly(gameState),
    validCards: readonly(validCards),
    isMyTurn: readonly(isMyTurn),
    gameOver: readonly(gameOver),
    lastTrickWon: readonly(lastTrickWon),
    lastCardPlayed: readonly(lastCardPlayed),
    error: readonly(error),
    phase: readonly(phase),
    biddingHand: readonly(biddingHand),
    isBiddingTurn: readonly(isBiddingTurn),
    biddingValidBids: readonly(biddingValidBids),
    biddingHistory: readonly(biddingHistory),
    matchScores: readonly(matchScores),
    matchWinner: readonly(matchWinner),
    createRoom,
    joinRoom,
    startGame,
    playCard,
    switchSeat,
    declareBid,
    disconnect
  }
}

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
  | { type: 'room_rejoined'; roomCode: string; playerIndex: number }
  | { type: 'lobby_update'; players: PlayerInfo[]; hostIndex: number; seatAI: Record<string, boolean>; hintsAllowed: boolean }
  | { type: 'bidding_started'; hand: CardDto[] }
  | { type: 'bid_request'; validBids: string[] }
  | { type: 'bid_update'; playerIndex: number; declaredType: string }
  | { type: 'game_started' }
  | { type: 'game_state' } & GameState
  | { type: 'your_turn'; validCards: CardDto[] }
  | { type: 'card_played'; playerIndex: number; playerName: string; card: CardDto }
  | { type: 'trick_won' } & TrickWon
  | { type: 'game_over' } & GameOver
  | { type: 'hint_response'; card: CardDto }
  | { type: 'error'; message: string }

// Module-level singleton state so it persists across page navigations
const connected = ref(false)
const isReconnecting = ref(false)
const roomCode = ref<string | null>(null)
const myPlayerIndex = ref<number | null>(null)
const myPlayerName = ref<string | null>(null)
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

// Per-seat AI and hints settings (synced from lobby_update)
const seatAI = ref<Record<number, boolean>>({ 0: true, 1: true, 2: true, 3: true })
const hintsAllowed = ref(true)
const hintCard = ref<CardDto | null>(null)

let ws: WebSocket | null = null
let reconnectAttempt = 0

export function useGameSocket() {

  function connect(onOpen?: () => void) {
    const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
    const host = window.location.host
    // In dev, Nuxt runs on 3000 but backend is on 8080
    const wsHost = import.meta.dev ? 'localhost:8080' : host
    const url = `${protocol}//${wsHost}/game`

    ws = new WebSocket(url)

    ws.onopen = () => {
      connected.value = true
      isReconnecting.value = false
      reconnectAttempt = 0
      error.value = null
      onOpen?.()
    }

    ws.onclose = () => {
      connected.value = false
      // Auto-reconnect if we were in a room (e.g. phone screen went off)
      if (roomCode.value && myPlayerIndex.value !== null && myPlayerName.value) {
        isReconnecting.value = true
        scheduleReconnect()
      }
    }

    ws.onerror = () => {
      error.value = 'Verbindungsfehler'
      connected.value = false
    }

    ws.onmessage = (event) => {
      const msg = JSON.parse(event.data) as ServerMessage
      handleMessage(msg)
    }
  }

  function scheduleReconnect() {
    const delay = Math.min(500 * Math.pow(2, reconnectAttempt++), 10_000)
    setTimeout(() => {
      if (!connected.value && roomCode.value) {
        connect(() => {
          send({
            type: 'rejoin_room',
            roomCode: roomCode.value,
            playerIndex: myPlayerIndex.value,
            playerName: myPlayerName.value
          })
        })
      }
    }, delay)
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

      case 'room_rejoined':
        roomCode.value = msg.roomCode
        myPlayerIndex.value = msg.playerIndex
        isReconnecting.value = false
        // Don't change phase — preserve the current game state in memory
        break

      case 'lobby_update':
        lobbyPlayers.value = msg.players
        isHost.value = msg.hostIndex === myPlayerIndex.value
        if (msg.seatAI) {
          seatAI.value = Object.fromEntries(
            Object.entries(msg.seatAI).map(([k, v]) => [Number(k), v])
          ) as Record<number, boolean>
        }
        if (msg.hintsAllowed !== undefined) hintsAllowed.value = msg.hintsAllowed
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
        hintCard.value = null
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
          hintCard.value = null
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

      case 'hint_response':
        hintCard.value = msg.card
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
    myPlayerName.value = playerName
    connect(() => send({ type: 'create_room', playerName }))
  }

  function joinRoom(code: string, playerName: string) {
    myPlayerName.value = playerName
    connect(() => send({ type: 'join_room', roomCode: code.toUpperCase(), playerName }))
  }

  function startGame() {
    send({ type: 'start_game' })
  }

  function setSeatAI(seatIndex: number, smart: boolean) {
    send({ type: 'set_seat_ai', seatIndex, useSmartAI: smart })
  }

  function setHintsAllowed(allowed: boolean) {
    send({ type: 'set_hints_allowed', allowed })
  }

  function requestHint() {
    send({ type: 'request_hint' })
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
    reconnectAttempt = 0
    isReconnecting.value = false
    ws?.close()
    ws = null
    connected.value = false
    phase.value = 'landing'
    roomCode.value = null
    myPlayerIndex.value = null
    myPlayerName.value = null
    gameState.value = null
    gameOver.value = null
    biddingHand.value = []
    biddingHistory.value = []
    isBiddingTurn.value = false
    biddingValidBids.value = []
    matchScores.value = { M: 0, D: 0 }
    matchWinner.value = null
    hintCard.value = null
  }

  return {
    connected: readonly(connected),
    isReconnecting: readonly(isReconnecting),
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
    seatAI: readonly(seatAI),
    hintsAllowed: readonly(hintsAllowed),
    hintCard: readonly(hintCard),
    createRoom,
    joinRoom,
    startGame,
    playCard,
    switchSeat,
    declareBid,
    setSeatAI,
    setHintsAllowed,
    requestHint,
    disconnect
  }
}

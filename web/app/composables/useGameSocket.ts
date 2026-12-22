import { ref, readonly } from 'vue'

export interface CardDto { color: string; value: string }
export interface BoardCardDto { card: CardDto; playerIndex: number; playerName: string }
export interface PlayerInfo { index: number; name: string; isHost: boolean }
export interface GamePlayerInfo { index: number; name: string; isAI: boolean; team: string; cardsRemaining: number }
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
  explanation: string
}
export interface GameOver {
  scores: Record<string, number>
  winningTeam: string
  players: GamePlayerInfo[]
  gamePoints: number
  matchScores: Record<string, number>
  matchWinner: string | null
  contract?: ContractDto | null
  scoring?: ScoringDto | null
}
export interface ContractDto {
  bid: string
  label: string
  gameType: string
  declarerIndex: number | null
  declaringTeam: string | null
  targetTeam: string | null
  requirement: string
  basePoints: number
  multiplier: number
  minimumPoints: number
  counters: readonly { playerIndex: number; counter: string }[]
}
export interface ScoringDto {
  basePoints: number
  schneiderBonus: number
  schwarzBonus: number
  multiplier: number
  declarationSucceeded: boolean | null
  explanation: string
}
type Phase = 'landing' | 'lobby' | 'bidding' | 'playing' | 'finished'
interface Session { roomCode: string; reconnectToken: string; playerName: string }
export interface Snapshot {
  type: 'snapshot'
  phase: Exclude<Phase, 'landing'>
  playerIndex: number
  lobby: {
    players: PlayerInfo[]
    hostIndex: number
    seatAI: Record<string, boolean>
    hintsAllowed: boolean
    turnSeconds: number
    pace: string
  }
  gameState: GameState | null
  biddingHand: CardDto[]
  biddingHistory: Array<{ playerIndex: number; declaredType: string; round?: number }>
  validBids: string[]
  validCards: CardDto[]
  gameOver: GameOver | null
  lastTrick: TrickWon | null
  turnDeadline: number | null
  aiAvailable: boolean
  dealerIndex: number | null
  forehandIndex: number | null
  activeBidderIndex: number | null
  auctionRound: number
  contract: ContractDto | null
  legalCounters: string[]
  matchScores: Record<string, number>
}
type ServerMessage = Snapshot
  | { type: 'room_created' | 'room_joined' | 'room_rejoined'; roomCode: string; playerIndex: number; reconnectToken: string }
  | { type: 'hint_response'; card: CardDto; explanation: string }
  | { type: 'error'; message: string; code: string }

// This app is a client-only SPA. One socket is shared across page navigations.
const connected = ref(false)
const connecting = ref(false)
const isReconnecting = ref(false)
const pendingAction = ref<string | null>(null)
const roomCode = ref<string | null>(null)
const myPlayerIndex = ref<number | null>(null)
const isHost = ref(false)
const lobbyPlayers = ref<PlayerInfo[]>([])
const gameState = ref<GameState | null>(null)
const validCards = ref<CardDto[]>([])
const isMyTurn = ref(false)
const gameOver = ref<GameOver | null>(null)
const lastTrickWon = ref<TrickWon | null>(null)
const error = ref<string | null>(null)
const phase = ref<Phase>('landing')
const biddingHand = ref<CardDto[]>([])
const isBiddingTurn = ref(false)
const biddingValidBids = ref<string[]>([])
const biddingHistory = ref<Array<{ playerIndex: number; declaredType: string; round?: number }>>([])
const auctionRound = ref(1)
const contract = ref<ContractDto | null>(null)
const legalCounters = ref<string[]>([])
const matchScores = ref<Record<string, number>>({ M: 0, D: 0 })
const seatAI = ref<Record<number, boolean>>({ 0: true, 1: true, 2: true, 3: true })
const hintsAllowed = ref(true)
const hintCard = ref<CardDto | null>(null)
const hintExplanation = ref('')
const turnSeconds = ref(0)
const pace = ref('normal')
const turnDeadline = ref<number | null>(null)
const aiAvailable = ref(false)
const dealerIndex = ref<number | null>(null)
const forehandIndex = ref<number | null>(null)
const activeBidderIndex = ref<number | null>(null)

let ws: WebSocket | null = null
let configuredSocketUrl = ''
let session: Session | null = null
let reconnectAttempt = 0
let retryTimer: ReturnType<typeof setTimeout> | null = null
let actionTimer: ReturnType<typeof setTimeout> | null = null
let connectTimer: ReturnType<typeof setTimeout> | null = null
const SESSION_KEY = 'mucken.session'

function storedSession(): Session | null {
  try {
    const saved = JSON.parse(sessionStorage.getItem(SESSION_KEY) || 'null')
    return saved && /^[A-Z2-9]{4}$/.test(saved.roomCode) &&
      typeof saved.reconnectToken === 'string' && typeof saved.playerName === 'string' ? saved : null
  } catch { return null }
}

function saveSession() {
  try {
    if (session) sessionStorage.setItem(SESSION_KEY, JSON.stringify(session))
    else sessionStorage.removeItem(SESSION_KEY)
  } catch { /* Play still works when browser storage is disabled. */ }
}

function clearPending() {
  if (actionTimer) clearTimeout(actionTimer)
  actionTimer = null
  pendingAction.value = null
}

function detachSocket() {
  if (retryTimer) clearTimeout(retryTimer)
  if (connectTimer) clearTimeout(connectTimer)
  retryTimer = connectTimer = null
  const old = ws
  ws = null // Stale handlers must never mutate the new connection's state.
  old?.close()
  connected.value = connecting.value = false
}

function terminal(message: string) {
  detachSocket()
  clearPending()
  session = null
  saveSession()
  isReconnecting.value = false
  isMyTurn.value = isBiddingTurn.value = false
  phase.value = 'landing'
  gameState.value = gameOver.value = null
  validCards.value = []
  dealerIndex.value = forehandIndex.value = activeBidderIndex.value = null
  contract.value = null
  legalCounters.value = []
  matchScores.value = { M: 0, D: 0 }
  error.value = message
}

function handleMessage(msg: ServerMessage) {
  switch (msg.type) {
    case 'room_created':
    case 'room_joined':
    case 'room_rejoined':
      roomCode.value = msg.roomCode
      myPlayerIndex.value = msg.playerIndex
      session = { roomCode: msg.roomCode, reconnectToken: msg.reconnectToken, playerName: session?.playerName || '' }
      saveSession()
      break
    case 'snapshot': {
      const previousTurn = JSON.stringify([phase.value, gameState.value?.board, gameState.value?.hand, validCards.value])
      phase.value = msg.phase
      myPlayerIndex.value = msg.playerIndex
      lobbyPlayers.value = msg.lobby.players
      isHost.value = msg.lobby.hostIndex === msg.playerIndex
      seatAI.value = Object.fromEntries(Object.entries(msg.lobby.seatAI).map(([k, v]) => [Number(k), v]))
      hintsAllowed.value = msg.lobby.hintsAllowed
      turnSeconds.value = msg.lobby.turnSeconds
      pace.value = msg.lobby.pace
      gameState.value = msg.gameState
      gameOver.value = msg.gameOver
      lastTrickWon.value = msg.lastTrick
      validCards.value = msg.validCards
      isMyTurn.value = msg.phase === 'playing' && msg.validCards.length > 0
      biddingHand.value = msg.biddingHand
      biddingHistory.value = msg.biddingHistory
      biddingValidBids.value = msg.validBids
      isBiddingTurn.value = msg.phase === 'bidding' && msg.validBids.length > 0
      turnDeadline.value = msg.turnDeadline
      aiAvailable.value = msg.aiAvailable
      dealerIndex.value = msg.dealerIndex ?? null
      forehandIndex.value = msg.forehandIndex ?? null
      activeBidderIndex.value = msg.activeBidderIndex ?? null
      auctionRound.value = msg.auctionRound ?? 1
      contract.value = msg.contract ?? null
      legalCounters.value = msg.legalCounters ?? []
      matchScores.value = msg.matchScores ?? msg.gameState?.matchScores ?? msg.gameOver?.matchScores ?? { M: 0, D: 0 }
      isReconnecting.value = false
      error.value = null
      if (previousTurn !== JSON.stringify([phase.value, gameState.value?.board, gameState.value?.hand, validCards.value])) {
        hintCard.value = null
        hintExplanation.value = ''
      }
      clearPending()
      break
    }
    case 'hint_response':
      hintCard.value = msg.card
      hintExplanation.value = msg.explanation
      clearPending()
      break
    case 'error':
      clearPending()
      if (['session_expired', 'room_expired'].includes(msg.code)) terminal(msg.message)
      else error.value = msg.message
      break
  }
}

function scheduleReconnect() {
  if (!session?.reconnectToken || retryTimer) return
  isMyTurn.value = isBiddingTurn.value = false
  if (reconnectAttempt >= 8) {
    isReconnecting.value = false
    error.value = 'Keine Verbindung. Du kannst es erneut versuchen oder den Raum verlassen.'
    return
  }
  isReconnecting.value = true
  const delay = Math.min(500 * 2 ** reconnectAttempt++, 10_000) + Math.random() * 250
  retryTimer = setTimeout(() => {
    retryTimer = null
    if (session) connect(() => sendRaw({ type: 'rejoin_room', roomCode: session!.roomCode, reconnectToken: session!.reconnectToken }))
  }, delay)
}

function connect(onOpen: () => void) {
  if (ws && (ws.readyState === WebSocket.OPEN || ws.readyState === WebSocket.CONNECTING)) return
  const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
  const host = import.meta.dev ? 'localhost:8080' : window.location.host
  const socket = new WebSocket(configuredSocketUrl || `${protocol}//${host}/game`)
  ws = socket
  connecting.value = true
  error.value = null
  connectTimer = setTimeout(() => {
    if (ws === socket) {
      error.value = 'Verbindung dauert zu lange. Bitte erneut versuchen.'
      socket.close()
    }
  }, 10_000)
  socket.onopen = () => {
    if (ws !== socket) return
    if (connectTimer) clearTimeout(connectTimer)
    connectTimer = null
    connected.value = true
    connecting.value = false
    if (actionTimer) clearTimeout(actionTimer)
    actionTimer = setTimeout(() => {
      clearPending()
      error.value = 'Keine Antwort vom Server. Verbindung wird erneuert.'
      socket.close()
    }, 8000)
    onOpen()
  }
  socket.onmessage = (event) => {
    if (ws !== socket) return
    try {
      const msg = JSON.parse(event.data)
      if (!msg || typeof msg.type !== 'string') throw new Error('Invalid message')
      handleMessage(msg as ServerMessage)
      if (msg.type === 'snapshot') reconnectAttempt = 0
    } catch {
      error.value = 'Ungültige Serverantwort. Verbindung wird erneuert.'
      socket.close()
    }
  }
  socket.onerror = () => {
    if (ws === socket) error.value = 'Verbindungsfehler. Ist der Server erreichbar?'
  }
  socket.onclose = (event) => {
    if (ws !== socket) return
    ws = null
    if (connectTimer) clearTimeout(connectTimer)
    connectTimer = null
    connected.value = connecting.value = false
    clearPending()
    if (event.code === 4001) {
      terminal('Diese Sitzung wurde in einem anderen Fenster geöffnet.')
      return
    }
    if (session?.reconnectToken) scheduleReconnect()
    else error.value ||= 'Verbindung getrennt. Bitte erneut versuchen.'
  }
}

function sendRaw(message: object) {
  if (ws?.readyState === WebSocket.OPEN) ws.send(JSON.stringify(message))
}

function action(message: { type: string; [key: string]: unknown }) {
  if (!connected.value || isReconnecting.value || pendingAction.value) return
  pendingAction.value = message.type
  error.value = null
  sendRaw(message)
  actionTimer = setTimeout(() => {
    clearPending()
    error.value = 'Keine Antwort vom Server. Verbindung wird erneuert.'
    ws?.close()
  }, 8000)
}

function begin(playerName: string, message: object) {
  if (connecting.value || pendingAction.value) return
  disconnect()
  session = { roomCode: '', reconnectToken: '', playerName }
  try { localStorage.setItem('mucken.playerName', playerName) } catch { /* Optional. */ }
  pendingAction.value = 'joining'
  connect(() => {
    sendRaw(message)
  })
}

function restoreSession(code?: string): boolean {
  const saved = storedSession()
  if (!saved || (code && saved.roomCode !== code.toUpperCase())) return false
  session = saved
  roomCode.value = saved.roomCode
  isReconnecting.value = true
  connect(() => sendRaw({ type: 'rejoin_room', roomCode: saved.roomCode, reconnectToken: saved.reconnectToken }))
  return true
}

function retryReconnect() {
  if (!session?.reconnectToken) return
  detachSocket()
  reconnectAttempt = 0
  isReconnecting.value = true
  connect(() => sendRaw({ type: 'rejoin_room', roomCode: session!.roomCode, reconnectToken: session!.reconnectToken }))
}

function disconnect() {
  sendRaw({ type: 'leave_room' })
  detachSocket()
  clearPending()
  session = null
  saveSession()
  reconnectAttempt = 0
  isReconnecting.value = false
  phase.value = 'landing'
  roomCode.value = null
  myPlayerIndex.value = null
  isHost.value = false
  lobbyPlayers.value = []
  gameState.value = gameOver.value = null
  validCards.value = []
  isMyTurn.value = isBiddingTurn.value = false
  biddingHand.value = []
  biddingHistory.value = []
  biddingValidBids.value = []
  auctionRound.value = 1
  matchScores.value = { M: 0, D: 0 }
  contract.value = null
  legalCounters.value = []
  lastTrickWon.value = null
  hintCard.value = null
  hintExplanation.value = ''
  turnDeadline.value = null
  dealerIndex.value = forehandIndex.value = activeBidderIndex.value = null
  error.value = null
}

export function useGameSocket() {
  // Capture configuration during setup; reconnect timers run outside Nuxt context.
  configuredSocketUrl = useRuntimeConfig().public.gameSocketUrl
  return {
    connected: readonly(connected), connecting: readonly(connecting),
    isReconnecting: readonly(isReconnecting), pendingAction: readonly(pendingAction),
    roomCode: readonly(roomCode), myPlayerIndex: readonly(myPlayerIndex),
    isHost: readonly(isHost), lobbyPlayers: readonly(lobbyPlayers),
    gameState: readonly(gameState), validCards: readonly(validCards),
    isMyTurn: readonly(isMyTurn), gameOver: readonly(gameOver),
    lastTrickWon: readonly(lastTrickWon), error: readonly(error), phase: readonly(phase),
    biddingHand: readonly(biddingHand), isBiddingTurn: readonly(isBiddingTurn),
    biddingValidBids: readonly(biddingValidBids), biddingHistory: readonly(biddingHistory),
    seatAI: readonly(seatAI), hintsAllowed: readonly(hintsAllowed),
    hintCard: readonly(hintCard), hintExplanation: readonly(hintExplanation),
    turnSeconds: readonly(turnSeconds), pace: readonly(pace),
    turnDeadline: readonly(turnDeadline), aiAvailable: readonly(aiAvailable),
    dealerIndex: readonly(dealerIndex), forehandIndex: readonly(forehandIndex),
    activeBidderIndex: readonly(activeBidderIndex),
    auctionRound: readonly(auctionRound), contract: readonly(contract), legalCounters: readonly(legalCounters),
    matchScores: readonly(matchScores),
    savedRoom: () => storedSession()?.roomCode ?? null,
    createRoom: (playerName: string) => begin(playerName, { type: 'create_room', playerName }),
    joinRoom: (code: string, playerName: string) => begin(playerName, { type: 'join_room', roomCode: code.toUpperCase(), playerName }),
    startGame: () => action({ type: 'start_game' }),
    playCard: (card: CardDto) => action({ type: 'play_card', color: card.color, value: card.value }),
    switchSeat: (targetIndex: number) => action({ type: 'switch_seat', targetIndex }),
    declareBid: (gameType: string) => action({ type: 'declare_bid', gameType }),
    announceCounter: (counter: string) => action({ type: 'counter', counter }),
    setSeatAI: (seatIndex: number, smart: boolean) => action({ type: 'set_seat_ai', seatIndex, useSmartAI: smart }),
    setHintsAllowed: (allowed: boolean) => action({ type: 'set_hints_allowed', allowed }),
    setRoomSettings: (seconds: number, speed: string) => action({ type: 'set_room_settings', turnSeconds: seconds, pace: speed }),
    requestHint: () => action({ type: 'request_hint' }),
    restoreSession, retryReconnect, disconnect
  }
}

package io.github.rossner.mucken.engine.server

import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import io.github.rossner.mucken.engine.agent.rl.bidding.RLBiddingAgent
import io.github.rossner.mucken.engine.model.GameType
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.http.content.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.*
import java.io.File
import java.net.URI
import kotlin.time.Duration.Companion.seconds

fun loadNetwork(envVar: String, default: String): NeuralNetwork? {
    val path = System.getenv(envVar) ?: default
    return if (File(path).exists()) {
        println("Loading $envVar from $path ...")
        NeuralNetwork().also { it.load(path) }
    } else {
        println("WARNING: No model at $path ($envVar) — AI will play randomly for this game type")
        null
    }
}

fun loadBiddingAgent(path: String = System.getenv("MODEL_PATH_BIDDING") ?: "models/bidding_v2.bin"): RLBiddingAgent? =
    if (File(path).isFile) {
        println("Loading bidding model from $path (greedy, match-aware)")
        RLBiddingAgent.load(path)
    } else {
        println("WARNING: No bidding model at $path — using the heuristic bidder")
        null
    }

fun main() {
    val networks = mapOf(
        GameType.MUCK to loadNetwork("MODEL_PATH_MUCK", "models/rl_muck_model.bin"),
        GameType.WENZ to loadNetwork("MODEL_PATH_WENZ", "models/rl_wenz_model.bin")
    )
    val biddingAgent = loadBiddingAgent()
    embeddedServer(Netty, port = System.getenv("PORT")?.toIntOrNull() ?: 8080) {
        gameModule(networks, biddingAgent = biddingAgent)
    }.start(wait = true)
}

fun Application.gameModule(
    networks: Map<GameType, NeuralNetwork?> = emptyMap(),
    timing: RoomTiming = RoomTiming(),
    allowedOrigins: Set<String> = System.getenv("ALLOWED_ORIGINS").orEmpty().split(',')
        .map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
    frontendPackage: String = "static",
    biddingAgent: RLBiddingAgent? = null
) {
    install(ContentNegotiation) { json(json) }
    install(WebSockets) {
        pingPeriod = 15.seconds
        timeout = 30.seconds
        maxFrameSize = 4096
        masking = false
    }
    val rooms = RoomManager(this, timing, biddingAgent = biddingAgent)
    val connections = ConnectionLimits()
    monitor.subscribe(ApplicationStopped) { rooms.close() }
    launch {
        while (isActive) {
            delay(60_000)
            rooms.cleanup()
        }
    }

    routing {
        get("/health") { call.respondText("ok") }
        webSocket("/game") {
            val origin = call.request.headers[HttpHeaders.Origin]
            val host = call.request.headers[HttpHeaders.Host].orEmpty()
            if (!isAllowedOrigin(origin, host, allowedOrigins)) {
                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Origin nicht erlaubt"))
                return@webSocket
            }
            // Deliberately use the transport address, not client-supplied forwarding headers.
            val address = call.request.local.remoteHost
            if (!connections.acquire(address)) {
                close(CloseReason(CloseReason.Codes.TRY_AGAIN_LATER, "Zu viele Verbindungen"))
                return@webSocket
            }
            try {
                handleGameSession(this, networks, rooms)
            } finally {
                connections.release(address)
            }
        }
        get("/api/network/{type}") {
            val type = when (call.parameters["type"]?.uppercase()) {
                "MUCK" -> GameType.MUCK
                "WENZ" -> GameType.WENZ
                else -> { call.respond(HttpStatusCode.BadRequest, "Unknown type"); return@get }
            }
            call.respond(networks[type]?.buildDto(type.name) ?: NetworkDto(type.name, false))
        }
        // Keep the SPA fallback inside static serving: a separate catch-all GET
        // takes precedence over Ktor's lower-priority static-content selector.
        staticResources("/", frontendPackage) {
            enableAutoHeadResponse()
            modify { resource, call ->
                if (resource.path.endsWith(".html")) {
                    call.response.headers.append(HttpHeaders.CacheControl, "no-cache")
                }
            }
            fallback { requestedPath, call ->
                val path = requestedPath.trim('/')
                val reserved = path.substringBefore('/') in setOf("_nuxt", "api", "game", "health")
                if (reserved || path.substringAfterLast('/').contains('.')) {
                    call.respond(HttpStatusCode.NotFound)
                } else {
                    // Only client-side navigation gets HTML. Missing assets and
                    // API endpoints must stay 404, never an HTML response with 200.
                    call.response.headers.append(HttpHeaders.CacheControl, "no-cache")
                    call.respondResource("index.html", frontendPackage)
                }
            }
        }
    }
}

private suspend fun handleGameSession(
    session: DefaultWebSocketServerSession,
    networks: Map<GameType, NeuralNetwork?>,
    rooms: RoomManager
) {
    var room: GameRoom? = null
    val limiter = MessageLimit()
    try {
        for (frame in session.incoming) {
            if (frame !is Frame.Text) continue
            if (!limiter.allow()) {
                reject(session, "Zu viele Nachrichten. Bitte kurz warten.", "rate_limited")
                session.close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Nachrichtenlimit"))
                break
            }
            val text = frame.readText()
            if (text.length > 4096) {
                session.close(CloseReason(CloseReason.Codes.TOO_BIG, "Nachricht zu groß"))
                break
            }
            val msg = try {
                json.decodeFromString(ClientMessage.serializer(), text)
            } catch (_: Exception) {
                reject(session, "Ungültiges Nachrichtenformat.")
                continue
            }
            when (msg) {
                is ClientMessage.CreateRoom -> {
                    if (room != null) { reject(session, "Du bist bereits in einem Raum."); continue }
                    if (validPlayerName(msg.playerName) == null) {
                        reject(session, "Bitte gib einen gültigen Namen mit 1–20 Zeichen ein.")
                        continue
                    }
                    val created = rooms.createRoom(networks)
                    if (created == null) { reject(session, "Der Server ist ausgelastet. Bitte später erneut versuchen."); continue }
                    if (created.join(session, msg.playerName, created = true)) room = created
                }
                is ClientMessage.JoinRoom -> {
                    if (room != null) { reject(session, "Du bist bereits in einem Raum."); continue }
                    val found = rooms.getRoom(msg.roomCode)
                    if (found == null) { reject(session, "Raum nicht gefunden.", "room_not_found"); continue }
                    if (found.join(session, msg.playerName)) room = found
                }
                is ClientMessage.RejoinRoom -> {
                    if (room != null) { reject(session, "Du bist bereits in einem Raum."); continue }
                    val found = rooms.getRoom(msg.roomCode)
                    if (found == null) { reject(session, "Der Raum ist abgelaufen.", "room_expired"); continue }
                    if (found.rejoin(session, msg.reconnectToken)) room = found
                }
                ClientMessage.LeaveRoom -> {
                    room?.disconnect(session, leave = true)
                    room = null
                }
                else -> {
                    val current = room
                    if (current == null) reject(session, "Bitte zuerst einem Raum beitreten.")
                    else current.handle(session, msg)
                }
            }
        }
    } finally {
        // Cleanup must survive cancellation of the WebSocket coroutine.
        withContext(NonCancellable) { room?.disconnect(session) }
    }
}

internal fun isAllowedOrigin(origin: String?, host: String, allowed: Set<String>): Boolean {
    if (origin == null) return true // Native clients do not send browser credentials.
    if (origin in allowed) return true
    return runCatching {
        val uri = URI(origin)
        val localHosts = setOf("localhost", "127.0.0.1", "[::1]")
        uri.scheme in listOf("http", "https") && uri.userInfo == null &&
            (uri.rawAuthority.equals(host, ignoreCase = true) ||
                (host.substringBefore(':') in localHosts && uri.host in localHosts))
    }.getOrDefault(false)
}

internal class MessageLimit(private val maximum: Int = 30, private val windowMillis: Long = 10_000) {
    private var start = System.nanoTime() / 1_000_000
    private var count = 0
    fun allow(now: Long = System.nanoTime() / 1_000_000): Boolean {
        if (now - start >= windowMillis) { start = now; count = 0 }
        return ++count <= maximum
    }
}

private class ConnectionLimits {
    private data class Entry(var active: Int = 0, var opened: Int = 0, var start: Long = System.currentTimeMillis())
    private val entries = mutableMapOf<String, Entry>()
    private var total = 0

    @Synchronized fun acquire(address: String): Boolean {
        val now = System.currentTimeMillis()
        entries.entries.removeAll { it.value.active == 0 && now - it.value.start >= 60_000 }
        if (total >= 1000 || (address !in entries && entries.size >= 2000)) return false
        val entry = entries.getOrPut(address) { Entry() }
        if (now - entry.start >= 60_000) { entry.start = now; entry.opened = 0 }
        if (entry.active >= 64 || entry.opened >= 120) return false
        entry.active++
        entry.opened++
        total++
        return true
    }

    @Synchronized fun release(address: String) {
        entries[address]?.let { it.active--; total-- }
    }
}

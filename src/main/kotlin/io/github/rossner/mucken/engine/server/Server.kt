package io.github.rossner.mucken.engine.server

import io.github.rossner.mucken.engine.agent.rl.NeuralNetwork
import io.github.rossner.mucken.engine.model.GameType
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.http.content.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import io.ktor.server.response.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.time.Duration.Companion.seconds

// Track which room+seat each WebSocket session belongs to
data class SessionInfo(val roomCode: String, val playerIndex: io.github.rossner.mucken.engine.model.PlayerIndex)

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

fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080

    val networks: Map<GameType, NeuralNetwork?> = mapOf(
        GameType.MUCK to loadNetwork("MODEL_PATH_MUCK", "models/rl_muck_model.bin"),
        GameType.WENZ to loadNetwork("MODEL_PATH_WENZ", "models/rl_wenz_model.bin")
    )

    embeddedServer(Netty, port = port) {
        install(ContentNegotiation) { json(json) }
        install(CORS) {
            anyHost()
            allowHeader(HttpHeaders.ContentType)
            allowMethod(HttpMethod.Options)
        }
        install(WebSockets) {
            pingPeriod = 15.seconds
            timeout = 30.seconds
            maxFrameSize = Long.MAX_VALUE
            masking = false
        }

        // Periodic cleanup of finished rooms
        launch {
            while (true) {
                delay(60_000)
                RoomManager.cleanupFinished()
            }
        }

        routing {
            webSocket("/game") {
                handleGameSession(this, networks)
            }

            // Network visualization API
            get("/api/network/{type}") {
                val typeStr = call.parameters["type"]?.uppercase() ?: ""
                val gameType = when (typeStr) {
                    "MUCK" -> GameType.MUCK
                    "WENZ" -> GameType.WENZ
                    else -> { call.respond(HttpStatusCode.BadRequest, "Unknown type"); return@get }
                }
                val network = networks[gameType]
                if (network == null) {
                    call.respond(NetworkDto(typeStr, false))
                } else {
                    call.respond(network.buildDto(typeStr))
                }
            }

            // Serve static frontend files
            staticResources("/", "static") {
                default("index.html")
            }

            // SPA fallback: serve index.html for any non-file route
            get("{...}") {
                val resource = Thread.currentThread().contextClassLoader.getResource("static/index.html")
                if (resource != null) {
                    call.respondText(resource.readText(), ContentType.Text.Html)
                }
            }
        }
    }.start(wait = true)
}

private suspend fun handleGameSession(session: DefaultWebSocketServerSession, networks: Map<GameType, NeuralNetwork?>) {
    var sessionInfo: SessionInfo? = null

    try {
        for (frame in session.incoming) {
            if (frame !is Frame.Text) continue
            val text = frame.readText()
            val msg = try {
                json.decodeFromString(ClientMessage.serializer(), text)
            } catch (e: Exception) {
                session.send(json.encodeToString(ServerMessage.serializer(),
                    ServerMessage.Error("Invalid message format: ${e.message}")))
                continue
            }

            when (msg) {
                is ClientMessage.CreateRoom -> {
                    if (sessionInfo != null) {
                        session.send(json.encodeToString(ServerMessage.serializer(),
                            ServerMessage.Error("Already in a room")))
                        continue
                    }
                    val room = RoomManager.createRoom(networks)
                    val player = room.addPlayer(session, msg.playerName)
                    if (player == null) {
                        session.send(json.encodeToString(ServerMessage.serializer(),
                            ServerMessage.Error("Could not create room")))
                        continue
                    }
                    sessionInfo = SessionInfo(room.code, player.playerIndex)
                    session.send(json.encodeToString(ServerMessage.serializer(),
                        ServerMessage.RoomCreated(room.code, player.playerIndex.value)))
                    broadcastLobby(room)
                }

                is ClientMessage.JoinRoom -> {
                    if (sessionInfo != null) {
                        session.send(json.encodeToString(ServerMessage.serializer(),
                            ServerMessage.Error("Already in a room")))
                        continue
                    }
                    val room = RoomManager.getRoom(msg.roomCode)
                    if (room == null) {
                        session.send(json.encodeToString(ServerMessage.serializer(),
                            ServerMessage.Error("Room not found: ${msg.roomCode}")))
                        continue
                    }
                    val player = room.addPlayer(session, msg.playerName)
                    if (player == null) {
                        session.send(json.encodeToString(ServerMessage.serializer(),
                            ServerMessage.Error("Room is full or game already started")))
                        continue
                    }
                    sessionInfo = SessionInfo(room.code, player.playerIndex)
                    session.send(json.encodeToString(ServerMessage.serializer(),
                        ServerMessage.RoomJoined(room.code, player.playerIndex.value)))
                    broadcastLobby(room)
                }

                is ClientMessage.StartGame -> {
                    val info = sessionInfo ?: continue
                    val room = RoomManager.getRoom(info.roomCode) ?: continue
                    if (!room.isHost(info.playerIndex)) {
                        session.send(json.encodeToString(ServerMessage.serializer(),
                            ServerMessage.Error("Only the host can start the game")))
                        continue
                    }
                    room.startGame(CoroutineScope(Dispatchers.Default + SupervisorJob()))
                }

                is ClientMessage.SwitchSeat -> {
                    val info = sessionInfo ?: continue
                    val room = RoomManager.getRoom(info.roomCode) ?: continue
                    val target = io.github.rossner.mucken.engine.model.PlayerIndex.entries
                        .getOrNull(msg.targetIndex)
                    if (target == null) {
                        session.send(json.encodeToString(ServerMessage.serializer(),
                            ServerMessage.Error("Invalid seat index")))
                        continue
                    }
                    if (room.switchSeat(info.playerIndex, target)) {
                        sessionInfo = SessionInfo(info.roomCode, target)
                        session.send(json.encodeToString(ServerMessage.serializer(),
                            ServerMessage.RoomJoined(info.roomCode, target.value)))
                        broadcastLobby(room)
                    } else {
                        session.send(json.encodeToString(ServerMessage.serializer(),
                            ServerMessage.Error("Platzwechsel nicht möglich")))
                    }
                }

                is ClientMessage.PlayCard -> {
                    val info = sessionInfo ?: continue
                    val room = RoomManager.getRoom(info.roomCode) ?: continue
                    room.submitMove(info.playerIndex, msg.color, msg.value)
                }

                is ClientMessage.RejoinRoom -> {
                    if (sessionInfo != null) continue  // already in a room
                    val room = RoomManager.getRoom(msg.roomCode)
                    if (room == null) {
                        session.send(json.encodeToString(ServerMessage.serializer(),
                            ServerMessage.Error("Raum nicht gefunden")))
                        continue
                    }
                    val target = io.github.rossner.mucken.engine.model.PlayerIndex.entries
                        .getOrNull(msg.playerIndex)
                    if (target == null) continue
                    val player = room.rejoinPlayer(session, target, msg.playerName)
                    if (player == null) {
                        session.send(json.encodeToString(ServerMessage.serializer(),
                            ServerMessage.Error("Wiederverbindung fehlgeschlagen")))
                        continue
                    }
                    sessionInfo = SessionInfo(room.code, player.playerIndex)
                    session.send(json.encodeToString(ServerMessage.serializer(),
                        ServerMessage.RoomRejoined(room.code, player.playerIndex.value)))
                    room.sendCurrentState(player.playerIndex)
                    if (room.state == RoomState.LOBBY) broadcastLobby(room)
                }

                is ClientMessage.SetSeatAI -> {
                    val info = sessionInfo ?: continue
                    val room = RoomManager.getRoom(info.roomCode) ?: continue
                    if (!room.isHost(info.playerIndex)) continue
                    room.setSeatAI(msg.seatIndex, msg.useSmartAI)
                    broadcastLobby(room)
                }

                is ClientMessage.SetHintsAllowed -> {
                    val info = sessionInfo ?: continue
                    val room = RoomManager.getRoom(info.roomCode) ?: continue
                    if (!room.isHost(info.playerIndex)) continue
                    room.setHintsAllowed(msg.allowed)
                    broadcastLobby(room)
                }

                is ClientMessage.DeclareBid -> {
                    val info = sessionInfo ?: continue
                    val room = RoomManager.getRoom(info.roomCode) ?: continue
                    room.submitBid(info.playerIndex, msg.gameType)
                }

                is ClientMessage.RequestHint -> {
                    val info = sessionInfo ?: continue
                    val room = RoomManager.getRoom(info.roomCode) ?: continue
                    room.requestHint(info.playerIndex)
                }
            }
        }
    } finally {
        // Player disconnected
        val info = sessionInfo
        if (info != null) {
            val room = RoomManager.getRoom(info.roomCode)
            if (room != null) {
                room.removePlayer(info.playerIndex)
                if (room.isEmpty) {
                    RoomManager.removeRoom(info.roomCode)
                } else if (room.state == RoomState.LOBBY) {
                    broadcastLobby(room)
                }
            }
        }
    }
}

private suspend fun broadcastLobby(room: GameRoom) {
    val msg = room.buildLobbyUpdate()
    val text = json.encodeToString(ServerMessage.serializer(), msg)
    for (idx in io.github.rossner.mucken.engine.model.PlayerIndex.entries) {
        try {
            room.getPlayer(idx)?.session?.send(text)
        } catch (_: Exception) {}
    }
}

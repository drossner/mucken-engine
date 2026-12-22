package io.github.rossner.mucken.engine.model

enum class WinningRequirement { NORMAL, SCHNEIDER, SCHWARZ }

/** Order and values are the table's agreed house rules, not a regional default. */
enum class Bid(val commonName: String, val gameType: GameType, val requirement: WinningRequirement, val points: Int) {
    MUCK("Muck", GameType.MUCK, WinningRequirement.NORMAL, 2),
    WENZ("Wenz", GameType.WENZ, WinningRequirement.NORMAL, 3),
    SCHNEIDER_MUCK("Schneider Muck", GameType.MUCK, WinningRequirement.SCHNEIDER, 4),
    SCHNEIDER_WENZ("Schneider Wenz", GameType.WENZ, WinningRequirement.SCHNEIDER, 5),
    SCHWARZ_MUCK("Schwarz Muck", GameType.MUCK, WinningRequirement.SCHWARZ, 7),
    SCHWARZ_WENZ("Schwarz Wenz", GameType.WENZ, WinningRequirement.SCHWARZ, 8)
}

enum class Counter { KONTRA, RE }
data class CounterAnnouncement(val playerIndex: PlayerIndex, val counter: Counter)
data class BidAnnouncement(val playerIndex: PlayerIndex, val bid: Bid?, val round: Int)

data class GameContract(
    val bid: Bid? = null,
    val declarer: PlayerIndex? = null,
    val counters: List<CounterAnnouncement> = emptyList()
) {
    init {
        require((bid == null) == (declarer == null)) { "Bid and declarer must be set together" }
        require(counters.size <= 2 && (bid != null || counters.isEmpty())) { "No counters in Pflichtmuck" }
        counters.forEachIndexed { index, announcement ->
            require(announcement.counter == Counter.entries[index])
            require(announcement.playerIndex.teamIndex == if (index == 0) declarer!!.teamIndex.opponent() else declarer!!.teamIndex)
            require(counters.take(index).none { it.playerIndex == announcement.playerIndex })
        }
    }

    val gameType get() = bid?.gameType ?: GameType.PFLICHT_MUCK
    val basePoints get() = bid?.points ?: 1
    val multiplier get() = 1 shl counters.size
    val commonName get() = bid?.commonName ?: "Pflichtmuck"
    val declaringTeam get() = declarer?.teamIndex

    /** Kontra takes over only normal games; higher announced goals never switch. */
    val targetTeam: TeamIndex?
        get() = when {
            bid == null -> null
            bid.requirement != WinningRequirement.NORMAL -> declaringTeam
            counters.size == 1 -> declaringTeam!!.opponent()
            else -> declaringTeam
        }

    fun legalCounter(player: PlayerIndex, hasPlayed: Boolean): Counter? {
        if (hasPlayed || bid == null || counters.size >= 2) return null
        val team = if (counters.isEmpty()) declaringTeam!!.opponent() else declaringTeam
        return Counter.entries[counters.size].takeIf { player.teamIndex == team }
    }

    fun counter(player: PlayerIndex, hasPlayed: Boolean = false): GameContract {
        val next = requireNotNull(legalCounter(player, hasPlayed)) { "Counter is not allowed" }
        return copy(counters = counters + CounterAnnouncement(player, next))
    }
}

fun TeamIndex.opponent(): TeamIndex = if (this == TeamIndex.M) TeamIndex.D else TeamIndex.M

/** A clockwise auction. An overcall opens another complete round, including earlier passers. */
class Bidding(val forehand: PlayerIndex) {
    var contract: GameContract? = null
        private set
    var activePlayer: PlayerIndex? = forehand
        private set
    var round: Int = 1
        private set
    var completed: Boolean = false
        private set
    private var turns = 0
    private var overcalled = false
    private val announcements = mutableListOf<BidAnnouncement>()
    val history: List<BidAnnouncement> get() = announcements.toList()

    fun legalBids(player: PlayerIndex): List<Bid> {
        if (completed || player != activePlayer || contract?.declarer == player) return emptyList()
        return Bid.entries.filter { it.ordinal > (contract?.bid?.ordinal ?: -1) }
    }

    fun announce(player: PlayerIndex, bid: Bid?) {
        require(!completed && player == activePlayer) { "Not this player's bidding turn" }
        require(bid == null || bid in legalBids(player)) { "A bid must outrank the current contract" }
        if (bid != null) {
            if (contract != null) overcalled = true
            contract = GameContract(bid, player)
        }
        announcements += BidAnnouncement(player, bid, round)
        turns++
        if (turns == PlayerIndex.entries.size) {
            if (overcalled) {
                round++
                turns = 0
                overcalled = false
                activePlayer = forehand
            } else {
                completed = true
                activePlayer = null
                if (contract == null) contract = GameContract()
            }
        } else activePlayer = player.nextClockwise()
    }

    fun counter(player: PlayerIndex) {
        require(!completed) { "Bidding has ended" }
        contract = requireNotNull(contract) { "No game has been announced" }.counter(player)
        completed = true
        activePlayer = null
    }
}

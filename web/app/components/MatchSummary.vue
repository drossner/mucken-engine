<template>
  <section class="match-summary" :class="`summary-${outcome}`" aria-labelledby="summary-heading">
    <span class="section-eyebrow">{{ result.matchWinner ? 'Das war der Match' : 'Die Runde ist gespielt' }}</span>
    <h2 id="summary-heading">Spiel vorbei!</h2>
    <div class="result-emblem" aria-hidden="true">
      <svg viewBox="0 0 100 80" focusable="false">
        <path d="M31 12h38v20c0 18-9 25-19 25s-19-7-19-25Zm0 6H18v10c0 13 9 17 17 17m34-27h13v10c0 13-9 17-17 17M50 57v12m-14 3h28" fill="none" stroke="currentColor" stroke-width="3.5" stroke-linecap="round" stroke-linejoin="round" />
        <path d="m50 21 3 7 8 1-6 5 2 8-7-4-7 4 2-8-6-5 8-1Z" fill="currentColor" />
      </svg>
    </div>
    <h3 class="result-title">{{ resultTitle }}</h3>
    <p class="result-explanation">{{ resultExplanation }}</p>
    <section v-if="result.scoring && result.winningTeam !== 'draw'" class="score-breakdown" aria-label="Wertung">
      <strong>{{ result.contract?.label }}</strong>
      <p>{{ result.scoring.basePoints }} Grundwert<span v-if="result.scoring.schneiderBonus"> + {{ result.scoring.schneiderBonus }} Schneider</span><span v-if="result.scoring.schwarzBonus"> + {{ result.scoring.schwarzBonus }} Schwarz</span>
        <span v-if="result.scoring.multiplier > 1"> · danach ×{{ result.scoring.multiplier }} ({{ result.contract?.counters.map(c => c.counter === 'RE' ? 'Re' : 'Kontra').join(' / ') }})</span>
        = <strong>{{ result.gamePoints }} Matchpunkte</strong>
      </p>
    </section>

    <div class="round-scorecards">
      <article
        v-for="team in ['M', 'D']"
        :key="team"
        class="round-scorecard"
        :class="{ 'round-winner': result.winningTeam === team }"
        :aria-label="`Team ${team}: ${result.scores[team] ?? 0} Augen`"
      >
        <span class="scorecard-team">Team {{ team }} <span v-if="team === myTeam">· Dein Team</span></span>
        <strong class="scorecard-eyes">{{ result.scores[team] ?? 0 }}<small>Augen</small></strong>
        <span class="scorecard-members">{{ teamMembers(team) }}</span>
        <span class="scorecard-award">{{ result.winningTeam === team ? `+${result.gamePoints} Matchpunkte` : result.winningTeam === 'draw' ? 'Unentschieden' : 'Keine Matchpunkte' }}</span>
      </article>
    </div>

    <section class="match-progress" aria-label="Matchstand">
      <div class="match-progress-heading"><h4>Der Weg zu 21</h4><span>Matchpunkte</span></div>
      <div v-for="team in ['M', 'D']" :key="team" class="match-progress-row">
        <span>Team {{ team }}</span>
        <div
          class="match-progress-track"
          role="progressbar"
          :aria-label="`Matchpunkte Team ${team}`"
          :aria-valuenow="Math.min(result.matchScores[team] ?? 0, 21)"
          :aria-valuetext="`${result.matchScores[team] ?? 0} von 21 Matchpunkten`"
          :aria-valuemin="0"
          :aria-valuemax="21"
        ><span :style="{ width: `${Math.min((result.matchScores[team] ?? 0) / 21, 1) * 100}%` }"></span></div>
        <strong>{{ result.matchScores[team] ?? 0 }}<small>/21</small></strong>
      </div>
    </section>

    <div class="summary-actions">
      <template v-if="result.matchWinner">
        <p class="match-winner-line">Team {{ result.matchWinner }} gewinnt den Match!</p>
        <button class="btn btn-primary next-round-button" @click="$emit('newMatch')">Neuer Match <span aria-hidden="true">→</span></button>
      </template>
      <template v-else>
        <button v-if="isHost" class="btn btn-primary next-round-button" :disabled="busy" @click="$emit('nextRound')">
          {{ busy ? 'Bitte warten…' : 'Nächste Runde' }} <span aria-hidden="true">→</span>
        </button>
        <p v-else class="summary-waiting">{{ hostName || 'Der Host' }} startet die nächste Runde.</p>
        <p class="summary-footnote">Neue Karten. Gleiches Team. Weiter geht’s.</p>
      </template>
    </div>
  </section>
</template>

<script setup lang="ts">
import type { GameOver } from '~/composables/useGameSocket'
import type { DeepReadonly } from 'vue'

const props = defineProps<{
  result: DeepReadonly<GameOver>
  myTeam: string | null
  isHost: boolean
  hostName: string
  busy: boolean
  gameType: string
}>()
defineEmits<{ nextRound: []; newMatch: [] }>()
const outcome = computed(() => props.result.winningTeam === 'draw' ? 'draw' : props.result.winningTeam === props.myTeam ? 'win' : 'loss')
const resultTitle = computed(() => {
  if (props.result.matchWinner) return props.result.matchWinner === props.myTeam ? 'Match gewonnen!' : `Team ${props.result.matchWinner} holt den Match.`
  return outcome.value === 'draw' ? 'Geteilt ist auch gespielt.' : outcome.value === 'win' ? 'Diese Runde gehört euch!' : 'Die nächste gehört euch.'
})
const resultExplanation = computed(() => {
  if (props.result.scoring) return props.result.scoring.explanation
  if (outcome.value === 'draw') return '60:60 Punkten. Diese Runde werden keine Matchpunkte vergeben.'
  return `Team ${props.result.winningTeam} gewinnt ${props.gameType === 'WENZ' ? 'den Wenz' : 'den Muck'} und erhält ${props.result.gamePoints} Matchpunkte.`
})
function teamMembers(team: string) {
  return props.result.players.filter(p => p.team === team).map(p => p.name).join(' & ')
}
</script>

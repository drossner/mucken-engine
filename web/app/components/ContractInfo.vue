<template>
  <section class="contract-info" aria-label="Aktuelles Spiel">
    <div class="contract-heading">
      <div>
        <span class="section-eyebrow">{{ contract.declarerIndex === null ? 'Alle haben gepasst' : `Angesagt von ${playerNames[contract.declarerIndex] || `KI ${contract.declarerIndex + 1}`}` }}</span>
        <h3>{{ contract.label }}</h3>
      </div>
      <span class="contract-stake">{{ contract.requirement === 'PFLICHT' ? '' : 'ab ' }}{{ contract.minimumPoints }} <small>Matchpunkte</small></span>
    </div>
    <p class="contract-target">{{ contractTarget(contract) }}</p>
    <div v-if="contract.counters.length" class="counter-history">
      <span v-for="counter in contract.counters" :key="counter.counter">{{ counter.counter === 'RE' ? 'Re' : 'Kontra' }} · {{ playerNames[counter.playerIndex] || `KI ${counter.playerIndex + 1}` }}</span>
      <strong>×{{ contract.multiplier }}</strong>
    </div>
    <div v-if="legalCounters.length" class="counter-actions">
      <button v-for="counter in legalCounters" :key="counter" class="btn btn-secondary" :aria-label="counter === 'RE' ? 'Re' : 'Kontra'" :disabled="busy" @click="$emit('counter', counter)">
        {{ counter === 'RE' ? 'Re' : 'Kontra' }} · Wert verdoppeln
      </button>
      <p>Nur vor deiner ersten Karte. Kontra beendet alle weiteren Spielansagen.</p>
    </div>
    <p v-else-if="contract.requirement === 'PFLICHT'" class="contract-footnote">Fester Wert: 1 Punkt, auch bei Schneider/Schwarz. Kein Kontra.</p>
    <p v-else class="contract-footnote">Erreichte, nicht angesagte Schneider/Schwarz-Boni kommen vor der Verdopplung dazu.</p>
  </section>
</template>

<script setup lang="ts">
import type { ContractDto } from '~/composables/useGameSocket'
import { contractTarget } from '~/utils/contracts'
defineProps<{
  contract: ContractDto
  playerNames: Readonly<Record<number, string>>
  legalCounters: readonly string[]
  busy: boolean
}>()
defineEmits<{ counter: [counter: string] }>()
</script>

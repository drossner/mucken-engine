<template>
  <section class="bid-controls" aria-label="Deine Ansage">
    <div class="bid-primary-actions">
      <button class="btn bid-pass-button" aria-label="Weiter" :aria-describedby="passId" :disabled="busy || !isMyTurn || !validBids.includes('PASS')" @click="$emit('bid', 'PASS')">Weiter</button>
      <button v-for="option in bidOptions.slice(0, 2)" :key="option.id" class="bid-option" :aria-label="option.label"
        :aria-describedby="`${descriptionId}-${option.id}`" :disabled="busy || !isMyTurn || !validBids.includes(option.id)" @click="$emit('bid', option.id)">
        <strong>{{ option.label }}</strong><span class="bid-value">{{ option.points }} Pkt.</span>
        <span :id="`${descriptionId}-${option.id}`" class="sr-only">{{ option.description }}</span>
      </button>
    </div>
    <span :id="passId" class="sr-only">Ich passe. Wenn alle passen, spielen wir Pflichtmuck um 1 Punkt.</span>
    <details class="advanced-bids">
      <summary>Schneider oder Schwarz ansagen</summary>
      <div class="bid-options">
        <button v-for="option in bidOptions.slice(2)" :key="option.id" class="bid-option" :aria-label="option.label"
          :aria-describedby="`${descriptionId}-${option.id}`" :disabled="busy || !isMyTurn || !validBids.includes(option.id)" @click="$emit('bid', option.id)">
          <strong>{{ option.label }}</strong><span class="bid-value">{{ option.points }} Pkt.</span>
          <span :id="`${descriptionId}-${option.id}`" class="sr-only">{{ option.description }}</span>
        </button>
      </div>
    </details>
  </section>
</template>

<script setup lang="ts">
import { bidOptions } from '~/utils/contracts'
defineProps<{ isMyTurn: boolean; busy: boolean; validBids: readonly string[] }>()
defineEmits<{ bid: [gameType: string] }>()
const passId = useId()
const descriptionId = useId()
</script>

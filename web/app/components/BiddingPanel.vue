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
    <button class="advanced-bids" type="button" @click="advancedOpen = true">Schneider oder Schwarz ansagen</button>
    <GameDialog v-model:open="advancedOpen" title="Schneider oder Schwarz ansagen">
      <div class="bid-options">
        <button v-for="option in bidOptions.slice(2)" :key="option.id" class="bid-option" :aria-label="option.label"
          :aria-describedby="`${descriptionId}-${option.id}`" :disabled="busy || !isMyTurn || !validBids.includes(option.id)" @click="chooseAdvanced(option.id)">
          <strong>{{ option.label }}</strong><span class="bid-value">{{ option.points }} Pkt.</span>
          <span :id="`${descriptionId}-${option.id}`" class="bid-option-description">{{ option.description }}</span>
        </button>
      </div>
    </GameDialog>
  </section>
</template>

<script setup lang="ts">
import { bidOptions } from '~/utils/contracts'
defineProps<{ isMyTurn: boolean; busy: boolean; validBids: readonly string[] }>()
const emit = defineEmits<{ bid: [gameType: string] }>()
const advancedOpen = ref(false)
function chooseAdvanced(bid: string) {
  emit('bid', bid)
  advancedOpen.value = false
}
const passId = useId()
const descriptionId = useId()
</script>

<template>
  <div class="hand" aria-label="Deine Karten">
    <PlayingCard
      v-for="card in hand"
      :key="`${card.color}-${card.value}`"
      :card="card"
      :playable="isPlayable(card)"
      :hinted="isHinted(card)"
      interactive
      :description="moveExplanation(card, isPlayable(card), isMyTurn, leadCard, gameType || 'MUCK')"
      @play="$emit('playCard', card)"
      @explain="explanation = $event"
    />
  </div>
  <p v-if="explanation" role="status" class="help-text">{{ explanation }}</p>
</template>

<script setup lang="ts">
import type { CardDto } from '~/composables/useGameSocket'
import { moveExplanation } from '~/utils/cards'

const props = defineProps<{
  hand: readonly CardDto[]
  validCards: readonly CardDto[]
  isMyTurn: boolean
  hintCard?: CardDto | null
  leadCard?: CardDto
  gameType?: string
}>()
const explanation = ref('')
watch(() => [props.isMyTurn, props.hand, props.leadCard], () => { explanation.value = '' })

defineEmits<{
  playCard: [card: CardDto]
}>()

function isPlayable(card: CardDto): boolean {
  if (!props.isMyTurn) return false
  return props.validCards.some(vc => vc.color === card.color && vc.value === card.value)
}

function isHinted(card: CardDto): boolean {
  if (!props.hintCard) return false
  return props.hintCard.color === card.color && props.hintCard.value === card.value
}
</script>

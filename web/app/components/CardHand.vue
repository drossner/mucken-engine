<template>
  <div class="hand">
    <PlayingCard
      v-for="card in hand"
      :key="`${card.color}-${card.value}`"
      :card="card"
      :playable="isPlayable(card)"
      :hinted="isHinted(card)"
      @play="$emit('playCard', card)"
    />
  </div>
</template>

<script setup lang="ts">
import type { CardDto } from '~/composables/useGameSocket'

const props = defineProps<{
  hand: CardDto[]
  validCards: CardDto[]
  isMyTurn: boolean
  hintCard?: CardDto | null
}>()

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

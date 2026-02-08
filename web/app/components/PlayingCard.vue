<template>
  <div
    class="playing-card"
    :class="[
      `color-${card.color}`,
      { playable, 'face-down': faceDown, 'is-face-card': isFaceCard, hinted }
    ]"
    @click="playable && $emit('play')"
  >
    <template v-if="!faceDown">
      <div class="card-corner top-left">
        <span class="corner-value">{{ valueLabel(card.value) }}</span>
        <SuitIcon :suit="card.color" :size="14" />
      </div>
      <div class="card-center">
        <SuitIcon :suit="card.color" :size="40" />
      </div>
      <div class="card-corner bottom-right">
        <span class="corner-value">{{ valueLabel(card.value) }}</span>
        <SuitIcon :suit="card.color" :size="14" />
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import type { CardDto } from '~/composables/useGameSocket'

const props = defineProps<{
  card: CardDto
  playable?: boolean
  faceDown?: boolean
  hinted?: boolean
}>()

defineEmits<{
  play: []
}>()

const isFaceCard = computed(() =>
  ['UNTER', 'OBER', 'KOENIG'].includes(props.card.value)
)

function valueLabel(value: string): string {
  switch (value) {
    case 'NEUN': return '9'
    case 'ZEHN': return '10'
    case 'UNTER': return 'U'
    case 'OBER': return 'O'
    case 'KOENIG': return 'K'
    case 'ASS': return 'A'
    default: return value
  }
}
</script>

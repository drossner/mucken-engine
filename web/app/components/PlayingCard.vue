<template>
  <component
    :is="interactive ? 'button' : 'div'"
    :type="interactive ? 'button' : undefined"
    class="playing-card"
    :aria-label="faceDown ? 'Verdeckte Karte' : cardLabel(card)"
    :aria-disabled="interactive && !playable ? true : undefined"
    :aria-description="description"
    :title="description"
    :class="[
      `color-${card.color}`,
      { playable, 'face-down': faceDown, 'is-face-card': isFaceCard, hinted }
    ]"
    @click="activate"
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
  </component>
</template>

<script setup lang="ts">
import type { CardDto } from '~/composables/useGameSocket'
import { cardLabel } from '~/utils/cards'

const props = defineProps<{
  card: CardDto
  playable?: boolean
  faceDown?: boolean
  hinted?: boolean
  interactive?: boolean
  description?: string
}>()

const emit = defineEmits<{
  play: []
  explain: [message: string]
}>()

function activate() {
  if (props.playable) emit('play')
  else if (props.description) emit('explain', props.description)
}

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

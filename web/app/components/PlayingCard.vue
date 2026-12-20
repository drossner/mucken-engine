<template>
  <component
    :is="interactive ? 'button' : 'div'"
    :type="interactive ? 'button' : undefined"
    :role="interactive ? undefined : 'img'"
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
        <template v-if="isFaceCard">
          <SuitIcon v-if="card.value === 'OBER'" class="portrait-suit portrait-suit-upper" :suit="card.color" :size="19" />
          <CardPortrait :rank="card.value" />
          <SuitIcon v-if="card.value !== 'OBER'" class="portrait-suit portrait-suit-lower" :suit="card.color" :size="19" />
          <span class="portrait-rank" aria-hidden="true">{{ rankName }}</span>
        </template>
        <template v-else>
          <span v-if="card.value === 'ASS'" class="ace-ornament" aria-hidden="true">✦</span>
          <SuitIcon class="main-suit" :suit="card.color" :size="54" />
          <span class="card-value-name" aria-hidden="true">{{ rankName }}</span>
        </template>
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
const rankName = computed(() => ({
  NEUN: 'Neun', ZEHN: 'Zehn', UNTER: 'Unter', OBER: 'Ober', KOENIG: 'König', ASS: 'Ass'
}[props.card.value] || props.card.value))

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

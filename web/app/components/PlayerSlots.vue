<template>
  <div style="display: flex; flex-wrap: wrap; gap: 0.5rem; justify-content: center;">
    <div
      v-for="p in players"
      :key="p.index"
      class="player-seat"
      :class="{ active: p.index === activePlayerIndex, 'is-ai': p.isAI }"
    >
      <span class="seat-indicator"></span>
      <span>{{ p.name }}</span>
      <span v-if="p.isAI" style="font-size: 0.75rem; opacity: 0.6;">(KI)</span>
      <span v-if="p.index === myPlayerIndex" style="font-size: 0.75rem; opacity: 0.6;">(Du)</span>
      <span style="font-size: 0.7rem; opacity: 0.5; margin-left: auto;">{{ p.team }}</span>
    </div>
  </div>
</template>

<script setup lang="ts">
import type { GamePlayerInfo } from '~/composables/useGameSocket'

defineProps<{
  players: readonly GamePlayerInfo[]
  activePlayerIndex: number
  myPlayerIndex: number
}>()
</script>

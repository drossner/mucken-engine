<template>
  <div class="game-board panel">
    <div v-if="board.length === 0" style="opacity: 0.4; padding: 2rem 0;">
      Noch keine Karten gespielt
    </div>
    <div v-else class="board-cards">
      <div v-for="bc in board" :key="`${bc.card.color}-${bc.card.value}`" class="board-card-wrapper">
        <span class="player-label">{{ bc.playerName }}</span>
        <PlayingCard :card="bc.card" />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import type { BoardCardDto } from '~/composables/useGameSocket'

defineProps<{
  board: BoardCardDto[]
}>()
</script>

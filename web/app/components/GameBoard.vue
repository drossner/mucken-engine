<template>
  <div class="game-board panel">
    <div class="board-table">
      <!-- top = teammate (offset +2) -->
      <div class="board-slot board-slot-top">
        <span class="player-label">{{ slotName(2) }}</span>
        <div class="card-area">
          <PlayingCard v-if="slotCard(2)" :card="slotCard(2)!" />
          <div v-else class="board-slot-empty" />
        </div>
      </div>

      <!-- left = next player clockwise (offset +1) -->
      <div class="board-slot board-slot-left">
        <span class="player-label">{{ slotName(1) }}</span>
        <div class="card-area">
          <PlayingCard v-if="slotCard(1)" :card="slotCard(1)!" />
          <div v-else class="board-slot-empty" />
        </div>
      </div>

      <!-- center placeholder -->
      <div class="board-center" />

      <!-- right = previous player clockwise (offset +3) -->
      <div class="board-slot board-slot-right">
        <span class="player-label">{{ slotName(3) }}</span>
        <div class="card-area">
          <PlayingCard v-if="slotCard(3)" :card="slotCard(3)!" />
          <div v-else class="board-slot-empty" />
        </div>
      </div>

      <!-- bottom = me (offset +0) -->
      <div class="board-slot board-slot-bottom">
        <div class="card-area">
          <PlayingCard v-if="slotCard(0)" :card="slotCard(0)!" />
          <div v-else class="board-slot-empty" />
        </div>
        <span class="player-label">{{ slotName(0) }}</span>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import type { BoardCardDto } from '~/composables/useGameSocket'

const props = defineProps<{
  board: readonly BoardCardDto[]
  myPlayerIndex: number
}>()

function playerIndexAt(offset: number): number {
  return (props.myPlayerIndex + offset) % 4
}

function slotCard(offset: number) {
  const idx = playerIndexAt(offset)
  return props.board.find(bc => bc.playerIndex === idx)?.card ?? null
}

function slotName(offset: number): string {
  const idx = playerIndexAt(offset)
  return props.board.find(bc => bc.playerIndex === idx)?.playerName ?? ''
}
</script>

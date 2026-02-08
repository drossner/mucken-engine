<template>
  <div class="score-bar">
    <div class="score-team team-M">
      Team M: {{ scores.M ?? 0 }}
      <span v-if="matchScores" class="match-pts">({{ matchScores.M ?? 0 }})</span>
    </div>
    <div class="score-team team-D">
      Team D: {{ scores.D ?? 0 }}
      <span v-if="matchScores" class="match-pts">({{ matchScores.D ?? 0 }})</span>
    </div>
  </div>
</template>

<script setup lang="ts">
defineProps<{
  scores: Record<string, number>
  matchScores?: Record<string, number>
}>()
</script>

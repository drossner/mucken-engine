<template>
  <div class="score-bar">
    <div class="score-team team-M">
      Team M: {{ scores.M ?? 0 }}
    </div>
    <div class="score-team team-D">
      Team D: {{ scores.D ?? 0 }}
    </div>
  </div>
</template>

<script setup lang="ts">
defineProps<{
  scores: Record<string, number>
}>()
</script>

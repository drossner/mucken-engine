<template>
  <!-- Eichel (Acorn) -->
  <svg v-if="suit === 'EICHEL'" :width="size" :height="size" viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg">
    <ellipse cx="50" cy="65" rx="22" ry="28" fill="#6B3A2A"/>
    <ellipse cx="50" cy="65" rx="18" ry="24" fill="#8B5E3C"/>
    <path d="M30 42 Q50 20 70 42 Q70 52 50 48 Q30 52 30 42Z" fill="#4A7C3F"/>
    <rect x="47" y="30" width="6" height="14" rx="2" fill="#6B3A2A"/>
  </svg>

  <!-- Gruen (Leaf) -->
  <svg v-else-if="suit === 'GRUEN'" :width="size" :height="size" viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg">
    <path d="M50 15 Q80 35 70 65 Q60 85 50 90 Q40 85 30 65 Q20 35 50 15Z" fill="#2E8B3C"/>
    <path d="M50 15 Q75 40 65 65 Q55 82 50 88" fill="none" stroke="#1A5C28" stroke-width="2"/>
    <line x1="50" y1="30" x2="35" y2="55" stroke="#1A5C28" stroke-width="1.5"/>
    <line x1="50" y1="40" x2="65" y2="60" stroke="#1A5C28" stroke-width="1.5"/>
    <line x1="50" y1="50" x2="38" y2="70" stroke="#1A5C28" stroke-width="1.5"/>
  </svg>

  <!-- Herz (Heart) -->
  <svg v-else-if="suit === 'HERZ'" :width="size" :height="size" viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg">
    <path d="M50 85 Q15 55 15 35 Q15 15 35 15 Q50 15 50 30 Q50 15 65 15 Q85 15 85 35 Q85 55 50 85Z" fill="#C0392B"/>
    <path d="M50 78 Q22 52 22 36 Q22 22 35 22 Q46 22 50 33" fill="#D64541" opacity="0.5"/>
  </svg>

  <!-- Schellen (Bell) -->
  <svg v-else-if="suit === 'SCHELLEN'" :width="size" :height="size" viewBox="0 0 100 100" xmlns="http://www.w3.org/2000/svg">
    <path d="M35 30 Q35 15 50 15 Q65 15 65 30 L72 70 Q72 80 50 80 Q28 80 28 70Z" fill="#D4A017"/>
    <path d="M38 32 Q38 20 50 20 Q62 20 62 32 L68 68 Q68 76 50 76 Q32 76 32 68Z" fill="#E8B829"/>
    <ellipse cx="50" cy="80" rx="8" ry="4" fill="#D4A017"/>
    <circle cx="50" cy="88" r="5" fill="#D4A017"/>
    <circle cx="50" cy="88" r="3" fill="#E8B829"/>
  </svg>
</template>

<script setup lang="ts">
defineProps<{
  suit: string
  size?: number
}>()
</script>

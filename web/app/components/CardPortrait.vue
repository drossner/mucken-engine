<template>
  <!-- Original inline artwork: no image downloads or external font dependencies. -->
  <svg class="card-portrait" viewBox="0 0 84 120" aria-hidden="true" focusable="false">
    <path d="M42 3 76 24v72l-34 21L8 96V24Z" fill="#e8dcc4" stroke="currentColor" stroke-width="1" />
    <path d="m13 29 29-19 29 19M13 91l29 19 29-19" fill="none" stroke="currentColor" opacity=".35" />
    <g v-for="rotation in [0, 180]" :key="rotation" :transform="`rotate(${rotation} 42 60)`">
      <!-- Officer's staff / Unter's halberd. -->
      <path d="M65 16v43" stroke="#67503a" stroke-width="2.5" />
      <path v-if="rank === 'UNTER'" d="m65 10-5 12h10l-5-12m0 14 9 2-9 7" fill="#83958b" stroke="#33463e" stroke-width="1.3" />
      <path v-else d="m65 10 4 5-4 5-4-5Z" fill="#c69a43" stroke="#705325" />
      <!-- Coat, shirt and sash. -->
      <path d="m28 39-10 9-3 13h47l-3-13-10-9Z" fill="currentColor" stroke="#473a2b" stroke-width="1.3" />
      <path d="m33 38 8 18 7-18" fill="#fff3d4" stroke="#745c3e" stroke-width="1" />
      <path d="m25 43 26 18h10L32 39Z" fill="#d2a64e" stroke="#947334" stroke-width=".8" />
      <path d="m20 48 10 7m24-10 8 7" fill="none" stroke="#ead6ad" stroke-width="2" />
      <circle cx="41" cy="57" r="1.4" fill="#f3d37e" />
      <!-- Face, ear, hair, nose and moustache. -->
      <path d="M31 25q0-12 11-12 12 0 12 12l-3 12-10 7-9-8Z" fill="#edc498" stroke="#634632" stroke-width="1.1" />
      <path d="m31 27-2-8 9-8 14 6 3 11-4-6-4-4-7 5-7 1Z" fill="#67462f" />
      <path d="m32 28-3-1 1 7 3 1m17-7 4-1-1 7-3 1" fill="#edc498" stroke="#634632" stroke-width=".8" />
      <path d="M36 29h2m7 0h2m-5 1-2 5h4" fill="none" stroke="#473526" stroke-width="1.3" stroke-linecap="round" />
      <path d="m35 36 6-2 7 2-3 2-4-1-4 1Z" fill="#67462f" />
      <path d="m38 40 4 1 4-1" fill="none" stroke="#81543d" stroke-width="1" />
      <!-- A crown for the König, feathered hats distinguish Ober and Unter. -->
      <template v-if="rank === 'KOENIG'">
        <path d="m29 20-2-12 9 6 6-10 6 10 9-6-3 12Z" fill="#c99f43" stroke="#71582d" stroke-width="1.2" />
        <path d="M30 21h23" stroke="#765c32" stroke-width="3" />
        <circle cx="42" cy="15" r="2" fill="currentColor" />
      </template>
      <template v-else>
        <path d="m29 20 4-9 17-2 5 11Z" fill="currentColor" stroke="#473a2b" stroke-width="1.3" />
        <path d="M26 21q16-5 31 0l-3 3H29Z" fill="#63513a" stroke="#473a2b" />
        <path v-if="rank === 'OBER'" d="M47 13Q46 1 59 3q-1 8-12 10" fill="#f3ead1" stroke="#857559" stroke-width="1" />
        <path v-else d="m48 14 7-7 1 7-8 3" fill="#cfa54b" stroke="#857559" stroke-width="1" />
      </template>
    </g>
    <path d="M11 60h62" stroke="#a27e40" stroke-width="2" />
    <path d="m30 60 12-6 12 6-12 6Z" fill="#f6ecd7" stroke="currentColor" stroke-width="1.2" />
  </svg>
</template>

<script setup lang="ts">
defineProps<{ rank: string }>()
</script>

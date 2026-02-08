<template>
  <div class="landing">
    <div style="position: relative; display: inline-block;">
      <h1>MUCKEN</h1>
      <span class="alpha-badge">alpha</span>
    </div>
    <p class="subtitle">Kartenspiel</p>

    <div class="actions">
      <input
        v-model="playerName"
        class="input"
        placeholder="Dein Name"
        maxlength="20"
        @keyup.enter="create"
      />

      <button class="btn btn-primary" :disabled="!playerName.trim()" @click="create">
        Neues Spiel erstellen
      </button>

      <div class="join-row">
        <input
          v-model="joinCode"
          class="input"
          placeholder="Raum-Code"
          maxlength="4"
          style="text-transform: uppercase; letter-spacing: 4px; text-align: center;"
          @keyup.enter="join"
        />
        <button class="btn btn-secondary" :disabled="!playerName.trim() || !joinCode.trim()" @click="join">
          Beitreten
        </button>
      </div>

      <p v-if="error" style="color: var(--danger);">{{ error }}</p>
    </div>

    <div class="landing-footer">
      <NuxtLink to="/viz" class="viz-link">AI-Netzwerk-Visualisierung →</NuxtLink>
    </div>
  </div>
</template>

<script setup lang="ts">
const { createRoom, joinRoom, phase, roomCode, error } = useGameSocket()
const router = useRouter()

const playerName = ref('')
const joinCode = ref('')

function create() {
  if (!playerName.value.trim()) return
  createRoom(playerName.value.trim())
}

function join() {
  if (!playerName.value.trim() || !joinCode.value.trim()) return
  joinRoom(joinCode.value.trim(), playerName.value.trim())
}

watch(phase, (p) => {
  if (p === 'lobby' && roomCode.value) {
    router.push(`/room/${roomCode.value}`)
  }
})
</script>

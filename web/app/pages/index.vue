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
        aria-label="Dein Name"
        autocomplete="nickname"
        class="input"
        placeholder="Dein Name"
        maxlength="20"
        @keyup.enter="create"
      />

      <button class="btn btn-primary" :disabled="busy || !playerName.trim()" @click="create">
        {{ busy ? 'Verbinden…' : 'Neues Spiel erstellen' }}
      </button>

      <div class="join-row">
        <input
          v-model="joinCode"
          aria-label="Raum-Code"
          autocomplete="off"
          class="input"
          placeholder="Raum-Code"
          maxlength="4"
          style="text-transform: uppercase; letter-spacing: 4px; text-align: center;"
          @keyup.enter="join"
        />
        <button class="btn btn-secondary" :disabled="busy || !playerName.trim() || joinCode.trim().length !== 4" @click="join">
          Beitreten
        </button>
      </div>

      <p v-if="invite" class="help-text">Du wurdest in Raum {{ invite }} eingeladen. Gib deinen Namen ein und tritt bei.</p>
      <button v-if="resumeCode" class="btn btn-secondary" :disabled="busy" @click="resume">
        Spiel in Raum {{ resumeCode }} fortsetzen
      </button>
      <p v-if="error" role="alert" class="error-message">{{ error }}</p>
    </div>

    <RulesGuide />
    <div class="landing-footer">
      <NuxtLink to="/viz" class="viz-link">AI-Netzwerk-Visualisierung →</NuxtLink>
    </div>
  </div>
</template>

<script setup lang="ts">
const { createRoom, joinRoom, phase, roomCode, error, connecting, pendingAction,
  isReconnecting, savedRoom, restoreSession } = useGameSocket()
const router = useRouter()
const route = useRoute()

const playerName = ref('')
const joinCode = ref('')
const resumeCode = ref<string | null>(null)
const invite = computed(() => typeof route.query.room === 'string' ? route.query.room.toUpperCase() : '')
const busy = computed(() => connecting.value || !!pendingAction.value || isReconnecting.value)

onMounted(() => {
  try { playerName.value = localStorage.getItem('mucken.playerName') || '' } catch { /* Optional. */ }
  joinCode.value = invite.value
  resumeCode.value = savedRoom()
})

function resume() {
  if (restoreSession() && resumeCode.value) router.push(`/room/${resumeCode.value}`)
}

function create() {
  if (busy.value || !playerName.value.trim()) return
  createRoom(playerName.value.trim())
}

function join() {
  if (busy.value || !playerName.value.trim() || joinCode.value.trim().length !== 4) return
  joinRoom(joinCode.value.trim(), playerName.value.trim())
}

watch(phase, (p) => {
  if (p === 'lobby' && roomCode.value) {
    router.push(`/room/${roomCode.value}`)
  }
})
</script>

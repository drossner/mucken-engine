<template>
  <div class="viz-page container">
    <div class="viz-header">
      <NuxtLink to="/" class="back-link">← Zurück</NuxtLink>
      <h2>Netzwerk-Visualisierung</h2>
    </div>

    <div class="model-tabs">
      <button
        v-for="t in ['MUCK', 'WENZ']"
        :key="t"
        class="btn"
        :class="selectedType === t ? 'btn-primary' : 'btn-secondary'"
        @click="loadModel(t)"
      >{{ t }}</button>
    </div>

    <div v-if="loading" class="loading-text">Lade Modell...</div>
    <div v-else-if="!network?.available" class="unavailable-text">
      Kein trainiertes {{ selectedType }}-Modell auf dem Server gefunden.
    </div>

    <template v-else-if="network">
      <!-- Architecture overview -->
      <div class="panel viz-section">
        <h3>Architektur</h3>
        <div class="arch-diagram">
          <div
            v-for="(size, i) in [network.inputSize, network.hidden1Size, network.hidden2Size, network.outputSize]"
            :key="i"
            class="arch-col"
          >
            <div
              class="arch-bar"
              :style="{ height: Math.round(size / network.inputSize * 160) + 'px' }"
            />
            <div class="arch-size">{{ size }}</div>
            <div class="arch-label">{{ ['Eingabe', 'Hidden 1', 'Hidden 2', 'Ausgabe'][i] }}</div>
          </div>
        </div>
        <div class="arch-stats">
          <span>{{ network.paramCount.toLocaleString() }} Parameter</span>
          <span>{{ network.adamT.toLocaleString() }} Adam-Schritte</span>
        </div>
      </div>

      <!-- Input channel importance -->
      <div class="panel viz-section">
        <h3>Eingabe-Wichtigkeit (L1-Spaltennorm W1)</h3>
        <div class="importance-chart">
          <div v-for="ch in channelImportance" :key="ch.name" class="importance-row">
            <div class="importance-label">{{ ch.name }}</div>
            <div class="importance-track">
              <div class="importance-fill" :style="{ width: ch.normalized * 100 + '%' }" />
            </div>
            <div class="importance-val">{{ ch.value.toFixed(3) }}</div>
          </div>
        </div>
      </div>

      <!-- Output card preference (b3) -->
      <div class="panel viz-section">
        <h3>Ausgabe-Präferenz (Layer-3-Bias)</h3>
        <p class="viz-tip">
          Zeigt, welche Karten der Agent in einer <em>neutralen</em> Spielsituation (leerer Tisch, keine bekannten Handkarten)
          bevorzugt — also die Grundneigung des Netzes, sortiert von oben nach unten.
          Im echten Spiel überlagern Handkarten, Tischkarten und Spielverlauf diese Tendenz stark.
        </p>
        <p class="viz-tip trump-tip">
          <strong>Trumpf bei {{ selectedType }}:</strong>
          <span v-if="selectedType === 'WENZ'"> Nur alle vier <em>Unter</em>.</span>
          <span v-else> Alle <em>Herz</em>-Karten sowie alle <em>Ober</em> und <em>Unter</em> (egal welche Farbe).</span>
        </p>
        <div class="output-chart">
          <div v-for="item in sortedOutputPreference" :key="item.index" class="output-row">
            <div class="output-card-name" :class="`output-suit-${item.color.toLowerCase()}`">
              {{ item.colorLong }} {{ item.valueLong }}
              <span v-if="item.isTrumpf" class="trump-badge">Trumpf</span>
            </div>
            <div class="output-bar-track">
              <div
                class="output-bar-fill"
                :class="item.bias >= 0 ? 'pref-positive' : 'pref-negative'"
                :style="{ width: Math.abs(item.normalizedBias) * 100 + '%' }"
              />
            </div>
            <div class="output-bias-val" :class="item.bias >= 0 ? 'pref-positive' : 'pref-negative'">
              {{ item.bias >= 0 ? '+' : '' }}{{ item.bias.toFixed(3) }}
            </div>
          </div>
        </div>
        <p class="viz-tip" style="margin-top: 0.75rem;">
          💡 Positive Werte = eher bevorzugt, negative = eher gemieden. Der Betrag zeigt die Stärke der Neigung.
          Beachte: Trumpf-Karten werden oft höher eingestuft, da der Agent gelernt hat, sie strategisch zu halten.
        </p>
      </div>

      <!-- Weight heatmaps -->
      <div v-for="(layer, i) in network.layers" :key="`hm-${i}`" class="panel viz-section">
        <h3>Gewichtsmatrix Layer {{ i + 1 }} ({{ layer.rows }} × {{ layer.cols }})</h3>
        <p class="heatmap-legend">blau = negativ &nbsp;|&nbsp; weiß = ~0 &nbsp;|&nbsp; rot = positiv</p>
        <div class="heatmap-wrap">
          <canvas :ref="(el) => setCanvasRef(el as HTMLCanvasElement | null, i)" class="heatmap-canvas" />
        </div>
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
interface NetworkLayer {
  rows: number
  cols: number
  weights: number[]
  biases: number[]
}

interface NetworkData {
  type: string
  available: boolean
  inputSize: number
  hidden1Size: number
  hidden2Size: number
  outputSize: number
  adamT: number
  paramCount: number
  layers: NetworkLayer[]
}

const selectedType = ref('MUCK')
const loading = ref(false)
const network = ref<NetworkData | null>(null)
const canvasRefs: (HTMLCanvasElement | null)[] = reactive([null, null, null])

const COLORS = ['EICHEL', 'GRAS', 'HERZ', 'SCHELLE']
const VALUES = ['NEUN', 'ZEHN', 'UNTER', 'OBER', 'KOENIG', 'ASS']
const VALUE_LONG: Record<string, string> = { NEUN: '9', ZEHN: '10', UNTER: 'Unter', OBER: 'Ober', KOENIG: 'König', ASS: 'Ass' }
const COLOR_LONG: Record<string, string> = { EICHEL: 'Eichel', GRAS: 'Gras', HERZ: 'Herz', SCHELLE: 'Schelle' }

function isTrumpf(color: string, value: string): boolean {
  if (selectedType.value === 'WENZ') return value === 'UNTER'
  return color === 'HERZ' || value === 'OBER' || value === 'UNTER'
}

const CHANNEL_NAMES = [
  'Meine Hand', 'Erste Karte', 'Mein Team Tisch', 'Gegner Tisch',
  'Mein Team Stich', 'Gegner Stich', 'Erste Karte Team',
  'Meine Geschichte', 'Partner Geschichte', 'Gegner nächster',
  'Gegner vorheriger', 'Meine Punkte', 'Gegner Punkte'
]

const CHANNEL_RANGES = [
  [0, 24], [24, 48], [48, 72], [72, 96], [96, 120], [120, 144],
  [144, 145], [145, 169], [169, 193], [193, 217], [217, 241],
  [241, 242], [242, 243]
]

const sortedOutputPreference = computed(() => {
  if (!network.value?.layers[2]) return []
  const biases = network.value.layers[2].biases
  const maxAbs = Math.max(...biases.map(Math.abs))
  return biases
    .map((bias, i) => ({
      index: i,
      color: COLORS[Math.floor(i / 6)] || 'EICHEL',
      value: VALUES[i % 6] || 'NEUN',
      colorLong: COLOR_LONG[COLORS[Math.floor(i / 6)] || 'EICHEL'],
      valueLong: VALUE_LONG[VALUES[i % 6] || 'NEUN'],
      isTrumpf: isTrumpf(COLORS[Math.floor(i / 6)] || 'EICHEL', VALUES[i % 6] || 'NEUN'),
      bias,
      normalizedBias: maxAbs > 0 ? bias / maxAbs : 0
    }))
    .sort((a, b) => b.bias - a.bias)
})

function divergingColor(t: number): string {
  // t in [0,1]: 0=blue, 0.5=white, 1=red
  let r: number, g: number, b: number
  if (t > 0.5) {
    const s = (t - 0.5) * 2
    r = 220; g = Math.round(220 * (1 - s)); b = Math.round(220 * (1 - s))
  } else {
    const s = (0.5 - t) * 2
    r = Math.round(220 * (1 - s)); g = Math.round(220 * (1 - s)); b = 220
  }
  return `rgb(${r},${g},${b})`
}

const channelImportance = computed(() => {
  if (!network.value?.layers[0]) return []
  const { rows, cols, weights } = network.value.layers[0]
  // L1 column norm: for each input feature, sum |w| across all hidden neurons
  const importance = new Array(cols).fill(0)
  for (let i = 0; i < rows; i++) {
    for (let j = 0; j < cols; j++) {
      importance[j] += Math.abs(weights[i * cols + j] ?? 0)
    }
  }
  const groups = CHANNEL_RANGES.map((range, idx) => {
    const slice = importance.slice(range[0], range[1])
    const mean = slice.reduce((a: number, b: number) => a + b, 0) / slice.length
    return { name: CHANNEL_NAMES[idx], value: mean }
  })
  const maxVal = Math.max(...groups.map(g => g.value))
  return groups.map(g => ({ ...g, normalized: maxVal > 0 ? g.value / maxVal : 0 }))
})

function setCanvasRef(el: HTMLCanvasElement | null, index: number) {
  canvasRefs[index] = el
  if (el && network.value?.layers[index]) {
    renderHeatmap(el, network.value.layers[index])
  }
}

function renderHeatmap(canvas: HTMLCanvasElement, layer: NetworkLayer) {
  const { rows, cols, weights } = layer
  canvas.width = cols
  canvas.height = rows
  const ctx = canvas.getContext('2d')
  if (!ctx) return
  const imageData = ctx.createImageData(cols, rows)
  const maxAbs = weights.reduce((m, v) => Math.max(m, Math.abs(v)), 0)

  for (let i = 0; i < rows * cols; i++) {
    const val = maxAbs > 0 ? (weights[i] ?? 0) / maxAbs : 0
    const t = val * 0.5 + 0.5
    let r: number, g: number, b: number
    if (t > 0.5) {
      const s = (t - 0.5) * 2
      r = 220; g = Math.round(220 * (1 - s)); b = Math.round(220 * (1 - s))
    } else {
      const s = (0.5 - t) * 2
      r = Math.round(220 * (1 - s)); g = Math.round(220 * (1 - s)); b = 220
    }
    const p = i * 4
    imageData.data[p] = r; imageData.data[p + 1] = g; imageData.data[p + 2] = b; imageData.data[p + 3] = 255
  }
  ctx.putImageData(imageData, 0, 0)
}

async function loadModel(type: string) {
  selectedType.value = type
  loading.value = true
  network.value = null
  try {
    const response = await fetch(`/api/network/${type}`)
    if (!response.ok) throw new Error('Modell konnte nicht geladen werden')
    network.value = await response.json() as NetworkData
    await nextTick()
    if (network.value?.layers) {
      for (let i = 0; i < network.value.layers.length; i++) {
        const canvas = canvasRefs[i]
        const layer = network.value.layers[i]
        if (canvas && layer) renderHeatmap(canvas, layer)
      }
    }
  } catch {
    network.value = null
  } finally {
    loading.value = false
  }
}

onMounted(() => loadModel('MUCK'))
</script>

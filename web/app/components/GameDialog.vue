<template>
  <dialog ref="dialog" class="game-dialog" :aria-labelledby="titleId" @close="$emit('update:open', false)" @click="onBackdrop">
    <div class="game-dialog-frame">
      <header class="game-dialog-header">
        <h2 :id="titleId">{{ title }}</h2>
        <button type="button" class="btn btn-secondary" aria-label="Schließen" @click="dialog?.close()">Schließen</button>
      </header>
      <div class="game-dialog-body"><slot /></div>
    </div>
  </dialog>
</template>

<script setup lang="ts">
const props = defineProps<{ open: boolean; title: string }>()
defineEmits<{ 'update:open': [value: boolean] }>()
const dialog = ref<HTMLDialogElement | null>(null)
const titleId = useId()
async function syncOpen() {
  await nextTick()
  if (props.open && !dialog.value?.open) dialog.value?.showModal()
  else if (!props.open && dialog.value?.open) dialog.value.close()
}
watch(() => props.open, syncOpen)
onMounted(syncOpen)
onBeforeUnmount(() => dialog.value?.close())
function onBackdrop(event: MouseEvent) {
  if (event.target === dialog.value) dialog.value?.close()
}
</script>

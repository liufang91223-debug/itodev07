<script setup lang="ts">
import { ref, watch, useId } from "vue";
import { X } from "lucide-vue-next";
const props = defineProps<{
  open: boolean;
  title: string;
  busy?: boolean;
  wide?: boolean;
}>();
const emit = defineEmits<{ close: [] }>();
const dialog = ref<HTMLDialogElement>();
const titleId = useId();
watch(
  [() => props.open, dialog],
  () => {
    if (!dialog.value) return;
    if (props.open && !dialog.value.open) dialog.value.showModal();
    else if (!props.open && dialog.value.open) dialog.value.close();
  },
  { flush: "post" },
);
function close() {
  if (!props.busy) emit("close");
}
</script>
<template>
  <dialog
    ref="dialog"
    class="modal"
    :class="{ wide }"
    :aria-labelledby="titleId"
    @cancel.prevent="close"
  >
    <header>
      <h2 :id="titleId">{{ title }}</h2>
      <button
        type="button"
        class="icon-button"
        aria-label="关闭弹窗"
        :disabled="busy"
        @click="close"
      >
        <X :size="20" />
      </button>
    </header>
    <div class="modal-body"><slot /></div>
  </dialog>
</template>

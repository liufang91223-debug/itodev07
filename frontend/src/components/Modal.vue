<script setup lang="ts">
import { computed, ref, watch, useId } from "vue";
import { X } from "lucide-vue-next";
import { useSession } from "../stores/session";
const props = defineProps<{
  open: boolean;
  title: string;
  busy?: boolean;
  wide?: boolean;
  draggable?: boolean;
}>();
const emit = defineEmits<{ close: [] }>();
const session = useSession();
const canDrag = computed(() => props.draggable || session.actor === "client");
const dialog = ref<HTMLDialogElement>();
const titleId = useId();
const formId = useId();
watch(
  [() => props.open, dialog],
  () => {
    if (!dialog.value) return;
    if (props.open && !dialog.value.open) dialog.value.showModal();
    else if (!props.open && dialog.value.open) {
      dialog.value.close();
      dialog.value.removeAttribute("style");
      endDrag();
    }
  },
  { flush: "post" },
);
const drag = ref<{ x: number; y: number; left: number; top: number } | null>(null);
function startDrag(event: PointerEvent) {
  if (!canDrag.value || event.button !== 0 || (event.target as HTMLElement).closest('button, a, input, select, textarea, label')) return;
  const rect = dialog.value?.getBoundingClientRect();
  if (!rect) return;
  drag.value = { x: event.clientX, y: event.clientY, left: rect.left, top: rect.top };
  (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
  event.preventDefault();
}
function moveDrag(event: PointerEvent) {
  if (!drag.value || !dialog.value) return;
  const rect = dialog.value.getBoundingClientRect();
  const left = Math.max(0, Math.min(window.innerWidth - rect.width, drag.value.left + event.clientX - drag.value.x));
  const top = Math.max(0, Math.min(window.innerHeight - rect.height, drag.value.top + event.clientY - drag.value.y));
  Object.assign(dialog.value.style, { position: 'fixed', margin: '0', inset: 'auto', left: `${left}px`, top: `${top}px` });
}
function endDrag() { drag.value = null; }
function close() {
  if (!props.busy) emit("close");
}
</script>
<template>
  <dialog
    ref="dialog"
    class="modal"
    :class="{ wide, 'modal-draggable': canDrag, 'is-dragging': drag }"
    :aria-labelledby="titleId"
    @cancel.prevent="close"
  >
    <header @pointerdown="startDrag" @pointermove="moveDrag" @pointerup="endDrag" @pointercancel="endDrag" @lostpointercapture="endDrag">
      <h2 :id="titleId">{{ title }}</h2>
      <div v-if="$slots.actions" class="modal-actions">
        <slot name="actions" :form-id="formId" />
      </div>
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
    <div class="modal-body"><slot :form-id="formId" /></div>
  </dialog>
</template>

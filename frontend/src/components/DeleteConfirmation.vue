<script setup lang="ts">
import Modal from "./Modal.vue";
defineProps<{
  open: boolean;
  message: string;
  busy?: boolean;
  error?: string;
}>();
defineEmits<{ close: []; confirm: [] }>();
</script>
<template>
  <Modal warning :open="open" title="确认删除" :busy="busy" @close="$emit('close')">
    <template #footer>
      <div class="form-actions">
        <button
          type="button"
          class="button modal-dismiss"
          autofocus
          :disabled="busy"
          @click="$emit('close')"
        >
          取消
        </button>
        <button
          type="button"
          class="button danger"
          :disabled="busy"
          @click="$emit('confirm')"
        >
          {{ busy ? "正在删除…" : "确认删除" }}
        </button>
      </div>
    </template>
    <template #default>
      <p class="confirmation-text">{{ message }}</p>
      <p class="muted">请仔细核对，确认后才会执行删除。</p>
      <div v-if="error" class="alert error" role="alert">{{ error }}</div>
    </template>
  </Modal>
</template>

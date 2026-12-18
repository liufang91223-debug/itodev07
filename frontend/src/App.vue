<script setup lang="ts">
import Modal from "./components/Modal.vue";
import { finishWarningConfirmation, warningConfirmation } from "./components/warningConfirmation";
</script>

<template>
  <RouterView />
  <Modal warning :open="!!warningConfirmation" title="未保存的修改" @close="finishWarningConfirmation(false)">
    <p>{{ warningConfirmation?.message }}</p>
    <template #footer>
      <button type="button" class="button modal-dismiss" autofocus @click="finishWarningConfirmation(false)">取消</button>
      <button type="button" class="button warning-confirm" @click="finishWarningConfirmation(true)">放弃修改</button>
    </template>
  </Modal>
</template>

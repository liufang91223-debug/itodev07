<script setup lang="ts">
import { computed, ref } from "vue";
import type { Row } from "../api/http";
import Modal from "./Modal.vue";
import CarrierQueryTasks from "./CarrierQueryTasks.vue";
const props = defineProps<{ cards: Row[]; canSync: boolean }>();
const emit = defineEmits<{ close: []; changed: [] }>();
const groups = computed(() => {
  const result = new Map<number, { account: Row; cards: Row[] }>();
  for (const card of props.cards) {
    const id = Number(card.carrier_account_id);
    if (!result.has(id))
      result.set(id, {
        account: {
          id,
          name: card.carrier_account_name || card.account_name || `账户 ${id}`,
          auth_method: card.auth_method,
        },
        cards: [],
      });
    result.get(id)!.cards.push(card);
  }
  return [...result.values()];
});
const selected = ref<number | null>(groups.value.length === 1 ? 0 : null);
function closeTask() {
  if (groups.value.length === 1) emit("close");
  else selected.value = null;
}
</script>
<template>
  <CarrierQueryTasks
    v-if="selected !== null && groups[selected]"
    :account="groups[selected]!.account"
    :cards="groups[selected]!.cards"
    @close="closeTask"
    @changed="emit('changed')"
  />
  <Modal v-else open title="手动获取供应商信息" @close="emit('close')">
    <p>
      已选择 {{ cards.length }} 张卡，分属
      {{ groups.length }} 个账户。请分别提交后台任务；关闭页面后任务继续执行。
    </p>
    <p v-for="(group, index) in groups" :key="group.account.id">
      <button class="button" @click="selected = index">
        {{ group.account.name }} · {{ group.cards.length }} 张 · 创建或查看任务
      </button>
    </p>
  </Modal>
</template>

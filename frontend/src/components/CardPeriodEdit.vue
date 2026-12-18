<script setup lang="ts">
import { computed, ref } from "vue";
import Modal from "./Modal.vue";
import { request } from "../api/http";

const props = defineProps<{ iccids: string[]; disabled?: boolean }>();
const emit = defineEmits<{ changed: [message: string] }>();
const targets = ref<string[]>([]);
const opening = ref("");
const ending = ref("");
const busy = ref(false);
const error = ref("");
const count = computed(() => new Set(props.iccids.filter(Boolean)).size);

function open() {
  targets.value = [...new Set(props.iccids.filter(Boolean))];
  opening.value = "";
  ending.value = "";
  error.value = "";
}

async function save() {
  busy.value = true;
  error.value = "";
  try {
    const { data } = await request("/cards/service-period", {
      method: "PUT",
      body: JSON.stringify({
        iccids: targets.value,
        ...(opening.value ? { opening: opening.value } : {}),
        ...(ending.value ? { ending: ending.value } : {}),
      }),
    });
    targets.value = [];
    const warnings = data.warnings as string[];
    emit("changed", `已更新 ${data.updated} 张卡${warnings?.length ? `。日期提示 ${warnings[0]}${warnings.length > 1 ? `，共 ${warnings.length} 张` : ""}` : ""}`);
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>

<template>
  <button type="button" class="button" :disabled="disabled || !count || count > 500" @click="open">
    批量修改卡片时间
  </button>
  <Modal configuration v-if="targets.length" :open="true" title="批量修改卡片时间" :busy="busy" @close="targets = []">
    <template #actions="{ formId }">
      <button :form="formId" type="submit" class="button primary" :disabled="busy || (!opening && !ending)">
        保存 {{ targets.length }} 张卡
      </button>
    </template>
    <template #notice>
      <div>以北京时间填写。只填开通时间时，系统按套餐与激活规则更新周期，已人工设定的预付费结束时间保留。</div>
      <div>后付费周期结束时间为当月最后一天 23:59:59。</div>
    </template>
    <template #default="{ formId }">
      <form :id="formId" class="form-grid" @submit.prevent="save">
        <label>客户开通时间<input v-model="opening" type="datetime-local" step="1" :disabled="busy" /></label>
        <label>客户周期结束时间<input v-model="ending" type="datetime-local" step="1" :disabled="busy" /></label>
      </form>
      <div v-if="error" class="alert error" role="alert">{{ error }}</div>
    </template>
  </Modal>
</template>

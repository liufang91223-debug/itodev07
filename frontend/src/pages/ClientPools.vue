<script setup lang="ts">
import { ref } from "vue";
import DataPage from "./DataPage.vue";
import Modal from "../components/Modal.vue";
import { request, date, type Row } from "../api/http";
import StatusBadge from "../components/StatusBadge.vue";
import UsageProgress from "../components/UsageProgress.vue";
import { cardTotalMb } from "../trafficUsage";
import { labels } from "../resources";
const cardStatus: Record<string, string> = { active: "已激活", pending: "待激活", pre_cancelled: "预销户" };

const pool = ref<Row | null>(null), rows = ref<Row[]>([]), filters = ref<Record<string, string>>({}),
  applied = ref<Record<string, string>>({}), page = ref(1), total = ref(0), busy = ref(false), error = ref("");
let version = 0;
async function load() {
  const id = pool.value?.id;
  if (!id) return;
  const current = ++version;
  busy.value = true; error.value = "";
  try {
    const params = new URLSearchParams({ page: String(page.value), size: "20" });
    for (const [key, value] of Object.entries(applied.value)) if (value) params.set(key, value);
    const result = await request(`/agent-pools/${id}/cards?${params}`);
    if (current === version) { rows.value = result.items; total.value = result.total; }
  } catch (e) {
    if (current === version) { rows.value = []; total.value = 0; error.value = (e as Error).message; }
  } finally { if (current === version) busy.value = false; }
}
function open(row: Row) {
  pool.value = row; rows.value = []; total.value = 0; page.value = 1;
  filters.value = {}; applied.value = {}; void load();
}
function close() { version++; pool.value = null; busy.value = false; }
function search() { applied.value = { ...filters.value }; page.value = 1; void load(); }
</script>

<template>
  <p class="field-hint">池容量和用量取自当月已有统计快照；无快照时显示为空，统计时间反映数据更新时间。</p>
  <DataPage>
    <template #row-actions="{ row }">
      <button class="text-button primary" @click="open(row)">查看池内卡</button>
    </template>
  </DataPage>
  <Modal v-if="pool" :open="true" wide :title="`${pool.pool_name} · 池内卡`" @close="close">
    <form class="list-filters" @submit.prevent="search">
      <label v-for="field in ['iccid', 'msisdn', 'imsi']" :key="field" class="field">{{ (field === 'msisdn' ? '手机号码' : field.toUpperCase()) }}<input v-model="filters[field]" :aria-label="(field === 'msisdn' ? '手机号码' : field.toUpperCase())" /></label>
      <button class="button primary" :disabled="busy">查询</button>
    </form>
    <div v-if="error" class="alert error" role="alert">{{ error }}</div>
    <div class="list-table table-scroll">
      <ColumnTable list-key="ClientPools-1" class="data-table"><thead><tr><th class="field-basic">ICCID</th><th class="field-basic">手机号码</th><th class="field-basic">IMSI</th><th class="field-state">SIM卡状态</th><th class="field-business">本月已用流量</th><th class="field-state">激活时间</th><th class="field-state">套餐到期时间</th></tr></thead>
        <tbody><tr v-for="row in rows" :key="row.id"><td>{{ row.iccid }}</td><td>{{ row.msisdn || '—' }}</td><td>{{ row.imsi || '—' }}</td><td><StatusBadge :value="row.status" :label="cardStatus[String(row.status)] || labels[String(row.status)] || row.status" /></td><td><UsageProgress :used="row.customer_used_mb" :total="cardTotalMb(row)" /></td><td>{{ date(row.customer_activate_time) }}</td><td>{{ date(row.expire_time) }}</td></tr></tbody>
      </ColumnTable>
    </div>
    <p v-if="!busy && !rows.length">暂无池内卡</p>
    <div class="modal-footer"><span>共 {{ total }} 张，第 {{ page }} 页</span><button class="button" :disabled="busy || page <= 1" @click="page--; load()">上一页</button><button class="button" :disabled="busy || page * 20 >= total" @click="page++; load()">下一页</button></div>
  </Modal>
</template>

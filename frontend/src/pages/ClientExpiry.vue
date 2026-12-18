<script setup lang="ts">
import { keepListState } from "../layouts/workspacePages";
import { onMounted, ref } from "vue";
import { date, download, request, type Row } from "../api/http";

const levels = ref<number[]>([0, 0, 0]), groups = ref<Row[]>([]), rows = ref<Row[]>([]);
const level = ref(""), page = ref(1), total = ref(0), busy = ref(false), error = ref("");
const loaded = ref(false);
let version = 0;
async function load() {
  const current = ++version; busy.value = true; error.value = "";
  try {
    const params = new URLSearchParams({ page: String(page.value), size: "20" });
    if (level.value) params.set("remaining_months", level.value);
    const [summary, list] = await Promise.all([request("/expiry-management/summary"), request(`/expiry-management?${params}`)]);
    if (current !== version) return;
    levels.value = summary.data.levels; groups.value = summary.data.groups;
    rows.value = list.items; total.value = list.total; loaded.value = true;
  } catch (e) {
    if (current === version) { rows.value = []; groups.value = []; levels.value = [0, 0, 0]; total.value = 0; error.value = (e as Error).message; }
  } finally { if (current === version) busy.value = false; }
}
function selectLevel(value: string) { level.value = value; page.value = 1; void load(); }
async function exportCards() {
  try { await download(`/expiry-management/export${level.value ? `?remaining_months=${level.value}` : ''}`, "到期卡片.xlsx"); }
  catch (e) { error.value = (e as Error).message; }
}
keepListState({ level, levels, groups, rows, page, total, loaded, error });
onMounted(() => { if (!loaded.value) void load(); });
</script>

<template>
  <section class="page-heading"><div><h1>到期管理</h1><p>按套餐到期自然月统计本单位已激活的预付费卡，后付费卡不参与提醒。</p></div></section>
  <div v-if="error" class="alert error" role="alert">{{ error }}</div>
  <div v-if="!error" class="list-filters">
    <button class="button" :class="{ primary: !level }" :disabled="busy" @click="selectLevel('')">全部（{{ levels.reduce((a, b) => a + b, 0) }}）</button>
    <button v-for="(count, index) in levels" :key="index" class="button" :class="{ primary: level === String(index + 1) }" :disabled="busy" @click="selectLevel(String(index + 1))">{{ ['本月到期', '剩余1个月', '剩余2个月'][index] }}（{{ count }}）</button>
  </div>
  <template v-if="!error"><details class="expiry-summary"><summary>套餐统计</summary>
  <div class="list-table table-scroll"><ColumnTable list-key="ClientExpiry-1" class="data-table"><thead><tr><th class="field-business">套餐名称</th><th class="field-state">到期档位</th><th class="field-basic">卡数</th></tr></thead><tbody>
    <tr v-for="(group, index) in groups.filter(g => !level || Number(g.remaining_months) === Number(level))" :key="index"><td>{{ group.base_product_name || '—' }}</td><td>{{ ['本月到期', '剩余1个月', '剩余2个月'][group.remaining_months - 1] }}</td><td>{{ group.count }}</td></tr>
  </tbody></ColumnTable></div></details>
  <div class="expiry-detail-heading"><h2>到期卡片明细</h2>
  <button class="button" :disabled="busy" @click="exportCards">导出明细</button></div>
  <div class="list-table table-scroll"><ColumnTable list-key="ClientExpiry-2" class="data-table"><thead><tr><th class="field-basic">ICCID</th><th class="field-basic">手机号码</th><th class="field-basic">IMSI</th><th class="field-business">套餐名称</th><th class="field-state">开通时间</th><th class="field-state">到期时间</th><th class="field-state">到期档位</th></tr></thead><tbody>
    <tr v-for="row in rows" :key="row.id"><td>{{ row.iccid }}</td><td>{{ row.msisdn || '—' }}</td><td>{{ row.imsi || '—' }}</td><td>{{ row.base_product_name || '—' }}</td><td>{{ date(row.customer_activate_time) }}</td><td>{{ date(row.expire_time) }}</td><td>{{ ['本月到期', '剩余1个月', '剩余2个月'][row.remaining_months - 1] }}</td></tr>
  </tbody></ColumnTable></div>
  <p v-if="!busy && !rows.length && !error">暂无到期卡片</p>
  <div class="modal-footer"><span>共 {{ total }} 张，第 {{ page }} 页</span><button class="button" :disabled="busy || page <= 1" @click="page--; load()">上一页</button><button class="button" :disabled="busy || page * 20 >= total" @click="page++; load()">下一页</button></div></template>
  <button v-if="error" class="button" @click="load">重试</button>
</template>
<style scoped>
.expiry-summary { margin: 4px 0; }
.expiry-summary summary { cursor: pointer; color: #087f73; font-weight: 600; }
.expiry-detail-heading { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin: 6px 0; }
.expiry-detail-heading h2 { margin: 0; font-size: 16px; }
.expiry-detail-heading .button { min-height: 28px; height: 28px; }
</style>

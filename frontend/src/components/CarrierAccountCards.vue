<script setup lang="ts">
import StatusBadge from "./StatusBadge.vue";
import { ref, watch, onBeforeUnmount, useId } from "vue";
import { request, download, date, type Row } from "../api/http";
import { useSession } from "../stores/session";
const props = defineProps<{ accountId: number }>();
const session = useSession();
const toolsId = `account-cards-${useId()}`;
const rows = ref<Row[]>([]),
  total = ref(0),
  page = ref(1),
  keyword = ref(""),
  status = ref(""),
  cardStatus = ref("");
const loading = ref(false),
  exporting = ref(false),
  error = ref("");
let version = 0;
const appliedQuery = ref("");
function query() {
  return new URLSearchParams({
    keyword: keyword.value,
    status: status.value,
    card_status: cardStatus.value,
  });
}
async function load() {
  const current = ++version;
  loading.value = true;
  error.value = "";
  try {
    const q = query();
    q.set("page", String(page.value));
    q.set("size", "20");
    const result = await request(
      `/carrier-accounts/${props.accountId}/sim-cards?${q}`,
    );
    if (current === version) {
      appliedQuery.value = q.toString();
      rows.value = result.items;
      total.value = result.total;
    }
  } catch (e) {
    if (current === version) error.value = (e as Error).message;
  } finally {
    if (current === version) loading.value = false;
  }
}
async function exportCards() {
  if (exporting.value) return;
  exporting.value = true;
  error.value = "";
  try {
    await download(
      `/carrier-accounts/${props.accountId}/sim-cards/export?${appliedQuery.value}`,
      `sim_cards_${props.accountId}.csv`,
    );
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    exporting.value = false;
  }
}
watch(
  () => props.accountId,
  () => {
    page.value = 1;
    rows.value = [];
    void load();
  },
  { immediate: true },
);
onBeforeUnmount(() => {
  version++;
});
const stateName = (value: string) =>
  ({
    inventory: "库存",
    active: "已激活",
    pending: "待激活",
    pre_cancelled: "预销户",
    paused: "停机",
    expired: "已过期",
    testable: "可测试",
    suspend_keep: "停机保号",
    cancelled: "已销户",
  })[value] ||
  value ||
  "—";
</script>
<template>
  <div v-if="error" class="alert error" role="alert">{{ error }}</div>
  <form
    class="cards-toolbar"
    @submit.prevent="
      page = 1;
      load();
    "
  >
    <label class="field"
      >查询号码<input
        v-model="keyword"
        maxlength="100"
        placeholder="ICCID / IMSI / 手机号码"
    /></label>
    <label class="field"
      >库存状态<select v-model="status">
        <option value="">全部</option>
        <option value="在库">库存</option>
        <option>已分配</option>
      </select></label
    >
    <label class="field"
      >卡片业务状态<select v-model="cardStatus">
        <option value="">全部</option>
        <option value="inventory">库存</option>
        <option value="库存">库存（旧数据）</option>
        <option value="active">已激活</option>
        <option value="pending">待激活</option>
        <option value="pre_cancelled">预销卡</option>
      </select></label
    >
    <button class="button" :disabled="loading">查询卡片</button>
    <button
      v-if="session.can('carrier-accounts', 'export')"
      class="button"
      type="button"
      :disabled="loading || exporting"
      @click="exportCards"
    >
      {{ exporting ? "导出中…" : "导出账户卡片" }}
    </button>
    <div :id="toolsId" class="cards-tools"></div>
  </form>
  <p v-if="loading" role="status">正在加载卡片…</p>
  <div class="list-table table-scroll">
    <ColumnTable list-key="CarrierAccountCards-1" :tools-target="`#${toolsId}`">
      <thead>
        <tr>
          <th>ICCID</th>
          <th>IMSI</th>
          <th>手机号码</th>
          <th class="field-state">库存状态</th>
          <th class="field-state">卡片业务状态</th>
          <th class="field-state">运营商状态</th>
          <th class="field-business">运营商套餐</th>
          <th class="field-state">运营商激活时间</th>
          <th class="field-state">入库记录时间</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="r in rows" :key="r.id">
          <td>{{ r.iccid }}</td>
          <td>{{ r.imsi || "—" }}</td>
          <td>{{ r.msisdn || "—" }}</td>
          <td><StatusBadge :value="r.status" /></td>
          <td>
            <StatusBadge
              :value="r.card_status"
              :label="stateName(r.card_status)"
            />
          </td>
          <td><StatusBadge :value="r.carrier_status" /></td>
          <td>{{ r.carrier_product_name || "—" }}</td>
          <td>{{ date(r.activation_time) }}</td>
          <td>{{ date(r.created_at) }}</td>
        </tr>
      </tbody>
    </ColumnTable>
  </div>
  <p v-if="!loading && !rows.length">当前筛选下暂无账户卡片。</p>
  <div class="cards-pagination">
    <span>共 {{ total }} 张 · 第 {{ page }} 页</span
    ><button
      class="button"
      :disabled="loading || page <= 1"
      @click="
        page--;
        load();
      "
    >
      上一页</button
    ><button
      class="button"
      :disabled="loading || page * 20 >= total"
      @click="
        page++;
        load();
      "
    >
      下一页
    </button>
  </div>
</template>
<style scoped>
.cards-toolbar,
.cards-pagination {
  display: flex;
  align-items: flex-end;
  flex-wrap: wrap;
  gap: 8px;
  margin: 10px 0;
}
.cards-toolbar .field {
  min-width: 120px;
  flex: 0 1 auto;
}
.cards-tools {
  margin-left: auto;
}
.cards-tools :deep(.column-table-tools) {
  padding: 0;
}
.cards-pagination {
  justify-content: flex-end;
  align-items: center;
  margin-bottom: 0;
}
.cards-pagination > span {
  margin-right: auto;
  color: #61747a;
}

.table-scroll {
  overflow: auto;
}
th,
td {
  padding: 12px;
  text-align: left;
  white-space: nowrap;
  border-bottom: 1px solid var(--border);
}
</style>

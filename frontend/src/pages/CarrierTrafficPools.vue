<script setup lang="ts">
import { isStatusField } from "../status";
import StatusBadge from "../components/StatusBadge.vue";
import { computed, onBeforeUnmount, onMounted, ref } from "vue";
import { useRoute } from "vue-router";
import {
  ChevronLeft,
  ChevronRight,
  Download,
  RefreshCw,
  PackageOpen,
} from "lucide-vue-next";
import { request, download, date, type Row } from "../api/http";
import { useSession } from "../stores/session";
import { resources, labels } from "../resources";
import Modal from "../components/Modal.vue";

const session = useSession(),
  route = useRoute();
const module = "carrier-traffic-pools";
const columns = resources[module]!.columns;
const detailColumns = [
  ...columns,
  { key: "billing_rule", label: "计费规则" },
  { key: "created_at", label: "创建时间" },
  { key: "updated_at", label: "更新时间" },
];
const cardColumns = [
  { key: "iccid", label: "ICCID" },
  { key: "msisdn", label: "MSISDN" },
  { key: "status", label: "平台状态" },
  { key: "carrier_card_status", label: "运营商状态" },
  { key: "flow_total", label: "总流量(MB)" },
  { key: "flow_used", label: "运营商已用(MB)" },
  { key: "customer_flow_used", label: "客户已用(MB)" },
  { key: "activate_time", label: "激活时间" },
  { key: "updated_at", label: "更新时间" },
];
const accessible = computed(
  () => session.actor === "admin" && session.can(module),
);
const keyword = ref(""),
  status = ref(""),
  supplier = ref("");
const account = ref(
  typeof route.query.carrier_account_id === "string"
    ? route.query.carrier_account_id
    : "",
);
const suppliers = ref<Row[]>([]),
  accounts = ref<Row[]>([]);
const accountOptions = computed(() =>
  accounts.value.filter(
    (a) => !supplier.value || String(a.supplier_id) === supplier.value,
  ),
);
const rows = ref<Row[]>([]),
  total = ref(0),
  page = ref(1),
  size = ref(20);
const pages = computed(() => Math.max(1, Math.ceil(total.value / size.value)));
const busy = ref(false),
  exporting = ref(false),
  error = ref(""),
  optionError = ref("");
const applied = ref("");
let listVersion = 0,
  detailVersion = 0,
  cardVersion = 0;
onBeforeUnmount(() => {
  listVersion++;
  detailVersion++;
  cardVersion++;
});

function filters() {
  const q = new URLSearchParams();
  if (keyword.value.trim()) q.set("keyword", keyword.value.trim());
  if (status.value) q.set("status", status.value);
  if (supplier.value) q.set("supplier_id", supplier.value);
  if (account.value) q.set("carrier_account_id", account.value);
  return q;
}
async function loadOptions() {
  optionError.value = "";
  try {
    const result = await request(`/${module}/filter-options`);
    suppliers.value = result.data.suppliers;
    accounts.value = result.data.accounts;
  } catch (e) {
    optionError.value = (e as Error).message;
  }
}
async function load() {
  if (!accessible.value) return;
  const version = ++listVersion;
  busy.value = true;
  error.value = "";
  const q = filters();
  const selection = q.toString();
  q.set("page", String(page.value));
  q.set("size", String(size.value));
  try {
    const result = await request(`/${module}?${q}`);
    if (version !== listVersion) return;
    rows.value = result.items;
    total.value = result.total;
    applied.value = selection;
    if (page.value > pages.value) {
      page.value = pages.value;
      await load();
    }
  } catch (e) {
    if (version !== listVersion) return;
    rows.value = [];
    total.value = 0;
    error.value = (e as Error).message;
  } finally {
    if (version === listVersion) busy.value = false;
  }
}
function search() {
  page.value = 1;
  void load();
}
function changePage(delta: number) {
  page.value += delta;
  void load();
}
function changeSupplier() {
  account.value = "";
  search();
}
function reset() {
  keyword.value = "";
  status.value = "";
  supplier.value = "";
  account.value = "";
  search();
}
async function exportRows() {
  exporting.value = true;
  error.value = "";
  try {
    await download(`/${module}/export?${applied.value}`, "运营商流量池.csv");
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    exporting.value = false;
  }
}
function display(row: Row, key: string) {
  const value = row[key];
  if (value == null || value === "") {
    if (key === "supplier_name") return `供应商 #${row.supplier_id}`;
    if (key === "carrier_account_name")
      return `运营商账户 #${row.carrier_account_id}`;
    return "—";
  }
  if (["created_at", "updated_at", "activate_time"].includes(key))
    return date(value);
  if (key.startsWith("oversell_ratio")) return `${Number(value)} 倍`;
  if (key === "monthly_limit") return Number(value) === 1 ? "是" : "否";
  if (
    [
      "capacity",
      "operator_usage",
      "customer_usage",
      "flow_total",
      "flow_used",
      "customer_flow_used",
    ].includes(key)
  )
    return Number(value).toLocaleString("zh-CN", { maximumFractionDigits: 2 });
  return labels[String(value)] || String(value);
}

const detail = ref<Row | null>(null),
  detailLoading = ref(false),
  detailError = ref("");
const detailOpen = ref(false),
  selectedId = ref<number | null>(null);
const cards = ref<Row[]>([]),
  cardTotal = ref(0),
  cardPage = ref(1),
  cardSize = ref(20);
const cardPages = computed(() =>
  Math.max(1, Math.ceil(cardTotal.value / cardSize.value)),
);
const cardKeyword = ref(""),
  cardBusy = ref(false),
  cardError = ref("");
async function openDetail(row: Row) {
  const version = ++detailVersion;
  cardVersion++;
  detail.value = null;
  cards.value = [];
  cardTotal.value = 0;
  detailError.value = "";
  cardError.value = "";
  cardKeyword.value = "";
  cardPage.value = 1;
  selectedId.value = Number(row.id);
  detailOpen.value = true;
  detailLoading.value = true;
  const cardRequest = loadCards();
  try {
    const result = await request(`/${module}/${row.id}`);
    if (version === detailVersion) detail.value = result.data;
  } catch (e) {
    if (version === detailVersion) detailError.value = (e as Error).message;
  } finally {
    if (version === detailVersion) detailLoading.value = false;
  }
  await cardRequest;
}
function closeDetail() {
  detailVersion++;
  cardVersion++;
  detailOpen.value = false;
  selectedId.value = null;
}
async function loadCards() {
  if (selectedId.value == null) return;
  const version = ++cardVersion;
  cardBusy.value = true;
  cardError.value = "";
  const q = new URLSearchParams({
    page: String(cardPage.value),
    size: String(cardSize.value),
  });
  if (cardKeyword.value.trim()) q.set("keyword", cardKeyword.value.trim());
  try {
    const result = await request(`/${module}/${selectedId.value}/cards?${q}`);
    if (version !== cardVersion) return;
    cards.value = result.items;
    cardTotal.value = result.total;
    if (cardPage.value > cardPages.value) {
      cardPage.value = cardPages.value;
      await loadCards();
    }
  } catch (e) {
    if (version !== cardVersion) return;
    cards.value = [];
    cardTotal.value = 0;
    cardError.value = (e as Error).message;
  } finally {
    if (version === cardVersion) cardBusy.value = false;
  }
}
function searchCards() {
  cardPage.value = 1;
  void loadCards();
}
function changeCardPage(delta: number) {
  cardPage.value += delta;
  void loadCards();
}
onMounted(() => {
  if (accessible.value) {
    void loadOptions();
    void load();
  }
});
</script>

<template>
  <section class="data-page pool-page">
    <div class="page-heading">
      <div>
        <span class="eyebrow">基础资料</span>
        <h1>运营商流量池<span class="heading-dot">.</span></h1>
        <p>查看运营商流量池、所属账户与池内卡片。</p>
      </div>
      <button
        v-if="accessible && session.can(module, 'export')"
        class="button"
        :disabled="exporting || busy || !!error"
        @click="exportRows"
      >
        <Download :size="16" />{{ exporting ? "正在导出…" : "导出数据" }}
      </button>
    </div>
    <div v-if="!accessible" class="panel empty-state">
      <PackageOpen :size="36" /><strong>当前账号没有此页面的访问权限</strong
      ><span>如需访问，请联系管理员调整角色权限。</span>
    </div>
    <template v-else>
      <p class="pool-note">
        流量统计来自本地已同步的池内卡片记录，不包含已删除卡片；刷新仅重新读取本地数据。
      </p>
      <div v-if="error" class="alert error" role="alert">{{ error }}</div>
      <div v-if="optionError" class="alert error" role="alert">
        筛选选项加载失败：{{ optionError
        }}<button class="text-button" @click="loadOptions">重试</button>
      </div>
      <section class="panel data-panel">
        <form class="pool-filters" @submit.prevent="search">
          <fieldset :disabled="busy">
            <label class="field"
              >名称或编号<input
                v-model="keyword"
                aria-label="搜索流量池"
                placeholder="流量池名称 / 编号"
                maxlength="200"
            /></label>
            <label class="field"
              >供应商<select v-model="supplier" @change="changeSupplier">
                <option value="">全部供应商</option>
                <option
                  v-for="s in suppliers"
                  :key="s.id"
                  :value="String(s.id)"
                >
                  {{ s.name }}
                </option>
              </select></label
            >
            <label class="field"
              >运营商账户<select v-model="account" @change="search">
                <option value="">全部账户</option>
                <option
                  v-for="a in accountOptions"
                  :key="a.id"
                  :value="String(a.id)"
                >
                  {{ a.name }}
                </option>
              </select></label
            >
            <label class="field"
              >状态<select v-model="status" @change="search">
                <option value="">全部状态</option>
                <option>正常</option>
                <option>已用尽</option>
                <option>已停用</option>
              </select></label
            >
            <div class="pool-buttons">
              <button class="button" type="submit">查询</button
              ><button class="button" type="button" @click="reset">重置</button
              ><button
                class="icon-button"
                type="button"
                aria-label="刷新列表"
                @click="load"
              >
                <RefreshCw :size="17" :class="{ spinning: busy }" />
              </button>
            </div>
          </fieldset>
        </form>
        <div v-if="busy && !rows.length" class="empty-state" role="status">
          正在读取流量池…
        </div>
        <div v-else-if="!rows.length" class="empty-state">
          <PackageOpen :size="36" /><strong>{{
            error ? "流量池加载失败，请重试" : "暂无匹配的流量池"
          }}</strong
          ><span v-if="!error">可调整筛选条件后查询。</span>
        </div>
        <div v-else class="table-wrap" :class="{ 'is-loading': busy }">
          <table aria-label="运营商流量池列表">
            <thead>
              <tr>
                <th v-for="c in columns" :key="c.key">{{ c.label }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in rows" :key="row.id">
                <td v-for="c in columns" :key="c.key">
                  <button
                    v-if="c.key === 'name'"
                    class="record-link cell-text"
                    aria-haspopup="dialog"
                    @click="openDetail(row)"
                  >
                    {{ row.name }}
                  </button>
                  <StatusBadge
                    v-else-if="isStatusField(c.key)"
                    :value="row[c.key]"
                    :label="display(row, c.key)"
                  />
                  <span v-else class="cell-text">{{
                    display(row, c.key)
                  }}</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="pagination">
          <span>共 {{ total.toLocaleString() }} 条记录</span>
          <div>
            <select
              v-model.number="size"
              aria-label="每页条数"
              :disabled="busy"
              @change="search"
            >
              <option :value="20">20 条 / 页</option>
              <option :value="50">50 条 / 页</option>
              <option :value="100">100 条 / 页</option>
            </select>
            <button
              class="icon-button"
              aria-label="上一页"
              :disabled="busy || page <= 1"
              @click="changePage(-1)"
            >
              <ChevronLeft :size="17" /></button
            ><span class="page-number">{{ page }} / {{ pages }}</span
            ><button
              class="icon-button"
              aria-label="下一页"
              :disabled="busy || page >= pages"
              @click="changePage(1)"
            >
              <ChevronRight :size="17" />
            </button>
          </div>
        </div>
      </section>
    </template>
    <Modal
      :open="detailOpen"
      title="运营商流量池详情"
      wide
      @close="closeDetail"
    >
      <p v-if="detailLoading" role="status">正在读取详情…</p>
      <div v-if="detailError" class="alert error" role="alert">
        {{ detailError
        }}<button class="text-button" @click="openDetail({ id: selectedId })">
          重试详情
        </button>
      </div>
      <dl v-if="detail" class="detail-grid">
        <div v-for="c in detailColumns" :key="c.key">
          <dt>{{ c.label }}</dt>
          <dd>
            <StatusBadge
              v-if="isStatusField(c.key)"
              :value="detail[c.key]"
              :label="display(detail, c.key)"
            /><template v-else>{{ display(detail, c.key) }}</template>
          </dd>
        </div>
      </dl>
      <p class="pool-note">
        已用流量按本地池内卡片汇总，客户流量未单独记录时沿用运营商已用流量。
      </p>
      <section aria-label="池内卡片">
        <h3>池内卡片</h3>
        <form class="search-bar pool-card-search" @submit.prevent="searchCards">
          <input
            v-model="cardKeyword"
            aria-label="搜索池内卡片"
            placeholder="ICCID / MSISDN"
            maxlength="200"
            :disabled="cardBusy"
          />
          <button class="button" :disabled="cardBusy">查询卡片</button>
          <button
            class="icon-button"
            type="button"
            aria-label="刷新池内卡片"
            :disabled="cardBusy"
            @click="loadCards"
          >
            <RefreshCw :size="17" />
          </button>
        </form>
        <div v-if="cardError" class="alert error" role="alert">
          {{ cardError }}
        </div>
        <p v-if="cardBusy && !cards.length" role="status">正在读取池内卡片…</p>
        <p v-else-if="!cards.length">
          {{ cardError ? "卡片加载失败，请重试。" : "暂无匹配的池内卡片。" }}
        </p>
        <div v-else class="table-wrap" :class="{ 'is-loading': cardBusy }">
          <table aria-label="池内卡片列表">
            <thead>
              <tr>
                <th v-for="c in cardColumns" :key="c.key">{{ c.label }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="card in cards" :key="card.id">
                <td v-for="c in cardColumns" :key="c.key">
                  <StatusBadge
                    v-if="isStatusField(c.key)"
                    :value="card[c.key]"
                    :label="display(card, c.key)"
                  /><template v-else>{{ display(card, c.key) }}</template>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="pagination">
          <span>共 {{ cardTotal.toLocaleString() }} 张卡片</span>
          <div>
            <select
              v-model.number="cardSize"
              aria-label="池内卡片每页条数"
              :disabled="cardBusy"
              @change="searchCards"
            >
              <option :value="20">20 条 / 页</option>
              <option :value="50">50 条 / 页</option>
              <option :value="100">100 条 / 页</option>
            </select>
            <button
              class="icon-button"
              aria-label="卡片上一页"
              :disabled="cardBusy || cardPage <= 1"
              @click="changeCardPage(-1)"
            >
              <ChevronLeft :size="17" /></button
            ><span class="page-number">{{ cardPage }} / {{ cardPages }}</span
            ><button
              class="icon-button"
              aria-label="卡片下一页"
              :disabled="cardBusy || cardPage >= cardPages"
              @click="changeCardPage(1)"
            >
              <ChevronRight :size="17" />
            </button>
          </div>
        </div>
      </section>
    </Modal>
  </section>
</template>

<style scoped>
.pool-note {
  color: var(--text-muted, #64748b);
  line-height: 1.8;
  margin: 0 0 18px;
}
.pool-filters {
  padding: 20px 22px;
}
.pool-filters fieldset {
  display: flex;
  flex-wrap: wrap;
  align-items: end;
  gap: 14px;
  margin: 0;
  padding: 0;
  border: 0;
  min-width: 0;
}
.pool-filters .field {
  flex: 1 1 160px;
  min-width: 0;
}
.pool-buttons {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-bottom: 2px;
}
.pool-card-search {
  margin: 16px 0;
}
.pool-card-search input {
  min-width: 0;
  flex: 1;
}
@media (max-width: 600px) {
  .pool-filters {
    padding: 16px;
  }
  .pool-filters .field {
    flex-basis: 100%;
  }
  .pool-card-search {
    flex-wrap: wrap;
  }
  .pagination {
    flex-wrap: wrap;
  }
}
</style>

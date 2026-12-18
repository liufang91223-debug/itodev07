<script setup lang="ts">
import { keepListState } from "../layouts/workspacePages";
import { saveListCsv } from "../listExport";
import { isStatusField } from "../status";
import { columnGroup } from "../columnColors";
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
import CarrierPoolSyncDialog from "../components/CarrierPoolSyncDialog.vue";

const session = useSession(),
  route = useRoute();
const module = "carrier-traffic-pools";
const syncOpen = ref(false);
const columns = resources[module]!.columns;
const detailColumns = [
  ...columns,
  { key: "remote_attempted_at", label: "最近同步尝试时间" },
  { key: "remote_sync_error", label: "读数说明" },
  { key: "remote_protocol", label: "同步协议" },
  { key: "remote_pool_type", label: "上游流量池类型" },
  { key: "card_count", label: "本地关联卡数" },
  { key: "monthly_record_count", label: "本月用量已采集卡数" },
  { key: "usage_month", label: "用量月份" },
  { key: "operator_usage", label: "本地卡片运营商用量汇总" },
  { key: "customer_usage", label: "本地卡片客户用量汇总" },
  { key: "billing_mode", label: "计费模式" },
  { key: "monthly_limit", label: "本月限额" },
  { key: "billing_rule", label: "计费规则" },
  { key: "remote_external_category", label: "最近同步外部分类" },
  { key: "created_at", label: "创建时间" },
  { key: "updated_at", label: "更新时间" },
];
const cardColumns = [
  { key: "iccid", label: "ICCID" },
  { key: "msisdn", label: "手机号码" },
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
const loaded = ref(false);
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
    loaded.value = true;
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
    const result = await request<Row[]>(
      `/${module}/export-data?${applied.value}`,
    );
    saveListCsv("运营商流量池.csv", result.data, columns, (row, column) =>
      display(row, column.key),
    );
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    exporting.value = false;
  }
}
function display(row: Row, key: string) {
  if (key === "capacity" && Number(row.remote_unlimited) === 1) return "无限制";
  if (key === "remaining_mb" && Number(row.remote_unlimited) === 1)
    return "无限制";
  const value = row[key];
  if (value == null || value === "") {
    if (key === "supplier_name") return `供应商 #${row.supplier_id}`;
    if (key === "carrier_account_name")
      return `运营商账户 #${row.carrier_account_id}`;
    return key === "tariff_display"
      ? "未维护"
      : key === "monthly_usage"
        ? "未采集"
        : "—";
  }
  if (
    [
      "created_at",
      "updated_at",
      "activate_time",
      "remote_synced_at",
      "remote_attempted_at",
    ].includes(key)
  )
    return date(value);
  if (key.startsWith("oversell_ratio")) return `${Number(value)} 倍`;
  if (["usage_rate", "month_progress"].includes(key))
    return `${Number(value).toLocaleString("zh-CN", { maximumFractionDigits: 1 })}%`;
  if (
    ["capacity", "remote_usage_mb", "remaining_mb", "monthly_usage"].includes(
      key,
    )
  ) {
    const mb = Number(value);
    const factor = mb >= 1048576 ? 1048576 : mb >= 1024 ? 1024 : 1;
    const unit = factor === 1048576 ? "TB" : factor === 1024 ? "GB" : "MB";
    const partial =
      key === "monthly_usage" &&
      row.monthly_usage_source !== "carrier" &&
      Number(row.monthly_record_count) <
        Number(row.member_count ?? row.card_count);
    return `${partial ? "≥ " : ""}${(mb / factor).toLocaleString("zh-CN", { maximumFractionDigits: 2 })} ${unit}`;
  }
  if (key === "monthly_limit") return Number(value) === 1 ? "是" : "否";
  if (
    [
      "capacity",
      "operator_usage",
      "customer_usage",
      "flow_total",
      "flow_used",
      "customer_flow_used",
      "remote_usage_mb",
    ].includes(key)
  )
    return Number(value).toLocaleString("zh-CN", { maximumFractionDigits: 2 });
  return labels[String(value)] || String(value);
}
function sourceTitle(row: Row, key: string) {
  if (key === "member_count")
    return row.member_count_source === "carrier"
      ? "上游接口返回的成员卡数"
      : "上游未返回卡数，显示本地关联卡数";
  if (key === "remote_synced_at")
    return row.remote_sync_error || "最近完成读数同步时间";
  if (key === "monthly_usage" && row.monthly_usage_source === "carrier")
    return "运营商接口返回的本月累计用量；空值表示未提供，部分失败时可能保留历史读数，详见同步说明";
  if (key === "monthly_usage")
    return `${row.usage_month || "本月"}本地关联卡片月用量采集汇总；已采集 ${row.monthly_record_count || 0} 张，本地关联 ${row.card_count || 0} 张，上游成员 ${row.remote_card_count ?? "未返回"} 张。未全量采集时仅为已知下限，不代表完整上游月用量。`;
  if (key === "tariff_display")
    return row.tariff_name
      ? `手工维护：${row.tariff_name}`
      : row.remote_tariff_name
        ? `运营商返回：${row.remote_tariff_name}`
        : `关联运营商产品：${row.tariff_display || "暂无；可编辑维护资费名称"}`;
  if (key === "month_progress")
    return "按北京时间当月已到天数 / 当月总天数计算";
  return display(row, key);
}
function barWidth(value: unknown) {
  return `${Math.max(0, Math.min(100, Number(value) || 0))}%`;
}
const editRow = ref<Row | null>(null),
  saving = ref(false),
  editError = ref("");
function openEdit(row: Row) {
  editError.value = "";
  editRow.value = {
    id: row.id,
    name: row.name,
    capacity: row.capacity,
    tariff_name: row.tariff_name || "",
    oversell_ratio_book: row.oversell_ratio_book ?? 1,
    oversell_ratio_pool: row.oversell_ratio_pool ?? 1,
    status: row.status,
  };
}
async function saveEdit() {
  if (!editRow.value || saving.value) return;
  saving.value = true;
  editError.value = "";
  try {
    const { id, name, ...body } = editRow.value;
    await request(`/${module}/${id}`, {
      method: "PUT",
      body: JSON.stringify(body),
    });
    editRow.value = null;
    await load();
  } catch (e) {
    editError.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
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
const adding = ref(false),
  selectedCards = ref<number[]>([]),
  confirming = ref(false),
  updatingCards = ref(false),
  membershipError = ref(""),
  membershipNotice = ref("");
const canEditCards = computed(() => session.can(module, "edit"));
const visibleCardIds = computed(() =>
  cards.value.map((card) => Number(card.id)),
);
const allCardsSelected = computed(
  () =>
    visibleCardIds.value.length > 0 &&
    visibleCardIds.value.every((id) => selectedCards.value.includes(id)),
);
const shownCardColumns = computed(() =>
  adding.value
    ? [
        cardColumns[0]!,
        cardColumns[1]!,
        { key: "imsi", label: "IMSI" },
        cardColumns[2]!,
      ]
    : cardColumns,
);
function selectPage(checked: boolean) {
  const ids = new Set(visibleCardIds.value);
  const selected = selectedCards.value.filter((id) => !ids.has(id));
  selectedCards.value = checked
    ? [...selected, ...ids].slice(0, 1000)
    : selected;
}
function showCardList(available: boolean) {
  adding.value = available;
  selectedCards.value = [];
  membershipError.value = "";
  membershipNotice.value = "";
  confirming.value = false;
  cardKeyword.value = "";
  cards.value = [];
  searchCards();
}
async function importMembership(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  if (!file || selectedId.value == null || updatingCards.value) return;

  updatingCards.value = true;
  membershipError.value = "";
  membershipNotice.value = "";
  try {
    const body = new FormData();
    body.append("file", file);
    const result = await request<{ card_ids: number[] }>(
      `/${module}/${selectedId.value}/membership-import?bind=${adding.value}`,
      { method: "POST", body },
    );
    const merged = [
      ...new Set([...selectedCards.value, ...result.data.card_ids]),
    ];
    if (merged.length > 1000)
      throw new Error("文件与已选卡片合计超过1000张，请分批操作");
    selectedCards.value = merged;
    membershipNotice.value = `已匹配 ${result.data.card_ids.length} 张卡片，请确认${adding.value ? "入池" : "出池"}。`;
    confirming.value = true;
  } catch (e) {
    membershipError.value = (e as Error).message;
  } finally {
    updatingCards.value = false;
  }
}
async function saveMembership() {
  if (
    selectedId.value == null ||
    !selectedCards.value.length ||
    updatingCards.value
  )
    return;
  const id = selectedId.value;
  const bind = adding.value;
  updatingCards.value = true;
  membershipError.value = "";
  try {
    const result = await request(
      `/${module}/${id}/${bind ? "bind-cards" : "unbind-cards"}`,
      {
        method: "POST",
        body: JSON.stringify({ card_ids: selectedCards.value }),
      },
    );
    await openDetail({ id });
    membershipNotice.value = `已${bind ? "入池" : "出池"} ${result.data.affected} 张卡片。`;
    await load();
  } catch (e) {
    membershipError.value = (e as Error).message;
  } finally {
    confirming.value = false;
    updatingCards.value = false;
  }
}
async function openDetail(row: Row) {
  const version = ++detailVersion;
  adding.value = false;
  selectedCards.value = [];
  confirming.value = false;
  membershipError.value = "";
  membershipNotice.value = "";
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
  if (updatingCards.value) return;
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
    const result = await request(
      `/${module}/${selectedId.value}/${adding.value ? "available-cards" : "cards"}?${q}`,
    );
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
keepListState({ keyword, status, supplier, account, suppliers, accounts, rows, total, page, size, applied, loaded });
onMounted(() => {
  if (accessible.value && !loaded.value) {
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
      <div class="pool-buttons heading-actions">
        <div v-if="accessible" id="carrier-pool-column-tools"></div>
        <button
          v-if="accessible && session.can(module, 'edit')"
          class="button primary"
          @click="syncOpen = true"
        >
          <RefreshCw :size="16" />同步运营商流量池
        </button>
        <button
          v-if="accessible && session.can(module, 'export')"
          class="button"
          :disabled="exporting || busy || !!error"
          @click="exportRows"
        >
          <Download :size="16" />{{ exporting ? "正在导出…" : "导出数据" }}
        </button>
      </div>
    </div>
    <div v-if="!accessible" class="panel empty-state">
      <PackageOpen :size="36" /><strong>当前账号没有此页面的访问权限</strong
      ><span>如需访问，请联系管理员调整角色权限。</span>
    </div>
    <template v-else>
      <p class="pool-note">
        直连账户的本月累计用量来自运营商；其他账户使用本地月用量采集，未全量采集时以“≥”标识。已用、剩余及成员卡数可悬停查看来源，普通刷新只读取本地数据。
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
              <button class="button primary" type="submit">查询</button
              ><button class="button" type="button" @click="reset">重置</button>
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
        <div
          v-show="rows.length"
          class="list-table table-wrap pool-table"
          :class="{ 'is-loading': busy }"
        >
          <ColumnTable
            list-key="CarrierTrafficPools-1"
            tools-target="#carrier-pool-column-tools"
            aria-label="运营商流量池列表"
          >
            <thead>
              <tr>
                <th v-for="c in columns" :key="c.key" :class="columnGroup(c)">
                  {{ c.label }}
                </th>
                <th class="table-actions-heading">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in rows" :key="row.id">
                <td
                  v-for="c in columns"
                  :key="c.key"
                  :title="sourceTitle(row, c.key)"
                >
                  <button
                    v-if="c.key === 'name'"
                    class="record-link cell-text"
                    aria-haspopup="dialog"
                    @click="openDetail(row)"
                  >
                    {{ row.name }}
                  </button>
                  <span
                    v-else-if="c.key === 'remote_synced_at'"
                    class="sync-reading-time"
                  >
                    {{ display(row, c.key) }}
                    <small v-if="row.remote_sync_state === 'partial'"
                      >部分查询失败 · 含历史读数</small
                    >
                    <small v-else-if="row.remote_sync_state === 'missing'"
                      >运营商部分读数未提供</small
                    >
                  </span>
                  <StatusBadge
                    v-else-if="isStatusField(c.key)"
                    :value="row[c.key]"
                    :label="display(row, c.key)"
                  />
                  <div
                    v-else-if="
                      ['usage_rate', 'month_progress'].includes(c.key) &&
                      row[c.key] != null
                    "
                    class="pool-progress"
                    :class="{
                      calendar: c.key === 'month_progress',
                      warning:
                        c.key === 'usage_rate' && Number(row[c.key]) >= 80,
                      danger:
                        c.key === 'usage_rate' && Number(row[c.key]) >= 100,
                    }"
                  >
                    <span>{{ display(row, c.key) }}</span>
                    <div
                      class="progress-track"
                      role="progressbar"
                      :aria-label="c.label"
                      :aria-valuenow="Number(row[c.key])"
                      :aria-valuemax="Math.max(100, Number(row[c.key]))"
                      aria-valuemin="0"
                      :aria-valuetext="display(row, c.key)"
                    >
                      <i :style="{ width: barWidth(row[c.key]) }" />
                    </div>
                  </div>
                  <span v-else class="cell-text">{{
                    display(row, c.key)
                  }}</span>
                </td>
                <td class="table-actions">
                  <div class="row-actions">
                    <button class="text-button" @click="openDetail(row)">
                      详情
                    </button>
                    <button
                      v-if="session.can(module, 'edit')"
                      class="text-button"
                      @click="openEdit(row)"
                    >
                      编辑
                    </button>
                  </div>
                </td>
              </tr>
            </tbody>
          </ColumnTable>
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
    <CarrierPoolSyncDialog
      v-if="syncOpen"
      :account-id="account"
      @close="syncOpen = false"
      @changed="load"
    />
    <Modal configuration
      :open="!!editRow"
      title="编辑运营商流量池"
      :busy="saving"
      @close="editRow = null"
    >
      <template #actions="{ formId }">
        <template v-if="editRow">
          <div class="pool-buttons">
            <button
              class="button primary"
              type="submit"
              :form="`${formId}-1`"
              :disabled="saving"
            >
              {{ saving ? "正在保存…" : "保存" }}</button
            ><button
              class="button modal-dismiss"
              type="button"
              @click="editRow = null"
              :form="`${formId}-1`"
              :disabled="saving"
            >
              取消
            </button>
          </div>
        </template>
      </template>
      <template #default="{ formId }">
        <form v-if="editRow" @submit.prevent="saveEdit" :id="`${formId}-1`">
          <p class="pool-note">
            {{ editRow.name }}。容量以 MB
            保存，下次上游同步会更新容量；超卖比例、资费名称和状态保留本地设置。
          </p>
          <div v-if="editError" class="alert error" role="alert">
            {{ editError }}
          </div>
          <fieldset class="pool-edit-fields" :disabled="saving">
            <label class="field"
              >套餐容量(MB)<input
                v-model="editRow.capacity"
                type="number"
                required
                min="0"
                max="9999999999.99"
                step="0.01"
            /></label>
            <label class="field"
              >资费名称<input
                v-model="editRow.tariff_name"
                maxlength="200"
                placeholder="留空时显示关联运营商产品名称"
            /></label>
            <label class="field"
              >账面超卖比例<input
                v-model="editRow.oversell_ratio_book"
                type="number"
                required
                min="0.01"
                max="999.99"
                step="0.01"
            /></label>
            <label class="field"
              >入池超卖比例<input
                v-model="editRow.oversell_ratio_pool"
                type="number"
                required
                min="0.01"
                max="999.99"
                step="0.01"
            /></label>
            <label class="field"
              >状态<select v-model="editRow.status" aria-label="状态">
                <option>正常</option>
                <option>已用尽</option>
                <option>已停用</option>
              </select></label
            >
          </fieldset>
        </form>
      </template>
    </Modal>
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
        上游成员卡数与本地关联卡数分别统计。直连账户的本月累计用量来自运营商；其他账户显示本地月用量采集汇总，采集不完整时标识“≥”。资费名称依次采用手工维护、运营商返回、关联产品。部分查询失败会保留对应历史读数，请查看读数说明与最近尝试时间。电信接口未提供容量、剩余量及成员数，容量可人工维护。
      </p>
      <section aria-label="池内卡片">
        <h3>{{ adding ? "可入池卡片" : "池内卡片" }}</h3>
        <div v-if="canEditCards && detail" class="search-bar pool-card-search">
          <button
            v-if="!adding"
            class="button"
            type="button"
            :disabled="updatingCards || confirming"
            @click="showCardList(true)"
          >
            批量入池
          </button>
          <button
            v-else
            class="button"
            type="button"
            :disabled="updatingCards || confirming"
            @click="showCardList(false)"
          >
            返回池内卡片
          </button>
          <button
            class="button primary"
            type="button"
            :disabled="
              !selectedCards.length || cardBusy || updatingCards || confirming
            "
            @click="confirming = true"
          >
            {{ adding ? "提交入池" : "批量出池" }}
          </button>
          <label class="button">
            {{ adding ? "导入入池 Excel" : "导入出池 Excel" }}
            <input
              class="pool-excel-input"
              type="file"
              accept=".xlsx,.xls"
              :aria-label="adding ? '导入入池 Excel' : '导入出池 Excel'"
              :disabled="updatingCards || confirming"
              @change="importMembership"
            />
          </label>
          <span>已选 {{ selectedCards.length }} / 1000 张</span>
        </div>
        <p v-if="canEditCards" class="pool-note">
          入池和出池更新本系统的运营商流量池归属。可入池列表仅显示同账户下尚未入池的可用卡片。导入支持
          .xlsx 和 .xls，首行列名为 ICCID，卡号须使用文本格式。
        </p>
        <div v-if="confirming" class="search-bar pool-card-search">
          <span
            >确认将 {{ selectedCards.length }} 张卡片{{
              adding ? "加入当前池" : "移出当前池"
            }}？</span
          >
          <button
            class="button primary"
            type="button"
            :disabled="updatingCards"
            @click="saveMembership"
          >
            确认{{ adding ? "入池" : "出池" }}
          </button>
          <button
            class="button modal-dismiss"
            type="button"
            :disabled="updatingCards"
            @click="confirming = false"
          >
            取消
          </button>
        </div>
        <p v-if="membershipError" class="alert error" role="alert">
          {{ membershipError }}
        </p>
        <p v-if="membershipNotice" role="status">{{ membershipNotice }}</p>
        <form class="search-bar pool-card-search" @submit.prevent="searchCards">
          <input
            v-model="cardKeyword"
            :aria-label="adding ? '搜索可入池卡片' : '搜索池内卡片'"
            :placeholder="
              adding ? 'ICCID / 手机号码 / IMSI' : 'ICCID / 手机号码'
            "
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
          {{
            cardError
              ? "卡片加载失败，请重试。"
              : adding
                ? "暂无可入池卡片。"
                : "暂无匹配的池内卡片。"
          }}
        </p>
        <div
          v-else
          class="list-table table-wrap"
          :class="{ 'is-loading': cardBusy }"
        >
          <ColumnTable
            :list-key="
              adding ? 'CarrierTrafficPools-available' : 'CarrierTrafficPools-2'
            "
            :aria-label="adding ? '可入池卡片列表' : '池内卡片列表'"
          >
            <thead>
              <tr>
                <th v-if="canEditCards" class="field-basic">
                  <input
                    type="checkbox"
                    aria-label="选择本页卡片"
                    :checked="allCardsSelected"
                    :disabled="
                      cardBusy ||
                      updatingCards ||
                      confirming ||
                      (!allCardsSelected && selectedCards.length >= 1000)
                    "
                    @change="
                      selectPage(($event.target as HTMLInputElement).checked)
                    "
                  />
                </th>
                <th
                  v-for="c in shownCardColumns"
                  :key="c.key"
                  :class="columnGroup(c)"
                >
                  {{ c.label }}
                </th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="card in cards" :key="card.id">
                <td v-if="canEditCards">
                  <input
                    v-model="selectedCards"
                    type="checkbox"
                    :aria-label="`选择卡片 ${card.iccid}`"
                    :value="Number(card.id)"
                    :disabled="
                      cardBusy ||
                      updatingCards ||
                      confirming ||
                      (selectedCards.length >= 1000 &&
                        !selectedCards.includes(Number(card.id)))
                    "
                  />
                </td>
                <td v-for="c in shownCardColumns" :key="c.key">
                  <StatusBadge
                    v-if="isStatusField(c.key)"
                    :value="card[c.key]"
                    :label="display(card, c.key)"
                  /><template v-else>{{ display(card, c.key) }}</template>
                </td>
              </tr>
            </tbody>
          </ColumnTable>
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
.pool-excel-input {
  max-width: 14rem;
  margin-inline-start: 0.5rem;
}

.sync-reading-time small {
  display: block;
  color: #a15c00;
  margin-top: 4px;
  font-size: 12px;
}
.pool-edit-fields {
  border: 0;
  padding: 0;
  margin: 0;
  min-width: 0;
}
.pool-table {
  --list-key-width: 148px;
}
.pool-table > table {
  min-width: 2660px;
  table-layout: fixed;
}
.pool-table th,
.pool-table td {
  width: 145px;
  font-size: 13px;
}
.pool-table th:nth-child(1),
.pool-table td:nth-child(1) {
  width: 148px;
  min-width: 148px;
  max-width: 148px;
}
.pool-table th:nth-child(2),
.pool-table td:nth-child(2) {
  width: 158px;
}
.pool-table th:nth-child(3),
.pool-table td:nth-child(3) {
  width: 220px;
}
.pool-table th:nth-child(4),
.pool-table td:nth-child(4) {
  width: 190px;
}
.pool-table th:nth-child(11),
.pool-table td:nth-child(11) {
  width: 220px;
}
.pool-table th:nth-child(16),
.pool-table td:nth-child(16) {
  width: 178px;
}
@media (max-width: 600px) {
  .pool-table {
    --list-key-width: 140px;
  }
  .pool-table th:nth-child(1),
  .pool-table td:nth-child(1) {
    width: 140px;
    min-width: 140px;
    max-width: 140px;
  }
}
.pool-table .cell-text {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 100%;
}
.pool-progress {
  display: flex;
  align-items: center;
  gap: 8px;
  color: #14815c;
}
.pool-progress > span {
  min-width: 42px;
  font-variant-numeric: tabular-nums;
}
.progress-track {
  height: 5px;
  flex: 1;
  min-width: 45px;
  background: #e9eef2;
  border-radius: 5px;
  overflow: hidden;
}
.progress-track i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: currentColor;
}
.pool-progress.calendar {
  color: #288ac7;
}
.pool-progress.warning {
  color: #b77912;
}
.pool-progress.danger {
  color: #cb4545;
}
@media (min-width: 1101px) {
  .pool-table th:nth-child(2),
  .pool-table td:nth-child(2),
  .pool-table th:nth-child(3),
  .pool-table td:nth-child(3) {
    position: sticky;
    z-index: 3;
  }
  .pool-table th:nth-child(2),
  .pool-table td:nth-child(2) {
    left: 148px;
  }
  .pool-table th:nth-child(3),
  .pool-table td:nth-child(3) {
    left: 306px;
    box-shadow: 4px 0 6px #172b4d08;
  }
  .pool-table th:nth-child(2),
  .pool-table th:nth-child(3) {
    z-index: 5;
  }
}
.pool-note {
  color: var(--text-muted, #64748b);
  line-height: 1.8;
  margin: 0 0 18px;
}
.pool-filters {
  padding: 6px 16px;
}
.pool-filters fieldset {
  display: flex;
  flex-wrap: wrap;
  align-items: end;
  gap: 6px 10px;
  margin: 0;
  padding: 0;
  border: 0;
  min-width: 0;
}
.pool-filters .field {
  flex: 0 1 auto;
  width: auto;
  margin-bottom: 0;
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
  .pool-page .page-heading {
    flex-direction: column;
    align-items: stretch;
    gap: 16px;
  }
  .pool-page .page-heading .pool-buttons {
    flex-wrap: wrap;
  }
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

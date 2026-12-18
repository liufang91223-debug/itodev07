<script setup lang="ts">
import { keepListState } from "../layouts/workspacePages";
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { ChevronLeft, ChevronRight } from "lucide-vue-next";
import { request, download, date, type Row } from "../api/http";
import { useSession } from "../stores/session";
import CardPeriodEdit from "../components/CardPeriodEdit.vue";
import ClientCards from "./ClientCards.vue";
import Modal from "../components/Modal.vue";
import DateRangePicker from "../components/DateRangePicker.vue";
import StatusBadge from "../components/StatusBadge.vue";
import HolderBadge from "../components/HolderBadge.vue";
import UsageProgress from "../components/UsageProgress.vue";
import { labels } from "../resources";
const statusKeys = new Set([
  "g2_status",
  "g3_status",
  "g2_comm_status",
  "g3_online",
  "card_separate",
  "power_status",
]);
const session = useSession();
const route = useRoute();
let initialized = false;
const allowed = computed(
  () => session.actor === "admin" && session.can("cards"),
);
const canEdit = computed(() => session.can("cards", "edit"));
const canRefresh = computed(
  () =>
    canEdit.value &&
    session.can("carrier-accounts", "edit") &&
    session.can("sim-card-inventories", "edit"),
);
const canOperate = computed(
  () => canEdit.value && session.can("cards", "operate"),
);
type Column = {
  key: string;
  title: string;
  group: string;
  type: string;
  source: string;
};
const columns = ref<Column[]>([]),
  rows = ref<Row[]>([]),
  options = ref<Row>({ suppliers: [], statuses: {}, carrier_statuses: [] });
const filters = ref<Row>({}),
  applied = ref<Row>({}),
  more = ref(false),
  page = ref(1),
  size = ref(20),
  total = ref(0),
  loaded = ref(false),
  busy = ref(false),
  error = ref(""),
  notice = ref(""),
  selected = ref<string[]>([]);
const displayed = computed(() => columns.value),
  pages = computed(() => Math.max(1, Math.ceil(total.value / size.value)));
const groups = [
  ["g1", "G1 卡号基础信息"],
  ["g2", "G2 运营商侧"],
  ["g3", "G3 客户侧"],
];
const activationSelection = ref<string[]>([]);
const activationRequestsOpen = ref(false), activationRequests = ref<Row[]>([]), activationBusy = ref(false);
async function loadActivationRequests() {
  activationSelection.value = [];
  activationRequestsOpen.value = true; activationBusy.value = true; error.value = "";
  try { activationRequests.value = (await request<Row[]>("/cards/activation-requests")).data; }
  catch (e) { error.value = (e as Error).message; } finally { activationBusy.value = false; }
}
async function resolveActivationRequest(id: number, status: string) {
  activationBusy.value = true; error.value = "";
  try { await request(`/cards/activation-requests/${id}/resolve`, {method:"POST",body:JSON.stringify({status})}); await loadActivationRequests(); }
  catch (e) { error.value = (e as Error).message; } finally { activationBusy.value = false; }
}
const details = ref<Row | null>(null);
let generation = 0,
  timer: ReturnType<typeof setTimeout> | undefined,
  disposed = false,
  visible = true;
function stopPolling() {
  clearTimeout(timer);
}
function params() {
  return new URLSearchParams(
    Object.entries(applied.value)
      .filter(([, v]) => v !== "" && v != null)
      .map(([k, v]) => [k, String(v)]),
  );
}
async function load() {
  const n = ++generation;
  busy.value = true;
  error.value = "";
  try {
    const q = params();
    q.set("page", String(page.value));
    q.set("size", String(size.value));
    const r = await request("/cards?" + q);
    if (n !== generation) return;
    rows.value = r.items;
    total.value = r.total;
    loaded.value = true;
    selected.value = [];
  } catch (e) {
    if (n === generation) error.value = (e as Error).message;
  } finally {
    if (n === generation) busy.value = false;
  }
}
function search(reset = false) {
  if (reset) filters.value = {};
  applied.value = { ...filters.value };
  page.value = 1;
  void load();
}
function flip(n: number) {
  page.value = n;
  void load();
}
function format(row: Row, c: Column) {
  const v = row[c.key];
  if (v == null || v === "") return "—";
  if (c.type === "date") return String(v).slice(0, 10);
  if (c.type === "datetime") return date(v);
  if (c.type === "months") return `${v}个月`;
  if (c.type === "traffic")
    return `${Number(v).toLocaleString("zh-CN", { maximumFractionDigits: 3 })} MB`;
  if (c.key === "g3_sharing")
    return ({ shared: "共享", independent: "独立" } as Row)[v] || v;
  return statusKeys.has(c.key) ? labels[String(v)] || String(v) : String(v);
}
function toggleAll(checked: boolean) {
  selected.value = checked ? rows.value.map((r) => r.iccid) : [];
}
async function exportRows() {
  busy.value = true;
  error.value = "";
  try {
    await download("/cards/export", "卡号列表.xlsx", {
      method: "POST",
      body: JSON.stringify({
        filters: applied.value,
        columns: columns.value.map(c => c.key),
      }),
    });
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
const working = ref(false),
  modalError = ref(""),
  importType = ref(""),
  importText = ref(""),
  importFile = ref<File | null>(null),
  report = ref<Row | null>(null);
const importNames: Row = {
  pretty_number: "导入靓号",
  open_date: "导入开卡时间",
  activate_time: "导入激活时间",
};
function openImport(type: string) {
  importType.value = type;
  importText.value = "";
  importFile.value = null;
  report.value = null;
  modalError.value = "";
}
function changeFile(e: Event) {
  importFile.value = (e.target as HTMLInputElement).files?.[0] || null;
  report.value = null;
}
async function runImport(commit: boolean) {
  working.value = true;
  modalError.value = "";
  try {
    let r;
    if (importFile.value) {
      const f = new FormData();
      f.set("file", importFile.value);
      r = await request(
        `/cards/import/${importType.value}/file?commit=${commit}`,
        { method: "POST", body: f },
      );
    } else {
      const items = importText.value
        .split(/\r?\n/)
        .filter((x) => x.trim())
        .map((line, i) => {
          const [identifier, ...v] = line.trim().split(/[\t,， ]+/);
          return { identifier, value: v.join(" "), row: i + 1 };
        });
      r = await request(`/cards/import/${importType.value}`, {
        method: "POST",
        body: JSON.stringify({ items, commit }),
      });
    }
    report.value = r.data;
    if (commit) {
      notice.value = `已导入${r.data.success}张卡`;
      await load();
    }
  } catch (e) {
    modalError.value = (e as Error).message;
  } finally {
    working.value = false;
  }
}
const refreshMode = ref(""),
  refreshScope = ref("selected"),
  refreshResult = ref<Row | null>(null),
  refreshTasks = ref<Row[]>([]),
  refreshKey = ref("");
const refreshNames: Row = {
  numbers: "刷新卡号",
  carrier: "刷新运营商状态及开卡时间",
  groups: "刷新归属群组",
  apn: "刷新APN信息",
  pcc: "刷新PCCcode",
};
function refreshError(item: Row) {
  const raw = item.errors_json;
  if (raw && raw !== "{}") {
    try {
      const errors = typeof raw === "string" ? JSON.parse(raw) : raw;
      if (Object.keys(errors).length) return JSON.stringify(errors);
    } catch {
      return String(raw);
    }
  }
  return item.last_error || item.message || "";
}
function openRefresh(mode: string) {
  refreshMode.value = mode;
  refreshScope.value = selected.value.length ? "selected" : "filtered";
  refreshResult.value = null;
  refreshTasks.value = [];
  refreshKey.value = crypto.randomUUID();
  modalError.value = "";
}
async function refreshSubmit() {
  working.value = true;
  modalError.value = "";
  try {
    refreshResult.value = (
      await request("/cards/refresh", {
        method: "POST",
        body: JSON.stringify({
          mode: refreshMode.value,
          request_key: refreshKey.value,
          ...(refreshScope.value === "selected"
            ? { iccids: selected.value }
            : { filters: applied.value }),
        }),
      })
    ).data;
    await pollRefresh();
  } catch (e) {
    modalError.value = (e as Error).message;
  } finally {
    working.value = false;
  }
}
async function pollRefresh() {
  if (disposed || !visible || !refreshMode.value || !refreshResult.value) return;
  try {
    const ids = refreshResult.value.jobs as Row[];
    refreshTasks.value = await Promise.all(
      ids.map(async (j) => ({
        ...(await request("/cards/refresh-jobs/" + j.id)).data,
        query: j.query,
      })),
    );
    if (!visible || disposed) return;
    if (
      refreshTasks.value.some((j) =>
        ["queued", "running", "pending"].includes(j.state),
      )
    ) {
      timer = setTimeout(() => void pollRefresh(), 2500);
    } else await load();
  } catch (e) {
    modalError.value = (e as Error).message;
  }
}
const actions = ref<Row>({}),
  action = ref(""),
  batch = ref(false),
  identifiers = ref(""),
  apn = ref(""),
  method = ref("stop"),
  confirmed = ref(false),
  actionKey = ref(""),
  actionJob = ref<Row | null>(null),
  history = ref<Row[]>([]),
  historyOpen = ref(false);
const localAction = (key: string) =>
  key === "customer_activate" ||
  key === "cancel" ||
  key.startsWith("disconnect_") ||
  key.startsWith("reconnect_");
const actionChoices = computed(() =>
  Object.entries(actions.value).filter(
    ([k]) => session.can("carrier-accounts", "edit") || localAction(k),
  ),
);
const batchChoices = computed(() =>
  actionChoices.value.filter(([k]) =>
    [
      "network_stop",
      "network_resume",
      "suspend",
      "resume",
      "activate",
      "keep",
      "unkeep",
    ].includes(k),
  ),
);
const actionIds = computed(() =>
  batch.value
    ? [
        ...new Set(
          identifiers.value
            .trim()
            .split(/[\s,，;；]+/)
            .filter(Boolean),
        ),
      ]
    : selected.value,
);
function openAction(key: string, isBatch = false) {
  if (!key) return;
  action.value = key;
  batch.value = isBatch;
  identifiers.value = "";
  apn.value = "";
  method.value = "stop";
  confirmed.value = false;
  actionKey.value = crypto.randomUUID();
  actionJob.value = null;
  modalError.value = "";
}
async function actionSubmit() {
  working.value = true;
  modalError.value = "";
  try {
    const r = await request("/cards/actions", {
      method: "POST",
      body: JSON.stringify({
        action: action.value,
        identifiers: actionIds.value,
        apn: apn.value,
        method: method.value,
        confirmed: confirmed.value,
        request_key: actionKey.value,
      }),
    });
    actionJob.value = { id: r.data.id };
    await pollAction();
  } catch (e) {
    modalError.value = (e as Error).message;
  } finally {
    working.value = false;
  }
}
async function pollAction() {
  if (disposed || !visible || !action.value || !actionJob.value) return;
  try {
    actionJob.value = (
      await request("/cards/actions/" + actionJob.value.id)
    ).data;
    if (!visible || disposed) return;
    if (
      actionJob.value!.counts.some((c: Row) =>
        ["queued", "running"].includes(c.state),
      )
    ) {
      timer = setTimeout(() => void pollAction(), 2500);
    } else await load();
  } catch (e) {
    modalError.value = (e as Error).message;
  }
}
const states: Row = {
  queued: "排队中",
  running: "执行中",
  succeeded: "已完成",
  failed: "失败",
  unknown: "结果未知",
  completed: "已完成",
  cancelled: "已取消",
};
async function showHistory() {
  error.value = "";
  try {
    history.value = (await request<Row[]>("/cards/actions")).data;
    historyOpen.value = true;
  } catch (e) {
    error.value = (e as Error).message;
  }
}
async function inspectHistory(id: number) {
  historyOpen.value = false;
  action.value = "history";
  actionJob.value = { id };
  modalError.value = "";
  await pollAction();
}
watch(
  () => [route.query.disconnect_state, route.query.reconnect_state, route.query.pre_cancelled_matured, route.query.carrier_status_missing],
  ([disconnect, reconnect, matured, missing]) => {
    const next: Row = {};
    if (disconnect === "pending") next.disconnect_state = "pending";
    if (reconnect === "pending") next.reconnect_state = "pending";
    if (matured === "1") next.pre_cancelled_matured = "1";
    if (missing === "1") next.carrier_status_missing = "1";
    filters.value = next;
    applied.value = { ...next };
    page.value = 1;
    if (initialized && allowed.value) void load();
  },
  { immediate: true },
);
if (allowed.value) keepListState({ filters, applied, more, page, size, total, rows, loaded });
onDeactivated(() => {
  visible = false;
  stopPolling();
});
onActivated(() => {
  if (visible) return;
  visible = true;
  if (refreshMode.value && refreshResult.value) void pollRefresh();
  else if (action.value && actionJob.value) void pollAction();
});
onMounted(async () => {
  if (!allowed.value) return;
  try {
    const [meta, opts, catalog] = await Promise.all([
      request<Column[]>("/cards/column-meta"),
      request("/cards/options"),
      request("/cards/actions/catalog"),
    ]);
    columns.value = meta.data;
    options.value = opts.data;
    actions.value = catalog.data;
    initialized = true;
    if (!loaded.value) await load();
  } catch (e) {
    error.value = (e as Error).message;
  }
});
onBeforeUnmount(() => {
  disposed = true;
  generation++;
  stopPolling();
});
</script>
<template>
  <ClientCards v-if="session.actor === 'client'" />
  <section v-else-if="allowed" class="cards-page">
    <Modal
      v-if="activationRequestsOpen"
      :open="true"
      title="客户激活申请"
      wide
      @close="activationRequestsOpen = false"
    >
      <CardPeriodEdit v-if="canEdit" :iccids="activationSelection" :disabled="activationBusy"
        @changed="async (message) => { await loadActivationRequests(); await load(); notice = message; }" />
      <p>
        请先在卡号列表对对应卡片执行“客户卡激活”，完成后再标记申请已处理；驳回不会改变卡片状态。
      </p>
      <div v-if="error" class="alert error">{{ error }}</div>
      <div class="table-wrap">
        <ColumnTable list-key="Cards-1">
          <thead>
            <tr>
              <th v-if="canEdit">选择</th>
              <th>ICCID</th>
              <th class="field-business">申请单位</th>
              <th class="field-state">申请时间</th>
              <th class="field-state">卡片状态</th>
              <th class="field-state">客户开通时间</th>
              <th class="field-state">客户周期结束时间</th>
              <th class="field-state">申请状态</th>
              <th class="table-actions-heading">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in activationRequests" :key="item.id">
              <td v-if="canEdit"><input type="checkbox" v-model="activationSelection" :value="item.iccid" :aria-label="`选择 ${item.iccid}`" /></td>
              <td>{{ item.iccid }}</td>
              <td>{{ item.agent_name }}</td>
              <td>{{ date(item.requested_at) }}</td>
              <td>{{ labels[String(item.card_status)] || item.card_status }}</td>
              <td>{{ date(item.customer_open_card_date) }}</td>
              <td>{{ date(item.expire_time) }}</td>
              <td>
                <StatusBadge :value="item.status" :label="({ pending: '待处理', handled: '已处理', rejected: '已驳回' } as Row)[item.status]" />
              </td>
              <td>
                <template v-if="item.status === 'pending' && canOperate"
                  ><button
                    class="text-button primary"
                    :disabled="activationBusy"
                    @click="resolveActivationRequest(item.id, 'handled')"
                  >
                    标记已处理
                  </button>
                  <button
                    class="text-button"
                    :disabled="activationBusy"
                    @click="resolveActivationRequest(item.id, 'rejected')"
                  >
                    驳回
                  </button></template
                >
              </td>
            </tr>
          </tbody>
        </ColumnTable>
      </div>
      <p v-if="!activationRequests.length">暂无申请</p>
    </Modal>
    <div class="page-heading">
      <div>
        <h1>卡号列表</h1>
        <p>查看运营商信息与客户业务信息</p>
      </div>
        <div class="heading-actions card-heading-actions">
        <CardPeriodEdit v-if="canEdit" :iccids="selected" :disabled="busy"
          @changed="async (message) => { await load(); notice = message; }" />
        <details class="card-more-actions">
        <summary class="button">更多操作</summary>
        <div class="card-more-actions-menu" @click="($event.currentTarget as HTMLElement).parentElement?.removeAttribute('open')">
        <button class="button" @click="loadActivationRequests">客户激活申请</button>
        <button class="button" :disabled="busy" @click="load">刷新</button
        ><template v-if="canEdit"
          ><button
            v-for="(label, key) in importNames"
            :key="key"
            class="button"
            @click="openImport(String(key))"
          >
            {{ label }}
          </button></template
        ><template v-if="canRefresh"
          ><button
            v-for="(label, key) in refreshNames"
            :key="key"
            class="button"
            @click="openRefresh(String(key))"
          >
            {{ label }}
          </button></template
        >
        </div>
        </details>
          <span id="cards-column-tools" />
          <button
            v-if="session.can('cards', 'export')"
            class="button"
            :disabled="busy"
            @click="exportRows"
          >
            导出</button
          ><select
            v-if="canOperate"
            aria-label="操作"
            :disabled="!selected.length"
            :value="''"
            @change="
              openAction(($event.target as HTMLSelectElement).value);
              ($event.target as HTMLSelectElement).value = '';
            "
          >
            <option value="">操作</option>
            <option
              v-for="[key, label] in actionChoices"
              :key="key"
              :value="key"
            >
              {{ label }}
            </option></select
          ><select
            v-if="canOperate && session.can('carrier-accounts', 'edit')"
            aria-label="批量操作"
            :value="''"
            @change="
              openAction(($event.target as HTMLSelectElement).value, true);
              ($event.target as HTMLSelectElement).value = '';
            "
          >
            <option value="">批量操作</option>
            <option
              v-for="[key, label] in batchChoices"
              :key="key"
              :value="key"
            >
              {{ label }}
            </option></select
          ><button class="button" @click="showHistory">操作记录</button>
        </div>
    </div>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="notice" class="success" role="status">{{ notice }}</p>
    <section class="panel card-filters">
      <form @submit.prevent="search()" class="filter-line">
        <label v-for="field in ['iccid', 'msisdn', 'imsi']" :key="field" class="card-keyword-field">{{ (field === 'msisdn' ? '手机号码' : field.toUpperCase()) }}<input v-model="filters[field]" :aria-label="(field === 'msisdn' ? '手机号码' : field.toUpperCase())" :placeholder="(field === 'msisdn' ? '手机号码' : field.toUpperCase())" /></label>
        <label class="card-keyword-field">靓号<input v-model="filters.pretty_number" aria-label="靓号（模糊）" placeholder="靓号（模糊）" /></label>
        <label class="card-keyword-field">客户SIM卡状态<select v-model="filters.status" aria-label="客户SIM卡状态">
          <option :value="undefined">客户SIM卡状态（全部）</option>
          <option value="">全部</option>
          <option
            v-for="(label, key) in options.statuses"
            :key="key"
            :value="key"
          >
            {{ label }}
          </option>
        </select></label>
        <label class="card-keyword-field">供应商<select v-model="filters.supplier_id" aria-label="供应商">
          <option :value="undefined">供应商（全部）</option>
          <option value="">全部</option>
          <option v-for="s in options.suppliers" :key="s.id" :value="s.id">
            {{ s.name }}
          </option>
        </select></label>
        <button class="button primary" :disabled="busy">查询</button
        ><button
          type="button"
          class="button"
          :disabled="busy"
          @click="search(true)"
        >
          重置</button
        ><button
          type="button"
          class="button text"
          :aria-expanded="more"
          @click="more = true"
        >
          更多查询 ▼
        </button>
      </form>
      <Modal
        v-if="more"
        :open="true"
        title="更多查询"
        wide
        draggable
        @close="more = false"
      >
        <template #actions="{ formId }">
          <div class="advanced-filter-actions">
            <button
              class="button"
              type="button"
              :disabled="busy"
              @click="search(true)"
              :form="`${formId}-1`"
            >
              重置</button
            ><button
              class="button primary"
              type="submit"
              :disabled="busy"
              :form="`${formId}-1`"
            >
              查询
            </button>
          </div>
        </template>
        <template #default="{ formId }">
          <form
            class="advanced-filter-form"
            @submit.prevent="
              search();
              more = false;
            "
            :id="`${formId}-1`"
          >
            <div class="advanced-filter-grid">
              <label
                v-for="field in ['iccid', 'msisdn', 'imsi']"
                :key="field"
                class="field"
                >{{ field === "msisdn" ? "手机号码" : field.toUpperCase()
                }}<input
                  v-model="filters[field]"
                  :aria-label="
                    field === 'msisdn' ? '手机号码' : field.toUpperCase()
                  "
                  :placeholder="
                    field === 'msisdn' ? '手机号码' : field.toUpperCase()
                  "
              /></label>
              <label class="field"
                >靓号<input
                  v-model="filters.pretty_number"
                  aria-label="靓号（模糊）"
                  placeholder="靓号（模糊）"
              /></label>
              <label class="field"
                >客户SIM卡状态<select
                  v-model="filters.status"
                  aria-label="客户SIM卡状态"
                >
                  <option :value="undefined">客户SIM卡状态（全部）</option>
                  <option value="">全部</option>
                  <option
                    v-for="(label, key) in options.statuses"
                    :key="key"
                    :value="key"
                  >
                    {{ label }}
                  </option>
                </select></label
              >
              <label class="field"
                >供应商<select v-model="filters.supplier_id" aria-label="供应商">
                  <option :value="undefined">供应商（全部）</option>
                  <option value="">全部</option>
                  <option v-for="s in options.suppliers" :key="s.id" :value="s.id">
                    {{ s.name }}
                  </option>
                </select></label
              >
            </div>
            <div class="advanced-filter-grid">
              <label class="field">
                运营商状态缺失
                <select v-model="filters.carrier_status_missing">
                  <option value="">全部</option>
                  <option value="1">缺少运营商状态</option>
                </select>
              </label>
              <label class="field"
                >预销户满期<select v-model="filters.pre_cancelled_matured">
                  <option value="">全部</option>
                  <option value="1">已满三个月</option>
                </select></label
              >
              <label class="field"
                >客户名称<input v-model="filters.customer_name" /></label
              ><label class="field"
                >入库批次<input v-model="filters.batch_no" /></label
              ><label class="field"
                >运营商SIM卡状态<select
                  v-model="filters.carrier_status"
                  aria-label="运营商SIM卡状态"
                >
                  <option value="">全部</option>
                  <option
                    v-for="status in options.carrier_statuses"
                    :key="status"
                    :value="status"
                  >
                    {{ status }}
                  </option>
                </select></label
              >
              <label class="field"
                >管理停机<select v-model="filters.frozen_status">
                  <option :value="undefined">全部</option>
                  <option value="">全部</option>
                  <option value="1">是</option>
                  <option value="0">否</option>
                  <option value="none">未核查</option>
                </select></label
              >
              <label
                v-for="[key, label] in [
                  ['disconnect_state', '关停处置'],
                  ['reconnect_state', '复通处置'],
                ]"
                :key="key"
                class="field"
                >{{ label
                }}<select v-model="filters[key]">
                  <option :value="undefined">全部</option>
                  <option value="">全部</option>
                  <option value="pending">待人工处理</option>
                  <option value="confirmed">已确认/已处理</option>
                  <option value="rejected">已拒绝/不处理</option>
                </select></label
              >
              <template
                v-for="[key, label] in [
                  ['inbound_time', '入库日期'],
                  ['activate_time', '运营商激活日期'],
                  ['customer_activate', '客户激活日期'],
                ]"
                :key="key"
                ><label class="field"
                  ><span>{{ label }}</span
                  ><DateRangePicker
                    v-model:start="filters[key + '_from']"
                    v-model:end="filters[key + '_to']"
                    :label="label" /></label
              ></template>
            </div>
          </form>
        </template>
      </Modal>
    </section>
    <section class="panel">
      <div class="table-tools">
        <div class="legend">
          <span v-for="[key, label] in groups" :key="key" :class="key">{{
            label
          }}</span
          ><span
            >共 {{ total }} 条<span v-if="selected.length"
              >，已选 {{ selected.length }} 条</span
            ></span
          >
        </div>

      </div>
      <div class="card-table" :aria-busy="busy">
        <ColumnTable list-key="Cards-main" tools-target="#cards-column-tools">
          <thead>
            <tr>
              <th class="selection">
                <input
                  type="checkbox"
                  aria-label="全选本页"
                  :checked="rows.length > 0 && selected.length === rows.length"
                  :disabled="busy || !canEdit"
                  @change="
                    toggleAll(($event.target as HTMLInputElement).checked)
                  "
                />
              </th>
              <th
                v-for="c in displayed"
                :key="c.key"
                :class="[c.group, { sticky: c.key === 'iccid' }]"
                :title="c.source"
              >
                {{ c.title }}
              </th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in rows" :key="r.id">
              <td class="selection">
                <input
                  v-model="selected"
                  type="checkbox"
                  class="row-selection"
                  :value="r.iccid"
                  :aria-label="'选择 ' + r.iccid"
                  :disabled="busy || !canEdit"
                />
              </td>
              <td
                v-for="c in displayed"
                :key="c.key"
                :class="{ sticky: c.key === 'iccid' }"
                :title="
                  r[c.key] == null ? '未获取；' + c.source : String(r[c.key])
                "
              >
                <button
                  v-if="c.key === 'iccid'"
                  class="card-link"
                  @click="details = r"
                >
                  {{ r.iccid }}</button
                ><HolderBadge
                  v-else-if="c.key === 'current_holder_name'"
                  :value="r[c.key]"
                /><UsageProgress
                  v-else-if="c.key === 'g3_flow'"
                  :used="r.g3_flow"
                  :total="r.monthly_capacity_mb"
                  :label="format(r, c)"
                /><StatusBadge
                  v-else-if="statusKeys.has(c.key)"
                  :value="r[c.key]"
                  :label="format(r, c)"
                  :sim-status="c.key === 'g2_status' || c.key === 'g3_status'"
                /><template v-else>{{ format(r, c) }}</template>
              </td>
            </tr>
            <tr v-if="!rows.length">
              <td :colspan="displayed.length + 1" class="empty">
                {{ busy ? "正在加载…" : "暂无符合条件的卡片" }}
              </td>
            </tr>
          </tbody>
        </ColumnTable>
      </div>
      <div class="pagination">
        <span>共 {{ total.toLocaleString() }} 条记录</span>
        <div>
          <select v-model.number="size" aria-label="每页条数" :disabled="busy" @change="flip(1)">
            <option :value="20">20 条 / 页</option>
            <option :value="50">50 条 / 页</option>
            <option :value="100">100 条 / 页</option>
          </select>
          <button class="icon-button" aria-label="上一页" :disabled="busy || page <= 1" @click="flip(page - 1)">
            <ChevronLeft :size="17" />
          </button>
          <span class="page-number">{{ page }} / {{ pages }}</span>
          <button class="icon-button" aria-label="下一页" :disabled="busy || page >= pages" @click="flip(page + 1)">
            <ChevronRight :size="17" />
          </button>
        </div>
      </div>
    </section>
    <Modal :open="!!details" title="卡号详情" wide @close="details = null"
      ><dl v-if="details" class="details-grid">
        <template v-for="c in columns" :key="c.key"
          ><dt :title="c.source">{{ c.title }}</dt>
          <dd>
            <HolderBadge
              v-if="c.key === 'current_holder_name'"
              :value="details[c.key]"
            /><UsageProgress
              v-else-if="c.key === 'g3_flow'"
              :used="details.g3_flow"
              :total="details.monthly_capacity_mb"
              :label="format(details, c)"
            /><StatusBadge
              v-else-if="statusKeys.has(c.key)"
              :value="details[c.key]"
              :label="format(details, c)"
            /><template v-else>{{ format(details, c) }}</template>
          </dd></template
        >
        <template v-for="[kind, title] in [['disconnect', '关停'], ['reconnect', '复通']]" :key="kind">
          <template v-if="details[kind + '_manual_state'] || Number(details[kind + '_fail_count']) > 0">
            <dt>{{ title }}失败次数</dt>
            <dd>{{ details[kind + "_fail_count"] ?? 0 }}</dd>
            <dt>{{ title }}最近失败</dt>
            <dd>
              {{ [details[kind + "_fail_last_at"], details[kind + "_fail_code"], details[kind + "_fail_msg"]].filter(Boolean).join(" · ") || "—" }}
            </dd>
            <dt>{{ title }}人工处置</dt>
            <dd>
              {{ [details[kind + "_manual_at"], details[kind + "_manual_by"]].filter(Boolean).join(" · ") || "—" }}
            </dd>
          </template>
        </template>
      </dl></Modal
    >
    <Modal
      :open="!!importType"
      :title="importNames[importType] || '导入'"
      :busy="working"
      wide
      @close="importType = ''"
    >
      <template #actions>
        <div class="action-line">
          <button
            class="button"
            :disabled="working || (!importFile && !importText.trim())"
            @click="runImport(false)"
          >
            检查并预览</button
          ><button
            class="button primary"
            :disabled="working || !report?.matched || report?.committed"
            @click="runImport(true)"
          >
            确认导入有效行
          </button>
        </div>
      </template>
      <template #default>
        <p v-if="importType !== 'pretty_number'" class="note">
          日期写入客户侧{{
            importType === "open_date" ? "开卡时间" : "卡激活时间"
          }}。运营商日期通过运营商刷新获取。
        </p>
        <p>
          上传Excel（2MB以内，号码列必须为文本），或粘贴每行“ICCID/手机号码/IMSI,
          {{
            importType === "pretty_number" ? "靓号" : "YYYY-MM-DD"
          }}”。最多10000行，同卡重复采用最后一行。先预览再提交有效行。
        </p>
        <label class="field"
          >Excel文件<input
            type="file"
            accept=".xlsx,.xls"
            :disabled="working"
            @change="changeFile" /></label
        ><label class="field"
          >粘贴数据<textarea
            v-model="importText"
            rows="7"
            :disabled="working || !!importFile"
            @input="report = null"
          />
        </label>
        <p v-if="modalError" class="error" role="alert">{{ modalError }}</p>
        <div v-if="report" class="import-report">
          <p>
            共 {{ report.total }} 行，匹配 {{ report.matched }} 张，错误
            {{ report.invalid.length }} 行，重复
            {{ report.duplicates.length }} 行<span v-if="report.committed"
              >，成功 {{ report.success }} 张</span
            >
          </p>
          <ul>
            <li
              v-for="(r, i) in [...report.invalid, ...report.duplicates].slice(
                0,
                100,
              )"
              :key="i"
            >
              第{{ r.row }}行 {{ r.identifier }}：{{ r.reason }}
            </li>
          </ul>
          <p v-if="report.invalid.length + report.duplicates.length > 100">
            仅显示前100条问题，请分批处理。
          </p>
          <ul>
            <li v-for="w in report.warnings" :key="w">{{ w }}</li>
          </ul>
          <ColumnTable list-key="Cards-3">
            <thead>
              <tr>
                <th>预览（前20张）</th>
                <th>值</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="r in report.preview" :key="r.identifier">
                <td>{{ r.identifier }}</td>
                <td>{{ r.value }}</td>
              </tr>
            </tbody>
          </ColumnTable>
        </div>
      </template>
    </Modal>
    <Modal
      :open="!!refreshMode"
      :title="refreshNames[refreshMode] || '运营商刷新'"
      :busy="working"
      wide
      @close="
        refreshMode = '';
        stopPolling();
      "
    >
      <template #actions>
        <template v-if="refreshResult">
          <button class="button" @click="pollRefresh">刷新任务结果</button>
        </template>
        <template v-if="!refreshResult">
          <button
            class="button primary"
            :disabled="
              working || (refreshScope === 'selected' ? !selected.length : !total)
            "
            @click="refreshSubmit"
          >
            确认开始刷新
          </button>
        </template>
      </template>
      <template #default
        ><p>
          按运营商账户创建后台查询任务，写回查询到的字段；不支持的协议及未关联账户的卡片会列出原因。
        </p>
        <label class="field"
          >刷新范围<select v-model="refreshScope" :disabled="!!refreshResult">
            <option value="selected" :disabled="!selected.length">
              当前选中 {{ selected.length }} 张
            </option>
            <option value="filtered">
              当前筛选结果 {{ total }} 张（最多10000张）
            </option>
          </select></label
        >
        <p v-if="modalError" class="error" role="alert">{{ modalError }}</p>
        <template v-if="refreshResult"
          ><p>
            已创建 {{ refreshResult.jobs.length }} 个任务，跳过
            {{ refreshResult.skipped.length }} 项
          </p>
          <ul>
            <li v-for="(s, i) in refreshResult.skipped" :key="i">
              {{ s.iccid || "账户 " + s.account_id }} {{ s.query || "" }}：{{
                s.reason
              }}
            </li>
          </ul>
          <div v-for="j in refreshTasks" :key="j.id" class="job-result">
            <b
              >任务 #{{ j.id }} · {{ j.query }} ·
              {{ states[j.state] || j.state }}</b
            >
            <p v-if="j.counts?.length">
              {{
                j.counts
                  .map((c: Row) => `${states[c.state] || c.state} ${c.count} 张`)
                  .join(" · ")
              }}
            </p>
            <p
              v-for="(item, i) in (j.items || [])
                .filter((x: Row) => refreshError(x))
                .slice(0, 20)"
              :key="i"
            >
              {{ item.iccid }}：{{ refreshError(item) }}
            </p>
          </div>
        </template>
      </template>
    </Modal>
    <Modal
      :open="!!action"
      :title="
        action === 'history' ? '操作结果' : String(actions[action] || '卡片操作')
      "
      :busy="working"
      wide
      @close="
        action = '';
        stopPolling();
      "
    >
      <template #actions>
        <template v-if="actionJob">
          <button class="button" @click="pollAction">刷新操作结果</button>
        </template>
        <template v-if="!actionJob">
          <button
            class="button primary"
            :disabled="working || !confirmed || !actionIds.length"
            @click="actionSubmit"
          >
            确认提交
          </button>
        </template>
      </template>
      <template #default
        ><p v-if="modalError" class="error" role="alert">{{ modalError }}</p>
        <template v-if="actionJob"
          ><p>
            任务 #{{ actionJob.id }}，结果未知的卡片请核对运营商状态后再处理。
          </p>
          <div class="action-line">
            <span v-for="c in actionJob.counts" :key="c.state"
              >{{ states[c.state] || c.state }} {{ c.count }}</span
            >
          </div>
          <ColumnTable list-key="Cards-4">
            <thead>
              <tr>
                <th>ICCID</th>
                <th>结果</th>
                <th>说明</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="r in actionJob.items" :key="r.iccid">
                <td>{{ r.iccid }}</td>
                <td>{{ states[r.state] || r.state }}</td>
                <td>{{ r.message }}</td>
              </tr>
            </tbody>
          </ColumnTable>
          <p>最多显示前100张结果。</p> </template
        ><template v-else
          ><p>
            {{
              localAction(action)
                ? "此操作登记客户侧状态或人工处置结果，请核对实际业务情况。"
                : "此操作将向运营商提交真实变更，请核对卡片范围和动作。"
            }}
          </p>
          <label v-if="batch" class="field"
            >输入ICCID / 手机号码 / IMSI（空格、逗号或换行分隔）<textarea
              v-model="identifiers"
              rows="7"
              :disabled="working"
            />
          </label>
          <p>本次 {{ actionIds.length }} 张卡</p>
          <label v-if="action === 'keep'" class="field"
            >停机保号方式<select v-model="method">
              <option value="stop">运营商停机</option>
              <option value="cut_network">网络关停</option>
            </select></label
          ><label
            v-if="
              ['network_stop', 'network_resume', 'unkeep'].includes(action) ||
              (action === 'keep' && method === 'cut_network')
            "
            class="field"
            >APN / 电信APN模块ID<input
              v-model="apn"
              placeholder="网络操作需要，请按运营商协议填写"
          /></label>
          <p v-if="action === 'cancel'" class="note">
            与原项目一致，此操作登记平台销户终态，不会向运营商提交销户。销户后不可恢复，请先确认已办理所需的运营商手续。
          </p>
          <label class="confirm-line"
            ><input v-model="confirmed" type="checkbox" />我已核对
            {{ actions[action] }} 及 {{ actionIds.length }} 张卡的操作范围</label
          ></template
        >
      </template>
    </Modal>
    <Modal
      :open="historyOpen"
      title="卡片操作记录（最近20次）"
      wide
      @close="historyOpen = false"
      ><ColumnTable list-key="Cards-5">
        <thead>
          <tr>
            <th>任务</th>
            <th>动作</th>
            <th>卡数</th>
            <th>进行中</th>
            <th>已完成</th>
            <th>失败/未知</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="j in history" :key="j.id">
            <td>
              <button class="card-link" @click="inspectHistory(j.id)">
                #{{ j.id }}
              </button>
            </td>
            <td>{{ actions[j.action] || j.action }}</td>
            <td>{{ j.total }}</td>
            <td>{{ j.pending }}</td>
            <td>{{ j.succeeded }}</td>
            <td>{{ j.failed }}</td>
          </tr>
        </tbody>
      </ColumnTable>
      <p v-if="!history.length">暂无操作记录</p></Modal
    >
  </section>
  <div v-else class="empty">无卡号管理查看权限</div>
</template>
<style scoped>
.cards-page {
  min-width: 0;
}
.card-filters {
  padding: 8px 12px;
  margin-bottom: 6px;
}
.filter-line,
.action-line,
.table-tools,
.legend {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.filter-line > input {
  width: 220px;
}
.filter-line > select {
  max-width: 220px;
}
.filter-line > input,
.filter-line > .card-keyword-field > input,
.filter-line > select,
.table-tools select {
  min-width: 0;
  min-height: 40px;
  padding: 9px 12px;
  border: 1px solid #e1e9ec;
  border-radius: 8px;
  background: #fbfdfd;
  color: #263b41;
  font-size: 13px;
}
.table-tools select:disabled {
  color: #89949b;
  background: #f5f7f8;
}
.more-filters {
  width: 100%;
  display: flex;
  flex-wrap: wrap;
  align-items: end;
  padding: 0;
  gap: 12px;
  margin-top: 10px;
}
.action-line {
  margin-top: 12px;
}
.table-tools {
  padding: 16px;
  justify-content: space-between;
}
.table-tools .action-line {
  margin: 0;
}
.legend {
  font-size: 12px;
  color: #64748b;
}
.legend > span {
  padding: 5px 8px;
  border-radius: 4px;
}
.g1 {
  background: #e8f4ff;
  color: #1677ff;
}
.g2 {
  background: #f1fbe6;
  color: #548c16;
}
.g3 {
  background: #fff6e5;
  color: #ad6800;
}
.card-table {
  width: 100%;
  max-height: 65vh;
  overflow: auto;
  position: relative;
}
.card-table table {
  width: max-content;
  min-width: 100%;
  border-collapse: separate;
  border-spacing: 0;
}
.card-table th,
.card-table td {
  min-width: 130px;
  max-width: 300px;
  padding: 14px 16px;
  white-space: nowrap;
  border-right: 1px solid #edf0f4;
}
.card-table th {
  position: sticky;
  top: 0;
  z-index: 2;
  color: #172b4d;
}
.card-table .sticky {
  position: sticky;
  left: 48px;
  min-width: 220px;
  background: white;
  z-index: 1;
  border-right: 1px solid #dfe5ef;
}
.card-table th.sticky {
  z-index: 4;
  background: #e8f4ff;
}
.card-table .selection {
  position: sticky;
  left: 0;
  min-width: 48px;
  width: 48px;
  padding: 12px;
  background: white;
  z-index: 3;
}
.card-table th.selection {
  z-index: 5;
  background: #f8fafc;
}
.card-table input[type="checkbox"],
.column-group input,
.confirm-line input {
  width: 16px;
  height: 16px;
  min-height: 0;
  flex: none;
}
.card-link {
  border: 0;
  background: none;
  color: #1677ff;
  cursor: pointer;
  padding: 0;
  font: inherit;
}
.column-group {
  border: 1px solid #e4e9f0;
  margin: 16px 0;
  padding: 14px;
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(210px, 1fr));
  gap: 14px;
}
.column-group label {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}
.column-group small {
  display: block;
  width: 100%;
  color: #64748b;
  font-size: 11px;
  overflow-wrap: anywhere;
}
.details-grid {
  display: grid;
  grid-template-columns: minmax(150px, 1fr) 2fr;
  gap: 12px;
}
.details-grid dd {
  margin: 0;
  overflow-wrap: anywhere;
}
.details-grid dt {
  color: #64748b;
}
.field {
  margin-bottom: 12px;
}
.field textarea {
  width: 100%;
  resize: vertical;
  min-height: 100px;
}
.note {
  background: #fff7e5;
  padding: 12px;
  color: #8c5b00;
}
.confirm-line {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 20px 0;
}
.import-report,
.job-result {
  max-height: 360px;
  overflow: auto;
  margin: 16px 0;
}
.job-result pre {
  white-space: pre-wrap;
}
.filter-line { align-items: end; gap: 6px 10px; }
.filter-line > input, .filter-line > select, .filter-line > .card-keyword-field > input, .table-tools select {
  min-height: 28px; height: 28px; padding: 3px 8px;
}
.filter-line > input { width: 150px; }
.filter-line > select { width: 165px; }
.filter-line .button, .table-tools .button { height: 28px; min-height: 28px; padding: 3px 10px; }
.more-filters { margin-top: 0; gap: 6px 10px; }
.more-filters .field { margin-bottom: 0; }
.table-tools { padding: 5px 12px; gap: 6px; }
.table-tools .action-line { gap: 6px; }
.legend { gap: 4px; }
.legend > span { padding: 2px 5px; }
.card-more-actions { position: relative; }
.card-more-actions summary { list-style: none; cursor: pointer; }
.card-more-actions summary::-webkit-details-marker { display: none; }
.card-more-actions-menu { position: absolute; right: 0; top: calc(100% + 4px); z-index: 20; display: grid; gap: 3px; min-width: 180px; padding: 6px; background: white; border: 1px solid #dfe5e8; border-radius: 6px; box-shadow: 0 6px 20px #172b4d22; }
.card-more-actions-menu .button { justify-content: flex-start; width: 100%; }
.card-table { max-height: none; overflow-x: auto; overflow-y: visible; }
.card-table th, .card-table td { height: 28px; padding: 2px 10px; line-height: 1.25; }
.card-table th, .card-table th.sticky, .card-table th.selection { background: var(--table-header-background, #e8f4ff); color: #303133; font-weight: 600; text-align: center; }
.card-table th.g1 { --table-header-background: #e8f4ff; }
.card-table th.g2 { --table-header-background: #f1fbe6; }
.card-table th.g3 { --table-header-background: #fff6e5; }
.card-table .selection { padding: 1px 10px; }
.success {
  color: #1d7b50;
}
.error {
  color: #b42318;
}
.empty {
  text-align: center;
  padding: 40px;
}
button:disabled {
  cursor: not-allowed;
}
@media (max-width: 600px) {
  .card-filters {
    padding: 14px;
  }
  .filter-line > input,
  .filter-line > select {
    width: 100%;
    max-width: none;
  }
  .table-tools {
    align-items: flex-start;
  }
  .card-table .sticky {
    min-width: 190px;
  }
  .details-grid {
    grid-template-columns: 1fr;
  }
  .details-grid dd {
    margin-bottom: 10px;
  }
  .pagination {
    flex-wrap: wrap;
  }
}
</style>

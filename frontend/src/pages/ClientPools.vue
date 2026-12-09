<script setup lang="ts">
import { ref } from "vue";
import DataPage from "./DataPage.vue";
import Modal from "../components/Modal.vue";
import ClientPoolCardFilters from "../components/ClientPoolCardFilters.vue";
import { request, date, type Row } from "../api/http";
import StatusBadge from "../components/StatusBadge.vue";
import UsageProgress from "../components/UsageProgress.vue";
import { cardTotalMb } from "../trafficUsage";
import { labels } from "../resources";
const cardStatus: Record<string, string> = {
  active: "已激活",
  pending: "待激活",
  pre_cancelled: "预销户",
};

const pool = ref<Row | null>(null),
  rows = ref<Row[]>([]),
  filters = ref<Record<string, string>>({}),
  applied = ref<Record<string, string>>({}),
  page = ref(1),
  total = ref(0),
  busy = ref(false),
  error = ref("");
let version = 0;
async function load() {
  const id = pool.value?.id;
  if (!id) return;
  const current = ++version;
  busy.value = true;
  error.value = "";
  try {
    const params = new URLSearchParams({
      page: String(page.value),
      size: "20",
    });
    for (const [key, value] of Object.entries(applied.value))
      if (value) params.set(key, value);
    const result = await request(`/agent-pools/${id}/cards?${params}`);
    if (current === version) {
      rows.value = result.items;
      total.value = result.total;
    }
  } catch (e) {
    if (current === version) {
      rows.value = [];
      total.value = 0;
      error.value = (e as Error).message;
    }
  } finally {
    if (current === version) busy.value = false;
  }
}
function open(row: Row) {
  pool.value = row;
  rows.value = [];
  total.value = 0;
  page.value = 1;
  filters.value = {};
  applied.value = {};
  void load();
}
function close() {
  version++;
  pool.value = null;
  busy.value = false;
}
function search() {
  applied.value = { ...filters.value };
  page.value = 1;
  void load();
}
const editor = ref<{ target: Row | null; reload: () => Promise<void> }>();
const choices = ref<Row[]>([]);
const chosen = ref<number[]>([]);
const selectedProduct = ref<Row>();
const choicePage = ref(1),
  choiceTotal = ref(0);
const term = ref(""),
  searched = ref(""),
  poolName = ref("");
const choiceFilters = ref<Record<string, string>>({}),
  appliedChoiceFilters = ref<Record<string, string>>({});
const excelInput = ref<HTMLInputElement>();
const importing = ref(false);
const importFeedback = ref("");
const importError = ref("");
const loadingChoices = ref(false),
  submitting = ref(false);
const editError = ref(""),
  success = ref("");
let choiceVersion = 0;

function openEditor(target: Row | null, reload: () => Promise<void>) {
  editor.value = { target, reload };
  chosen.value = [];
  choiceFilters.value = {};
  appliedChoiceFilters.value = {};
  importFeedback.value = importError.value = "";
  selectedProduct.value = undefined;
  term.value = searched.value = poolName.value = success.value = "";
  choicePage.value = 1;
  void loadChoices();
}

function closeEditor() {
  choiceVersion++;
  editor.value = undefined;
}

async function loadChoices() {
  if (!editor.value) return;
  const current = ++choiceVersion;
  const target = editor.value.target;
  loadingChoices.value = true;
  choices.value = [];
  editError.value = "";
  try {
    const params = new URLSearchParams({
      page: String(choicePage.value),
    });
    if (target) {
      for (const [key, value] of Object.entries(appliedChoiceFilters.value))
        if (value) params.set(key, value);
    } else {
      params.set("keyword", searched.value);
    }
    const path = target
      ? `/agent-pools/${target.id}/available-cards`
      : "/agent-pools/products";
    const result = await request(`${path}?${params}`);
    if (current !== choiceVersion) return;
    choices.value = result.items;
    choiceTotal.value = result.total;
  } catch (e) {
    if (current === choiceVersion) {
      choiceTotal.value = 0;
      editError.value = (e as Error).message;
    }
  } finally {
    if (current === choiceVersion) loadingChoices.value = false;
  }
}

function searchChoices() {
  appliedChoiceFilters.value = { ...choiceFilters.value };
  searched.value = term.value.trim();
  choicePage.value = 1;
  void loadChoices();
}

async function importExcel(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  const target = editor.value?.target;
  if (!file || !target || importing.value || submitting.value) return;

  importing.value = true;
  importError.value = importFeedback.value = "";
  try {
    const body = new FormData();
    body.append("file", file);
    const result = await request(`/agent-pools/${target.id}/import-iccids`, {
      method: "POST",
      body,
    });
    const merged = [
      ...new Set<number>([...chosen.value, ...result.data.card_ids]),
    ];
    if (merged.length > 100)
      throw new Error("每次最多选择 100 张卡，请取消部分勾选后重新导入");
    chosen.value = merged;
    importFeedback.value = `已匹配 ${result.data.card_ids.length} 张卡，请确认加入流量池。`;
  } catch (e) {
    importError.value = (e as Error).message;
  } finally {
    importing.value = false;
  }
}

async function saveEditor() {
  const active = editor.value;
  if (!active || submitting.value || loadingChoices.value || importing.value)
    return;
  const target = active.target;
  if (
    target
      ? !chosen.value.length
      : !selectedProduct.value || !poolName.value.trim()
  )
    return;
  submitting.value = true;
  editError.value = importFeedback.value = importError.value = "";
  try {
    const result = await request(
      target
        ? `/agent-pools/${target.id}/cards`
        : `/products/${selectedProduct.value!.id}/pools`,
      {
        method: "POST",
        body: JSON.stringify(
          target ? { card_ids: chosen.value } : { name: poolName.value.trim() },
        ),
      },
    );
    success.value = target
      ? `加入流量池 ${result.data.added} 张卡`
      : `已创建流量池「${result.data.name}」`;
    closeEditor();
    void active.reload();
  } catch (e) {
    editError.value = (e as Error).message;
    if (target) chosen.value = [];
  } finally {
    submitting.value = false;
  }
}
</script>

<template>
  <p class="field-hint">
    池容量和用量取自当月已有统计快照；无快照时显示为空，统计时间反映数据更新时间。
  </p>
  <p v-if="success" class="alert" role="status">{{ success }}</p>
  <DataPage>
    <template #heading-actions="{ reload }">
      <button class="button primary" @click="openEditor(null, reload)">
        新建流量池
      </button>
    </template>
    <template #row-actions="{ row, reload }">
      <button class="text-button primary" @click="open(row)">查看池内卡</button>
      <button
        v-if="row.status === '正常' && row.product_name"
        class="text-button primary"
        @click="openEditor(row, reload)"
      >
        分配卡片
      </button>
    </template>
  </DataPage>
  <Modal
    v-if="pool"
    :open="true"
    wide
    :title="`${pool.pool_name} · 池内卡`"
    @close="close"
  >
    <ClientPoolCardFilters v-model="filters" :disabled="busy" @search="search">
      <div id="client-pool-card-column-tools"></div>
    </ClientPoolCardFilters>
    <div v-if="error" class="alert error" role="alert">{{ error }}</div>
    <div class="list-table table-scroll">
      <ColumnTable
        list-key="ClientPools-1"
        tools-target="#client-pool-card-column-tools"
        class="data-table"
        ><thead>
          <tr>
            <th class="field-basic">ICCID</th>
            <th class="field-basic">手机号码</th>
            <th class="field-basic">IMSI</th>
            <th class="field-state">SIM卡状态</th>
            <th class="field-business">本月已用流量</th>
            <th class="field-state">激活时间</th>
            <th class="field-state">套餐到期时间</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in rows" :key="row.id">
            <td>{{ row.iccid }}</td>
            <td>{{ row.msisdn || "—" }}</td>
            <td>{{ row.imsi || "—" }}</td>
            <td>
              <StatusBadge
                :value="row.status"
                :label="
                  cardStatus[String(row.status)] ||
                  labels[String(row.status)] ||
                  row.status
                "
              />
            </td>
            <td>
              <UsageProgress
                :used="row.customer_used_mb"
                :total="cardTotalMb(row)"
              />
            </td>
            <td>{{ date(row.customer_activate_time) }}</td>
            <td>{{ date(row.expire_time) }}</td>
          </tr>
        </tbody>
      </ColumnTable>
    </div>
    <p v-if="!busy && !rows.length">暂无池内卡</p>
    <div class="modal-footer">
      <span>共 {{ total }} 张，第 {{ page }} 页</span
      ><button
        class="button"
        :disabled="busy || page <= 1"
        @click="
          page--;
          load();
        "
      >
        上一页</button
      ><button
        class="button"
        :disabled="busy || page * 20 >= total"
        @click="
          page++;
          load();
        "
      >
        下一页
      </button>
    </div>
  </Modal>
  <Modal
    v-if="editor"
    :open="true"
    wide
    :busy="submitting || importing"
    :title="
      editor.target ? `${editor.target.pool_name} · 分配卡片` : '新建流量池'
    "
    @close="closeEditor"
  >
    <label v-if="!editor.target" class="field">
      流量池名称
      <input v-model="poolName" maxlength="50" :disabled="submitting" />
    </label>
    <ClientPoolCardFilters
      v-if="editor.target"
      v-model="choiceFilters"
      :disabled="loadingChoices || submitting || importing"
      @search="searchChoices"
    >
      <button
        type="button"
        class="button"
        :disabled="submitting || importing"
        @click="excelInput?.click()"
      >
        {{ importing ? "导入中…" : "导入 Excel" }}
      </button>
      <input
        ref="excelInput"
        type="file"
        accept=".xls,.xlsx"
        aria-label="选择卡片 Excel 文件"
        hidden
        @change="importExcel"
      />
    </ClientPoolCardFilters>
    <form v-else class="list-filters" @submit.prevent="searchChoices">
      <label class="field">
        套餐名称
        <input v-model="term" maxlength="100" :disabled="submitting" />
      </label>
      <button class="button" :disabled="loadingChoices || submitting">
        查询
      </button>
    </form>
    <p v-if="editor.target" class="field-hint">
      只显示本客户名下、同套餐同容量、尚未入池的卡片。Excel 须包含 ICCID
      列，卡号使用文本格式，每次最多 100 张。
    </p>
    <div v-if="importError" class="alert error" role="alert">
      {{ importError }}
    </div>
    <p v-if="importFeedback" class="field-hint" role="status">
      {{ importFeedback }}
    </p>
    <div v-if="editError" class="alert error" role="alert">{{ editError }}</div>
    <p v-if="loadingChoices">加载中…</p>
    <p v-else-if="!choices.length && !editError">
      {{ editor.target ? "暂无可分配卡片" : "暂无可用套餐" }}
    </p>
    <div v-else-if="choices.length" class="list-table table-scroll">
      <table class="data-table">
        <thead>
          <tr v-if="editor.target">
            <th>选择</th>
            <th>ICCID</th>
            <th>手机号码</th>
            <th>IMSI</th>
          </tr>
          <tr v-else>
            <th>选择</th>
            <th>套餐</th>
            <th>单卡容量</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in choices" :key="row.id">
            <template v-if="editor.target">
              <td>
                <input
                  v-model="chosen"
                  type="checkbox"
                  :value="row.id"
                  :aria-label="`选择卡片 ${row.iccid}`"
                  :disabled="
                    submitting ||
                    importing ||
                    (chosen.length >= 100 && !chosen.includes(row.id))
                  "
                />
              </td>
              <td>{{ row.iccid }}</td>
              <td>{{ row.msisdn || "—" }}</td>
              <td>{{ row.imsi || "—" }}</td>
            </template>
            <template v-else>
              <td>
                <input
                  v-model="selectedProduct"
                  type="radio"
                  name="pool-product"
                  :value="row"
                  :aria-label="`选择套餐 ${row.name}`"
                  :disabled="submitting"
                />
              </td>
              <td>{{ row.name }}</td>
              <td>
                {{ row.package_capacity }} {{ row.capacity_unit || "MB" }}
              </td>
            </template>
          </tr>
        </tbody>
      </table>
    </div>
    <div class="modal-footer">
      <span>共 {{ choiceTotal }} 条，第 {{ choicePage }} 页</span>
      <button
        class="button"
        :disabled="loadingChoices || submitting || importing || choicePage <= 1"
        @click="
          choicePage--;
          loadChoices();
        "
      >
        上一页
      </button>
      <button
        class="button"
        :disabled="
          loadingChoices ||
          submitting ||
          importing ||
          choicePage * 20 >= choiceTotal
        "
        @click="
          choicePage++;
          loadChoices();
        "
      >
        下一页
      </button>
      <span v-if="editor.target">已选 {{ chosen.length }} 张</span>
      <span v-else-if="selectedProduct">已选 {{ selectedProduct.name }}</span>
      <button
        class="button primary"
        :disabled="
          loadingChoices ||
          submitting ||
          importing ||
          (editor.target
            ? !chosen.length
            : !selectedProduct || !poolName.trim())
        "
        @click="saveEditor"
      >
        {{ editor.target ? "确认加入流量池" : "创建流量池" }}
      </button>
    </div>
  </Modal>
</template>

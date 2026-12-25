<script setup lang="ts">
import { isStatusField } from "../status";
import StatusBadge from "../components/StatusBadge.vue";
import { computed, onBeforeUnmount, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { request, date, money, type Row } from "../api/http";
import { useSession } from "../stores/session";
import CardPeriodEdit from "../components/CardPeriodEdit.vue";
import DataPage from "./DataPage.vue";
import Modal from "../components/Modal.vue";
import InventoryBatchDetails from "../components/InventoryBatchDetails.vue";
import CarrierProductPricing from "../components/CarrierProductPricing.vue";
import ManualCarrierRefresh from "../components/ManualCarrierRefresh.vue";

const route = useRoute(),
  router = useRouter(),
  session = useSession();
const visible = computed(
  () => session.actor === "admin" && session.can("sim-card-inventories"),
);
const history = computed(() => route.query.scope === "history");
const canCreate = computed(
  () => visible.value && session.can("sim-card-inventories", "create"),
);
const canEditDates = computed(() => visible.value && session.can("cards", "edit"));
const canQuery = computed(
  () => visible.value && session.can("carrier-accounts", "edit"),
);
const canSync = computed(
  () =>
    canQuery.value &&
    session.can("cards", "edit") &&
    session.can("sim-card-inventories", "edit"),
);
const manualCards = ref<Row[] | null>(null);
let refreshManualList: (() => Promise<void>) | undefined;
function canSelectCard(row: Row) {
  return (
    canQuery.value &&
    (["移动", "中国移动", "电信", "中国电信"].includes(row.carrier_type) ||
      row.account_type === "第三方API") &&
    !!row.iccid &&
    !!row.carrier_account_id &&
    (row.account_type == null ||
      ["运营商API", "第三方API"].includes(row.account_type)) &&
    (row.api_enabled == null || Number(row.api_enabled) === 1) &&
    (row.account_status == null || Number(row.account_status) === 1)
  );
}
function openManual(cards: Row[], refresh: () => Promise<void>) {
  manualCards.value = cards.map((card) => ({ ...card }));
  refreshManualList = refresh;
}
const version = ref(0),
  error = ref(""),
  notice = ref("");
const editing = ref(false),
  busy = ref(false),
  formError = ref(""),
  form = ref<Row>({});
const suppliers = ref<Row[]>([]),
  accounts = ref<Row[]>([]),
  products = ref<Row[]>([]);
const materials = ref<string[]>([]),
  materialSizes = ref<Record<string, string[]>>({}),
  tiers = ref<Row[]>([]);
const validation = ref<Row | null>(null),
  fileName = ref("");
const stockDetail = ref<Row | null>(null),
  detailBusy = ref(false);
const sizeOptions = computed(
  () => materialSizes.value[form.value.card_material] || [],
);
const tierOptions = computed(() =>
  tiers.value.filter(
    (t) =>
      Number(t.carrier_product_id ?? t.binding_product_id) ===
        Number(form.value.carrier_product_id) &&
      Number(t.carrier_account_id) === Number(form.value.carrier_account_id),
  ),
);
watch(
  () => form.value.card_material,
  () => {
    form.value.card_size = "";
  },
);
watch(
  () => form.value.carrier_product_id,
  () => {
    form.value.carrier_product_tier_id = "";
  },
);
watch(
  form,
  () => {
    validation.value = null;
  },
  { deep: true },
);
async function openStockDetail(row: Row) {
  if (detailBusy.value) return;
  detailBusy.value = true;
  error.value = "";
  try {
    stockDetail.value = (await request(`/sim-card-inventories/${row.id}`)).data;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    detailBusy.value = false;
  }
}
const detailFields: [string, string][] = [
  ["batch_no", "入库批次"],
  ["status", "库存状态"],
  ["inbound_time", "入库时间"],
  ["outbound_batch_no", "出库批次"],
  ["order_no", "关联订单"],
  ["customer_name", "收货客户"],
  ["outbound_time", "出库时间"],
  ["delivery_method", "交付方式"],
  ["express_company", "快递公司"],
  ["tracking_no", "快递单号"],
  ["iccid", "ICCID"],
  ["msisdn", "手机号码"],
  ["imsi", "IMSI"],
  ["card_material", "卡片材质"],
  ["card_size", "卡片尺寸"],
  ["supplier_name", "供应商"],
  ["carrier_account_name", "运营商账户"],
  ["product_name", "运营商套餐"],
  ["billing_mode", "计费模式"],
  ["service_cycle", "服务周期"],
  ["flow_attribute", "流量属性"],
  ["tier_period_count", "资费周期数"],
  ["tier_price", "入库资费价格（元）"],
  ["tier_function_fee_snapshot", "入库功能费（元/周期）"],
  ["tier_overspeed_fee_snapshot", "入库超额资费（元）"],
  ["tier_overspeed_unit_snapshot", "入库超额资费单位"],
  ["cycle_quantity", "周期数量"],
  ["apn_params", "APN参数"],
  ["other_services", "其他服务"],
  ["open_date", "运营商开卡时间"],
  ["carrier_expire_time", "供应商到期时间"],
  ["customer_open_card_date", "客户开通时间"],
  ["expire_time", "客户周期结束时间"],
  ["silence_period", "运营商沉默期（月）"],
  ["test_months", "运营商测试期（月）"],
  ["test_traffic", "测试流量（MB）"],
  ["card_price", "卡板单价（元/张）"],
  ["total_card_price", "批次卡板总金额（元）"],
  ["remarks", "备注"],
];
const productName = ref(""),
  productMode = ref("预付");
const accountOptions = computed(() =>
  accounts.value.filter(
    (a) => Number(a.supplier_id) === Number(form.value.supplier_id),
  ),
);
const productOptions = computed(() =>
  products.value.filter(
    (p) =>
      (p.carrier_account_id == null ||
        Number(p.carrier_account_id) ===
          Number(form.value.carrier_account_id)) &&
      (p.binding_account_id == null ||
        Number(p.binding_account_id) === Number(form.value.carrier_account_id)),
  ),
);
const pricing = ref<Row | null>(null);
const canConfigure = computed(() => session.can("carrier-accounts") && session.can("carrier-accounts", "edit"));
const selectedProduct = computed(() =>
  productOptions.value.find(
    (p) => Number(p.id) === Number(form.value.carrier_product_id),
  ),
);
watch(
  () => form.value.supplier_id,
  () => {
    form.value.carrier_account_id = "";
    form.value.carrier_product_id = "";
  },
);
watch(
  () => form.value.carrier_account_id,
  () => {
    form.value.carrier_product_id = "";
    productName.value = "";
  },
);
let generation = 0;
onBeforeUnmount(() => {
  generation++;
});
async function options() {
  const result = await request("/sim-card-inventories/form-options");
  suppliers.value = result.data.suppliers;
  accounts.value = result.data.accounts;
  products.value = result.data.products;
  materials.value = result.data.materials || [];
  materialSizes.value = result.data.material_sizes || {};
  tiers.value = result.data.tiers || [];
}
function openPricing() {
  if (!canConfigure.value || !selectedProduct.value?.binding_id) return;
  pricing.value = { id: selectedProduct.value.binding_id, account: form.value.carrier_account_id, name: selectedProduct.value.name };
}
async function pricingSaved() {
  validation.value = null;
  try {
    await options();
    if (!selectedProduct.value) form.value.carrier_product_id = "";
    if (!tierOptions.value.some(t => Number(t.id) === Number(form.value.carrier_product_tier_id)))
      form.value.carrier_product_tier_id = "";
  } catch (e) {
    formError.value = (e as Error).message;
  }
}
async function openInbound() {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  formError.value = "";
  try {
    await options();
    form.value = {
      supplier_id: "",
      carrier_account_id: "",
      carrier_product_id: "",
      open_card_date: new Date().toLocaleDateString("sv-SE"),
      card_price: "",
      total_card_price: "",
      card_material: "",
      card_size: "",
      carrier_product_tier_id: "",
      cycle_quantity: 1,
      apn_params: "",
      other_services: "",
      overspeed_stop: false,
      silence_period: "",
      test_enabled: false,
      test_days: 3,
      test_traffic: 6,
      card_text: "",
      remarks: "",
    };
    productName.value = "";
    productMode.value = "预付";
    fileName.value = "";
    validation.value = null;
    editing.value = true;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function addProduct() {
  if (busy.value || !productName.value.trim() || !form.value.carrier_account_id)
    return;
  busy.value = true;
  formError.value = "";
  try {
    const result = await request("/sim-card-inventories/products", {
      method: "POST",
      body: JSON.stringify({
        supplier_id: Number(form.value.supplier_id),
        carrier_account_id: Number(form.value.carrier_account_id),
        name: productName.value,
        billing_mode: productMode.value,
      }),
    });
    await options();
    form.value.carrier_product_id = result.data.id;
    productName.value = "";
    openPricing();
  } catch (e) {
    formError.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function readFile(event: Event) {
  const input = event.target as HTMLInputElement,
    file = input.files?.[0];
  if (!file || busy.value) return;
  busy.value = true;
  formError.value = "";
  validation.value = null;
  try {
    let text: string;
    if (/\.(xlsx|xls)$/i.test(file.name)) {
      if (file.size > 2_000_000) throw new Error("Excel 文件不能超过2MB");
      const data = new FormData();
      data.append("file", file);
      text = (
        await request("/sim-card-inventories/parse-excel", {
          method: "POST",
          body: data,
        })
      ).data.card_text;
    } else {
      if (!/\.(csv|txt|tsv)$/i.test(file.name) || file.size > 100000)
        throw new Error(
          "请选择 Excel（2MB以内）或 CSV / TXT / TSV（100KB以内）文件",
        );
      text = await file.text();
    }
    form.value.card_text = text;
    fileName.value = file.name;
  } catch (e) {
    formError.value = (e as Error).message;
  } finally {
    busy.value = false;
    input.value = "";
  }
}
async function inbound(validateOnly = false) {
  if (busy.value) return;
  busy.value = true;
  formError.value = "";
  try {
    const payload = {
      ...form.value,
      supplier_id: Number(form.value.supplier_id),
      carrier_account_id: Number(form.value.carrier_account_id),
      carrier_product_id: Number(form.value.carrier_product_id),
      validate_only: validateOnly,
      test_days: form.value.test_enabled ? form.value.test_days : null,
      test_traffic: form.value.test_enabled ? 6 : null,
    };
    const result = await request("/sim-card-inventories/inbound", {
      method: "POST",
      body: JSON.stringify(payload),
    });
    if (validateOnly) {
      validation.value = result.data;
      return;
    }
    notice.value = `入库成功 ${result.data.success} 张，重复跳过 ${result.data.duplicates} 张${result.data.batch_no ? `；批次 ${result.data.batch_no}` : "；未创建新批次"}。可在库存列表查询运营商详情并写入本地。`;
    editing.value = false;
    version.value++;
  } catch (e) {
    formError.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
const batchesOpen = ref(false),
  batchesBusy = ref(false),
  batchesError = ref("");
const batches = ref<Row[]>([]),
  batchesTotal = ref(0),
  batchesPage = ref(1),
  batchKeyword = ref(""),
  batchStatus = ref(""),
  batchDetailId = ref<number | null>(null);
let batchVersion = 0;
async function loadBatches() {
  const token = ++batchVersion;
  batchesBusy.value = true;
  batchesError.value = "";
  try {
    const result = await request(
      `/inventory-batches?page=${batchesPage.value}&size=20&keyword=${encodeURIComponent(batchKeyword.value.trim())}&status=${encodeURIComponent(batchStatus.value)}`,
    );
    if (token !== batchVersion) return;
    batches.value = result.items;
    batchesTotal.value = result.total;
  } catch (e) {
    if (token === batchVersion) batchesError.value = (e as Error).message;
  } finally {
    if (token === batchVersion) batchesBusy.value = false;
  }
}
function showBatches() {
  batchesOpen.value = true;
  batchesPage.value = 1;
  batchKeyword.value = "";
  batchStatus.value = "";
  void loadBatches();
}
function showBatch(row: Row) {
  batchesOpen.value = false;
  batchDetailId.value = null;
  void router.push({
    path: "/admin/sim-card-inventories",
    query: { batch_id: row.id, batch_no: row.batch_no, scope: "history" },
  });
}
const selected = ref<Row | null>(null),
  querying = ref(false),
  queryError = ref(""),
  result = ref<Row | null>(null);
const errorNames: Record<string, string> = {
  identity: "三码查询",
  basic: "基本信息",
  status: "状态查询",
  usage: "流量查询",
};
const fieldNames: Record<string, string> = {
  msisdn: "手机号码",
  imsi: "IMSI",
  open_date: "开卡日期",
  activate_time: "首次激活时间",
  carrier_card_status: "运营商卡状态",
  carrier_status_code: "运营商状态码",
  carrier_status_changed_at: "状态变更时间",
  flow_used: "当月运营商用量（MB）",
  unit: "流量单位",
};
function openQuery(row: Row) {
  manualCards.value = [{ ...row }];
  refreshManualList = async () => {
    version.value++;
  };
}
async function runQuery(sync: boolean) {
  if (!selected.value || querying.value) return;
  querying.value = true;
  queryError.value = "";
  result.value = null;
  const token = generation;
  try {
    const response = await request(
      `/cmcc/accounts/${selected.value.carrier_account_id}/query`,
      {
        method: "POST",
        body: JSON.stringify({
          iccid: selected.value.iccid,
          query: "details",
          sync,
        }),
      },
    );
    if (token !== generation) return;
    result.value = response.data;
    if (response.data.synced) version.value++;
  } catch (e) {
    if (token === generation) queryError.value = (e as Error).message;
  } finally {
    if (token === generation) querying.value = false;
  }
}
</script>

<template>
  <template v-if="visible">
    <div class="inventory-guide panel">
      <details class="inventory-help"><summary>使用说明</summary>
      <p>
        供应商卡片在此批量入库，生成独立入库批次。销售订单记录客户向平台采购；订单创建不会自动生成库存。
      </p>
      <p>
        入库后可勾选卡片，点击“手动获取供应商信息”查询账户支持的资料、状态、流量和套餐等信息，并选择写入本地。接口未提供的字段保留本地维护值；刷新列表只读取本地记录。
      </p>
      <p>支持已启用 API 的移动、电信及已接入的第三方账户，任务在服务器持续执行。</p>
      <p class="muted">{{ history ? "收发历史保留全部入库记录及后续交付信息；已出库卡片不计入当前库存。" : "当前库存仅展示尚未交付、仍由平台持有的卡片。已交付卡请到收发历史或卡号划拨查询。" }}</p>
      </details>
      <div class="row-actions">
        <RouterLink
          class="button"
          :class="{ primary: !history }"
          :to="{
            path: '/admin/sim-card-inventories',
            query: { ...route.query, scope: 'stock' },
          }"
          >当前库存</RouterLink
        >
        <RouterLink
          class="button"
          :class="{ primary: history }"
          :to="{
            path: '/admin/sim-card-inventories',
            query: { ...route.query, scope: 'history' },
          }"
          >收发历史</RouterLink
        >
        <button class="button" @click="showBatches">查看入库批次</button>
        <RouterLink
          v-if="route.query.batch_id"
          class="button"
          :to="{
            path: '/admin/sim-card-inventories',
            query: { scope: history ? 'history' : 'stock' },
          }"
          >清除批次筛选</RouterLink
        >
      </div>
      <div v-if="error" class="alert error" role="alert">{{ error }}</div>
      <div v-if="notice" class="alert" role="status">{{ notice }}</div>
    </div>
    <DataPage
      :key="`${version}-${route.query.batch_id || ''}-${history}`"
      :external-editor="canCreate"
      external-create-only
      :selectable="canEditDates ? (row) => !!row.iccid : canQuery && !history ? canSelectCard : undefined"
      @create="openInbound"
    >
      <template
        v-if="canEditDates || (canQuery && !history)"
        #table-actions="{ selected: cards, busy: loading, refresh }"
      >
        <div class="form-actions manual-actions">
          <CardPeriodEdit v-if="canEditDates" :iccids="cards.map(row => row.iccid)" :disabled="loading"
            @changed="async (message) => { await refresh(); notice = message; }" />
          <button v-if="canQuery && !history"
            class="button primary"
            :disabled="loading || !cards.length || !cards.every(canSelectCard)"
            @click="openManual(cards, refresh)"
          >
            手动获取供应商信息（{{ cards.length }}）
          </button>
        </div>
      </template>
      <template #row-actions="{ row }">
        <button
          class="text-button"
          :disabled="detailBusy"
          @click="openStockDetail(row)"
        >
          入库详情
        </button>
        <button
          v-if="!history && canSelectCard(row)"
          class="text-button"
          @click="openQuery(row)"
        >
          运营商详情
        </button>
      </template>
    </DataPage>
    <ManualCarrierRefresh
      v-if="manualCards"
      :cards="manualCards"
      :can-sync="canSync"
      @close="manualCards = null"
      @changed="refreshManualList?.()"
    />
    <Modal
      :open="editing"
      title="批量入库"
      wide
      :busy="busy"
      @close="editing = false"
    >
      <template #actions="{ formId }">
        <div class="form-actions">
          <button
            class="button modal-dismiss"
            type="button"
            :disabled="busy"
            @click="editing = false"
            :form="`${formId}-1`"
          >
            取消
          </button>
          <button
            class="button"
            type="button"
            :disabled="busy"
            @click="inbound(true)"
            :form="`${formId}-1`"
          >
            仅校验
          </button>
          <button
            class="button primary"
            type="submit"
            :disabled="busy"
            :form="`${formId}-1`"
          >
            {{ busy ? "正在处理…" : "确认入库" }}
          </button>
        </div>
      </template>
      <template #default="{ formId }">
        <form @submit.prevent="inbound(false)" :id="`${formId}-1`">
          <fieldset :disabled="busy" class="inbound-fields">
            <h3>卡号信息</h3>
            <label class="field"
              ><span>卡片数据 *（每批最多500张）</span>
              <textarea
                v-model="form.card_text"
                required
                rows="5"
                maxlength="100000"
                placeholder="输入 ICCID / 手机号码 / IMSI；支持空格、逗号、分号、顿号和换行。Excel 可复制四列：卡号、手机号码、IMSI、开卡日期。"
              />
              <small
                >同批使用同一种卡号类型。号码按文本保存，不能使用科学计数法；多列使用
                Tab 或逗号分隔，可带表头，日期用 YYYY-MM-DD。</small
              >
            </label>
            <label class="field"
              ><span>上传 Excel 文件</span
              ><input
                type="file"
                accept=".xlsx,.xls,.csv,.txt,.tsv"
                @change="readFile"
              />
              <small>{{
                fileName
                  ? `已读取：${fileName}，内容已填入上方卡片数据。`
                  : "支持 .xlsx / .xls（首个工作表，最多4列），以及 CSV / TXT / TSV。文件读取后可在上方核对。"
              }}</small>
            </label>
            <h3>物料属性</h3>
            <div class="form-grid">
              <label class="field"
                ><span>卡片材质 *</span
                ><select v-model="form.card_material" required>
                  <option value="" disabled>请选择卡片材质</option>
                  <option v-for="m in materials" :key="m" :value="m">
                    {{ m }}
                  </option>
                </select></label
              >
              <label class="field"
                ><span>卡片尺寸 *</span
                ><select
                  v-model="form.card_size"
                  required
                  :disabled="busy || !sizeOptions.length"
                >
                  <option value="" disabled>请先选择材质，再选择尺寸</option>
                  <option v-for="z in sizeOptions" :key="z" :value="z">
                    {{ z }}
                  </option>
                </select></label
              >
            </div>
            <h3>运营商属性</h3>
            <div class="form-grid">
              <label class="field"
                ><span>供应商 *</span
                ><select v-model="form.supplier_id" required>
                  <option value="" disabled>请选择供应商</option>
                  <option v-for="s in suppliers" :key="s.id" :value="s.id">
                    {{ s.name }}
                  </option>
                </select></label
              >
              <label class="field"
                ><span>运营商账户 *</span
                ><select
                  v-model="form.carrier_account_id"
                  required
                  :disabled="busy || !form.supplier_id"
                >
                  <option value="" disabled>请选择运营商账户</option>
                  <option v-for="a in accountOptions" :key="a.id" :value="a.id">
                    {{ a.name }} · {{ a.carrier_type }}
                  </option>
                </select></label
              >
            </div>
            <h3>套餐属性</h3>
            <div class="form-grid">
              <label class="field"
                ><span>运营商套餐 *</span
                ><select
                  v-model="form.carrier_product_id"
                  required
                  :disabled="busy || !form.carrier_account_id"
                >
                  <option value="" disabled>请选择运营商套餐</option>
                  <option
                    v-for="p in productOptions"
                    :key="`${p.id}-${p.binding_account_id}`"
                    :value="p.id"
                  >
                    {{ p.name }} · {{ p.billing_mode }}
                  </option>
                </select></label
              >
              <label class="field"
                ><span>计费模式</span
                ><input
                  :value="selectedProduct?.billing_mode || ''"
                  readonly
                  placeholder="选择运营商套餐后自动带出"
              /></label>
              <div class="field"><label class="field"
                ><span>运营商资费</span
                ><select
                  v-model="form.carrier_product_tier_id"
                  :disabled="busy || !form.carrier_product_id"
                >
                  <option value="">请选择（选填）</option>
                  <option v-for="t in tierOptions" :key="t.id" :value="t.id">
                    {{ t.period_count }}周期 · ¥{{ money(t.price) }}
                  </option>
                </select></label>
                <button v-if="canConfigure && selectedProduct" type="button" class="button primary" :disabled="busy" @click="openPricing">配置套餐与资费</button>
                <small v-if="selectedProduct && !tierOptions.length">当前套餐暂无资费档位，可先配置后再选择。</small>
              </div>
              <label class="field"
                ><span>服务周期</span
                ><input
                  :value="
                    selectedProduct
                      ? `${selectedProduct.service_cycle_value ?? 1}${selectedProduct.service_cycle_type || '自然月'}`
                      : ''
                  "
                  readonly
                  placeholder="选择运营商套餐后自动带出"
              /></label>
              <label class="field"
                ><span>流量属性</span
                ><input
                  :value="
                    selectedProduct
                      ? selectedProduct.flow_attribute || '通用流量'
                      : ''
                  "
                  readonly
                  placeholder="选择运营商套餐后自动带出"
              /></label>
              <label class="field"
                ><span>周期数量</span
                ><input
                  v-model="form.cycle_quantity"
                  type="number"
                  min="1"
                  max="10000"
                  step="1"
                  required
              /></label>
              <label class="field"
                ><span>APN参数</span
                ><input
                  v-model="form.apn_params"
                  maxlength="500"
                  placeholder="选填"
              /></label>
              <label class="field"
                ><span>其他服务</span
                ><input
                  v-model="form.other_services"
                  maxlength="500"
                  placeholder="选填"
              /></label>
              <label class="field inbound-switch"
                ><span>超套停</span
                ><span
                  ><input
                    v-model="form.overspeed_stop"
                    type="checkbox"
                    role="switch"
                  />
                  {{ form.overspeed_stop ? "启用" : "关闭" }}</span
                ></label
              >
            </div>
            <details v-if="form.carrier_account_id" class="inventory-product">
              <summary>维护本账户的运营商套餐</summary>
              <p>新增账户专属套餐后可继续配置资费，也可在运营商账户中维护。</p>
              <div class="form-grid">
                <label class="field"
                  ><span>套餐名称</span
                  ><input v-model="productName" maxlength="200" /></label
                ><label class="field"
                  ><span>套餐计费模式</span
                  ><select v-model="productMode">
                    <option>预付</option>
                    <option>后付</option>
                  </select></label
                >
              </div>
              <button
                class="button"
                type="button"
                :disabled="busy || !productName.trim()"
                @click="addProduct"
              >
                创建运营商套餐
              </button>
            </details>
            <h3>沉默期属性</h3>
            <div class="form-grid">
              <label class="field"
                ><span>开卡日期</span
                ><input v-model="form.open_card_date" type="date" /><small
                  >选填，默认当天；每卡附带的开卡时间优先。</small
                ></label
              >
              <label class="field"
                ><span>运营商沉默期（月）</span
                ><input
                  v-model="form.silence_period"
                  type="number"
                  min="0"
                  max="1200"
                  step="1"
                  placeholder="选填"
              /></label>
            </div>
            <h3>测试功能</h3>
            <div class="form-grid">
              <label class="field inbound-switch"
                ><span>测试功能</span
                ><span
                  ><input
                    v-model="form.test_enabled"
                    type="checkbox"
                    role="switch"
                  />
                  {{ form.test_enabled ? "是" : "否" }}</span
                ></label
              >
              <label v-if="form.test_enabled" class="field"
                ><span>测试月份 *</span
                ><input
                  v-model="form.test_days"
                  type="number"
                  min="0"
                  max="365"
                  step="1"
                  required
              /></label>
              <label v-if="form.test_enabled" class="field"
                ><span>测试流量（MB）</span><input value="6" readonly /><small
                  >按原项目规则固定为6MB。</small
                ></label
              >
            </div>
            <h3>卡板费用</h3>
            <div class="form-grid">
              <label class="field"
                ><span>卡板单价（元/张）</span
                ><input
                  v-model="form.card_price"
                  type="number"
                  min="0"
                  max="9999999999.99"
                  step="0.01"
                  placeholder="选填"
              /></label>
              <label class="field"
                ><span>卡板总金额（元）</span
                ><input
                  v-model="form.total_card_price"
                  type="number"
                  min="0"
                  max="9999999999.99"
                  step="0.01"
                  placeholder="留空按单价 × 实际新增张数计算"
                /><small
                  >可手工维护整批总金额；重复卡不计入自动计算张数。</small
                ></label
              >
            </div>
            <h3>其他属性</h3>
            <label class="field"
              ><span>备注</span
              ><textarea
                v-model="form.remarks"
                maxlength="500"
                rows="2"
                placeholder="选填"
              />
            </label>
          </fieldset>
          <div v-if="formError" class="alert error" role="alert">
            {{ formError }}
          </div>
          <div v-if="validation" class="alert" role="status">
            校验完成：共 {{ validation.total }} 张，可入库
            {{ validation.success }} 张，重复跳过
            {{ validation.duplicates }} 张。尚未写入库存。
            <details v-if="validation.duplicate_iccids?.length">
              <summary>查看已存在卡号</summary>
              <p class="card-numbers">
                {{ validation.duplicate_iccids.join("、") }}
              </p>
            </details>
          </div>
        </form>
      </template>
    </Modal>
    <CarrierProductPricing v-if="pricing && editing"
      :endpoint="`/carrier-accounts/${pricing.account}/products/${pricing.id}`"
      :name="pricing.name" binding @close="pricing = null" @saved="pricingSaved" />
    <Modal
      :open="!!stockDetail"
      title="库存卡入库详情"
      wide
      @close="stockDetail = null"
    >
      <div v-if="stockDetail" class="form-grid stock-detail">
        <div v-for="[key, label] in detailFields" :key="key" class="field">
          <span>{{ label }}</span
          ><strong>{{
            ["inbound_time", "outbound_time", "open_date", "customer_open_card_date", "expire_time", "carrier_expire_time"].includes(key)
              ? date(stockDetail[key])
              : (stockDetail[key] ?? "—")
          }}</strong>
        </div>
        <div class="field">
          <span>超套停</span
          ><strong>{{ stockDetail.overspeed_stop ? "启用" : "关闭" }}</strong>
        </div>
        <div class="field">
          <span>测试功能</span
          ><strong>{{ stockDetail.test_enabled ? "是" : "否" }}</strong>
        </div>
      </div>
    </Modal>
    <Modal :open="batchesOpen" title="入库批次" wide @close="batchesOpen = false">
      <form
        class="list-filters"
        @submit.prevent="
          batchesPage = 1;
          loadBatches();
        "
      >
        <label class="field"
          ><span>批次号搜索</span
          ><input v-model="batchKeyword" maxlength="100" /></label
        ><label class="field"
          ><span>批次状态筛选</span
          ><select v-model="batchStatus">
            <option value="">全部</option>
            <option>待处理</option>
            <option>处理中</option>
            <option>成功</option>
            <option>失败</option>
          </select></label
        ><button class="button" :disabled="batchesBusy">搜索批次</button>
      </form>
      <div v-if="batchesError" class="alert error" role="alert">
        {{ batchesError
        }}<button class="text-button" @click="loadBatches">重试</button>
      </div>
      <p v-if="batchesBusy">正在读取批次…</p>
      <div v-else class="list-table table-wrap">
        <ColumnTable list-key="Inventory-1">
          <thead>
            <tr>
              <th class="field-basic">批次号</th>
              <th class="field-business">供应商 / 账户</th>
              <th class="field-business">运营商套餐</th>
              <th class="field-basic">入库成功数量</th>
              <th class="field-basic">当前在库</th>
              <th class="field-basic">累计出库</th>
              <th class="field-finance">卡板总金额</th>
              <th class="field-state">入库人 / 时间</th>
              <th class="field-state">状态</th>
              <th class="table-actions-heading">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="b in batches" :key="b.id">
              <td>
                <button class="record-link" @click="showBatch(b)">
                  {{ b.batch_no }}
                </button>
              </td>
              <td>{{ b.supplier_name }} / {{ b.carrier_account_name }}</td>
              <td>{{ b.product_name }}</td>
              <td>{{ b.success_count }}</td>
              <td>{{ b.in_stock_count }}</td>
              <td>{{ b.outbound_count }}</td>
              <td>¥{{ money(b.total_card_price) }}</td>
              <td>{{ b.operator }} / {{ date(b.created_at) }}</td>
              <td><StatusBadge :value="b.status" /></td>
              <td class="table-actions">
                <div class="row-actions">
                  <button
                    class="button small"
                    @click="batchDetailId = Number(b.id)"
                  >
                    批次详情
                  </button>
                </div>
              </td>
            </tr>
            <tr v-if="!batches.length">
              <td colspan="10">暂无入库批次</td>
            </tr>
          </tbody>
        </ColumnTable>
      </div>
      <div class="pagination">
        <span>共 {{ batchesTotal }} 批，第 {{ batchesPage }} 页</span>
        <div>
          <button
            class="button"
            :disabled="batchesBusy || batchesPage <= 1"
            @click="
              batchesPage--;
              loadBatches();
            "
          >
            上一页</button
          ><button
            class="button"
            :disabled="batchesBusy || batchesPage * 20 >= batchesTotal"
            @click="
              batchesPage++;
              loadBatches();
            "
          >
            下一页
          </button>
        </div>
      </div>
    </Modal>
    <InventoryBatchDetails
      v-if="batchDetailId"
      :id="batchDetailId"
      @close="batchDetailId = null"
      @changed="loadBatches"
      @cards="showBatch"
    />
    <Modal
      :open="!!selected"
      title="运营商卡片详情"
      wide
      :busy="querying"
      @close="selected = null"
    >
      <template #actions>
        <div class="form-actions">
          <button class="button" :disabled="querying" @click="runQuery(false)">
            仅查询预览</button
          ><button
            v-if="canSync"
            class="button primary"
            :disabled="querying"
            @click="runQuery(true)"
          >
            查询并写入本地
          </button>
        </div>
      </template>
      <template #default>
        <p>
          ICCID：{{ selected?.iccid }}；账户：{{ selected?.carrier_account_name }}
        </p>
        <p>
          分别查询三码、基本信息、卡状态和当月流量。各项独立报告失败；写入时只更新成功返回的字段，不改变库存归属和业务状态。
        </p>

        <p v-if="querying" role="status">正在请求中国移动接口，请稍候…</p>
        <div v-if="queryError" class="alert error" role="alert">
          {{ queryError }}
        </div>
        <template v-if="result">
          <div class="alert" role="status">
            {{
              result.complete
                ? "各项查询已完成。"
                : "部分查询失败，成功返回的字段如下。"
            }}{{
              result.synced ? "已写入本地卡片及库存记录。" : "未写入本地数据。"
            }}
          </div>
          <div
            v-for="(message, field) in result.errors"
            :key="field"
            class="alert error"
          >
            {{ errorNames[String(field)] || field }}：{{ message }}
          </div>
          <dl class="detail-grid">
            <template v-for="(value, field) in result.reading" :key="field"
              ><div>
                <dt>{{ fieldNames[String(field)] || field }}</dt>
                <dd>
                  <StatusBadge
                    v-if="isStatusField(String(field))"
                    :value="value"
                  /><template v-else>{{
                    value == null ? "—" : String(value).replace("T", " ")
                  }}</template>
                </dd>
              </div></template
            >
          </dl>
        </template>
      </template>
    </Modal>
  </template>
  <div v-else class="alert error">暂无库存卡查看权限。</div>
</template>

<style scoped>
.manual-actions {
  justify-content: flex-start;
  flex-wrap: wrap;
  padding-bottom: 14px;
}
.inbound-fields {
  border: 0;
  padding: 0;
  margin: 0;
  min-width: 0;
}
.inbound-fields h3 {
  color: var(--primary, #2563eb);
  font-size: 14px;
  border-bottom: 1px solid var(--border, #e5e7eb);
  padding-bottom: 10px;
  margin: 24px 0 16px;
}
.inbound-fields h3:first-child {
  margin-top: 0;
}
.inbound-switch input {
  width: auto;
  min-height: auto;
  margin-right: 8px;
}
.card-numbers,
.stock-detail strong {
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}
.stock-detail strong {
  font-size: 14px;
  font-weight: 500;
}

.inventory-guide {
  padding: 5px 12px;
  margin-bottom: 6px;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 12px;
}
.inventory-help summary { cursor: pointer; color: #087f73; }
.inventory-help[open] { flex-basis: 100%; }
.inventory-guide .button { min-height: 28px; height: 28px; padding: 3px 10px; }
.inventory-guide p {
  margin: 0 0 10px;
  color: var(--text-muted);
  line-height: 1.7;
}
.inventory-product {
  margin: 16px 0;
  padding: 12px;
  border: 1px solid var(--border);
  border-radius: 10px;
}
.inventory-product summary {
  cursor: pointer;
}
.row-actions {
  flex-wrap: wrap;
}
.field {
  margin-bottom: 12px;
}
</style>

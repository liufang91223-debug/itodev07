<script setup lang="ts">
import StatusBadge from "./StatusBadge.vue";
import { computed, onActivated, onDeactivated, onMounted, onBeforeUnmount, ref } from "vue";
import { request, date, type Row } from "../api/http";
import { useSession } from "../stores/session";
import Modal from "./Modal.vue";
const props = defineProps<{ account: Row; cards?: Row[] }>();
const emit = defineEmits<{ close: []; changed: [] }>();
const session = useSession();
const base = `/carrier-accounts/${props.account.id}/queries`;
const names: Record<string, string> = {
  info: "卡号基本信息",
  status: "卡状态",
  imei: "设备IMEI号",
  usage: "当月流量",
  both: "流量与卡状态",
  details: "卡资料、状态、流量及可用套餐信息",
  package: "运营商套餐信息",
  group: "运营商群组",
  status_incremental: "移动状态增量及缺失补查",
  apn: "APN 诊断",
  pcc: "PCC 诊断",
  communication: "通信状态",
  frozen: "管理停机 / 冻结状态",
  monthly: "历史月流量",
  daily: "历史日流量",
  endpoint: "指定接口调试",
};
const states: Record<string, string> = {
  queued: "排队中",
  running: "执行中",
  retry: "等待重试",
  succeeded: "已完成",
  partial: "部分失败",
  failed: "失败",
  cancelled: "已取消",
};
const modes = ref<string[]>([]),
  specs = ref<Row[]>([]),
  jobs = ref<Row[]>([]),
  detail = ref<Row | null>(null);
const query = ref("info"),
  endpoint = ref(""),
  parameters = ref("{}"),
  numbers = ref(props.cards?.map((c) => c.iccid).join("\n") || "");
const all = ref(false),
  sync = ref(false),
  busy = ref(false),
  error = ref(""),
  message = ref(""),
  page = ref(1);
const supplierData = ref<Row[] | null>(null);
const supplierKind = ref("packages");
const previewIccid = ref("");
const preview = ref<Row | null>(null);
async function previewSupplierCard() {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  preview.value = null;
  try {
    preview.value = (
      await request<Row>(`${base}/supplier-preview`, {
        method: "POST",
        body: JSON.stringify({ iccid: previewIccid.value.trim() }),
      })
    ).data;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
const isYixi = computed(
  () =>
    props.account.api_adapter === "SHANGHAI_YIXI" ||
    props.account.external_api_category === "SHANGHAI_YIXI",
);
const isYiranCm = computed(
  () =>
    props.account.account_type === "第三方API" &&
    props.account.api_adapter === "YIRAN_CM",
);
const isKqlEx = computed(() => props.account.api_adapter === "KQL_EX");
const kqlEndpoints: Record<string, string> = {
  "account/info": "账户信息", "simcard/info": "单卡详情",
  "simcard/info/batch": "批量卡详情", "simcard/list": "卡列表",
  "simcard/flow": "单卡流量", "simcard/flow/batch": "批量流量",
  "pool/list": "流量池列表", "pool/usage": "流量池用量",
  "pool/members": "流量池成员", "package/list": "可售套餐",
};
const kqlEndpoint = ref("account/info"), kqlParameters = ref("{}");
const kqlResult = ref<unknown>(null);
function changeKqlEndpoint() {
  const key = kqlEndpoint.value;
  const payload = key.endsWith("/batch") ? { iccids: [] }
    : key.startsWith("simcard/") && key !== "simcard/list" ? { iccid: "" }
    : key === "pool/members" ? { pool_id: 0, page: 1, size: 20 }
    : key === "pool/usage" ? { pool_id: 0 }
    : key.endsWith("/list") ? { page: 1, size: 20 } : {};
  kqlParameters.value = JSON.stringify(payload, null, 2);
  kqlResult.value = null;
}
async function queryKql() {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  kqlResult.value = null;
  try {
    const data = JSON.parse(kqlParameters.value);
    if (!data || Array.isArray(data) || typeof data !== "object") throw Error("参数须为 JSON 对象");
    kqlResult.value = (await request<unknown>(`${base}/kql-preview`, {
      method: "POST", body: JSON.stringify({ endpoint: kqlEndpoint.value, parameters: data }),
    })).data;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function loadSupplier(kind: string) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  supplierData.value = null;
  try {
    supplierKind.value = kind;
    supplierData.value = (
      await request<Row[]>(`${base}/supplier-catalog/${kind}`, {
        method: "POST",
      })
    ).data;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
const canEdit = computed(() => session.can("carrier-accounts", "edit"));
const canSync = computed(
  () =>
    canEdit.value &&
    session.can("cards", "edit") &&
    session.can("sim-card-inventories", "edit"),
);
const telecomGroup = computed(
  () =>
    query.value === "group" &&
    props.account.account_type !== "第三方API" &&
    String(props.account.carrier_type).includes("电信"),
);
const selectedSpec = computed(() =>
  specs.value.find((s) => s.key === endpoint.value),
);
let timer: ReturnType<typeof setTimeout> | undefined,
  disposed = false,
  visible = true,
  requestKey = "";
function pretty(value: unknown) {
  try {
    return JSON.stringify(
      typeof value === "string" ? JSON.parse(value) : value,
      null,
      2,
    );
  } catch {
    return String(value ?? "");
  }
}
async function loadDetail(id: number) {
  detail.value = (
    await request<Row>(`${base}/jobs/${id}?page=${page.value}`)
  ).data;
}
async function refresh() {
  try {
    jobs.value = (await request<Row[]>(`${base}/jobs`)).data;
    if (detail.value) await loadDetail(Number(detail.value.id));
  } catch (e) {
    if (!disposed) error.value = (e as Error).message;
  } finally {
    if (!disposed && visible) timer = setTimeout(refresh, 3000);
  }
}
async function choose(id: number) {
  page.value = 1;
  try {
    await loadDetail(id);
  } catch (e) {
    error.value = (e as Error).message;
  }
}
async function submit() {
  if (busy.value || (telecomGroup.value && !canSync.value)) return;
  busy.value = true;
  error.value = "";
  message.value = "";
  try {
    const parsed = JSON.parse(parameters.value);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed))
      throw Error("接口参数应为 JSON 对象");
    if (!requestKey)
      requestKey =
        globalThis.crypto?.randomUUID?.() ||
        `job_${Date.now()}_${Math.random().toString(36).slice(2)}`;
    const result = await request<Row>(`${base}/jobs`, {
      method: "POST",
      body: JSON.stringify({
        query:
          query.value === "endpoint"
            ? `endpoint:${endpoint.value}`
            : query.value,
        parameters: parsed,
        iccids: numbers.value.split(/[\s,，;；]+/).filter(Boolean),
        all_cards:
          query.value === "endpoint" ? false : telecomGroup.value || all.value,
        sync: telecomGroup.value || sync.value,
        request_key: requestKey,
      }),
    });
    requestKey = "";
    message.value =
      "任务已提交到后台。关闭页面后仍会执行，可在本账户重新查看。";
    jobs.value = (await request<Row[]>(`${base}/jobs`)).data;
    await choose(Number(result.data.id));
    emit("changed");
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function cancel(id: number) {
  try {
    await request(`${base}/jobs/${id}/cancel`, { method: "POST" });
    message.value = "已请求取消；当前正在请求的接口会结束，剩余卡片停止执行。";
    await loadDetail(id);
  } catch (e) {
    error.value = (e as Error).message;
  }
}
onMounted(async () => {
  try {
    const [m, c] = await Promise.all([
      request<string[]>(`${base}/modes`),
      request<Row[]>(`${base}/catalog`),
    ]);
    modes.value = m.data;
    specs.value = c.data;
    query.value = m.data[0] || "info";
  } catch (e) {
    error.value = (e as Error).message;
  }
  void refresh();
});
onDeactivated(() => {
  visible = false;
  clearTimeout(timer);
});
onActivated(() => {
  if (visible) return;
  visible = true;
  void refresh();
});
onBeforeUnmount(() => {
  disposed = true;
  clearTimeout(timer);
  if (visible) emit("changed");
});
</script>
<template>
  <Modal
    open
    wide
    :title="`接口调试与任务 · ${account.name || account.id}`"
    :busy="busy"
    @close="emit('close')"
  >
    <template #actions="{ formId }">
      <template v-if="canEdit">
        <div class="actions">
          <label v-if="canSync && !telecomGroup"
            ><input v-model="sync" type="checkbox" />将成功结果写入本地</label
          >
          <button
            class="button primary"
            :disabled="
              busy ||
              (telecomGroup && !canSync) ||
              (!modes.length && query !== 'endpoint')
            "
            :form="`${formId}-1`"
          >
            {{ busy ? "提交中…" : "提交后台查询任务" }}
          </button>
        </div>
      </template>
    </template>
    <template #default="{ formId }">
      <p v-if="account.external_api_category">
        外部分类：{{
          account.external_api_category_name || account.external_api_category
        }}（{{ account.external_api_category }}）
      </p>
      <p>
        成功的字段会独立写入；暂时性失败最多重试 3
        次。套餐查询保存运营商原始信息，资费价格仍需维护。仅查询预览不会更新本地卡片。
      </p>
      <div v-if="error" class="alert error" role="alert">{{ error }}</div>
      <p v-if="message" role="status">{{ message }}</p>
      <section v-if="(isYixi || isYiranCm || isKqlEx) && canEdit" class="supplier-catalog">
        <h3>{{ isKqlEx ? "康琪乐EX 接口联调" : isYiranCm ? "意然CM 单卡联调" : "上海伊息供应商数据" }}</h3>
        <template v-if="isYixi">
          <div class="toolbar">
            <button
              type="button"
              class="button"
              :disabled="busy"
              @click="loadSupplier('packages')"
            >
              查询供应商套餐
            </button>
            <button
              type="button"
              class="button"
              :disabled="busy"
              @click="loadSupplier('pools')"
            >
              查询供应商流量池
            </button>
          </div>
          <p class="muted">
            目录保存为供应商快照，容量与用量统一为
            MB。不会自动创建客户套餐或修改销售价格。
          </p>
          <div v-if="supplierData" class="list-table table-wrap">
            <ColumnTable list-key="CarrierQueryTasks-1">
              <thead>
                <tr>
                  <th class="field-business">供应商编号</th>
                  <th>名称</th>
                  <th>类型</th>
                  <th>容量（MB）</th>
                  <th>
                    {{ supplierKind === "pools" ? "用量（MB）" : "单价（元）" }}
                  </th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="(r, i) in supplierData" :key="i">
                  <td>{{ r.pid }}</td>
                  <td>{{ r.package_name || r.name }}</td>
                  <td>{{ r.type }}</td>
                  <td>
                    {{
                      r.unlimited
                        ? "不限量"
                        : (r.capacity_mb ?? "未提供固定容量")
                    }}
                  </td>
                  <td>
                    {{ supplierKind === "pools" ? r.usage_mb : r.unitPrise }}
                  </td>
                </tr>
                <tr v-if="!supplierData.length">
                  <td colspan="5">暂无数据</td>
                </tr>
              </tbody>
            </ColumnTable>
          </div>
        </template>
        <form v-if="isKqlEx" @submit.prevent="queryKql">
          <label class="field">只读接口<select v-model="kqlEndpoint" @change="changeKqlEndpoint">
            <option v-for="(name, key) in kqlEndpoints" :key="key" :value="key">{{ name }}</option>
          </select></label>
          <label class="field">请求参数（JSON）<textarea v-model="kqlParameters" rows="4" /></label>
          <button class="button" :disabled="busy">查询接口</button>
          <pre v-if="kqlResult !== null" style="max-height: 360px; overflow: auto">{{ pretty(kqlResult) }}</pre>
        </form>
        <form @submit.prevent="previewSupplierCard">
          <label class="field"
            >供应商单卡预览（无需入库）<input
              v-model="previewIccid"
              required
              pattern="[0-9A-Za-z]{18,20}"
              maxlength="20"
              placeholder="输入供应商 ICCID"
          /></label>
          <button class="button" :disabled="busy">查询单卡预览</button>
          <small
            >仅查询，不创建库存或修改本地卡片。已入库卡片请使用下方任务勾选同步。</small
          >
        </form>
        <div v-if="preview" class="list-table table-wrap">
          <p v-if="Object.keys(preview.errors).length" class="alert error">
            部分查询失败：{{ pretty(preview.errors) }}
          </p>
          <ColumnTable list-key="CarrierQueryTasks-2">
            <thead>
              <tr>
                <th>ICCID</th>
                <th>手机号码</th>
                <th>IMSI</th>
                <th class="field-state">运营商状态</th>
                <th>用量（MB）</th>
                <th v-if="isYixi || isKqlEx" class="field-business">供应商套餐</th>
                <th class="field-state">{{ isKqlEx ? "供应商客户套餐到期时间" : "供应商到期时间" }}</th>
              </tr>
            </thead>
            <tbody>
              <tr>
                <td>{{ preview.iccid }}</td>
                <td>{{ preview.reading.msisdn ?? "未返回" }}</td>
                <td>{{ preview.reading.imsi ?? "未返回" }}</td>
                <td>
                  <StatusBadge :value="preview.reading.carrier_card_status" />
                </td>
                <td>{{ preview.reading.flow_used ?? "未返回" }}</td>
                <td v-if="isYixi || isKqlEx">
                  {{ preview.reading.carrier_package_name ?? "未返回" }}
                </td>
                <td>{{ date(isKqlEx ? (preview.reading.remote_basic_status as Record<string, unknown> | undefined)?.expire_time : preview.reading.carrier_expire_time) }}</td>
              </tr>
            </tbody>
          </ColumnTable>
        </div>
      </section>
      <form
        v-if="canEdit"
        @submit.prevent="submit"
        @input="requestKey = ''"
        :id="`${formId}-1`"
      >
        <div class="form-grid">
          <label class="field"
            >查询内容<select v-model="query" @change="requestKey = ''">
              <option v-for="m in modes" :key="m" :value="m">
                {{ names[m] || m }}
              </option>
              <option v-if="specs.length" value="endpoint">指定接口调试</option>
            </select></label
          >
          <label v-if="query === 'endpoint'" class="field"
            >运营商接口<select v-model="endpoint" required>
              <option value="" disabled>请选择接口</option>
              <option
                v-for="s in specs"
                :key="s.key"
                :value="s.key"
                :disabled="!s.readOnly"
              >
                {{ s.name }} · {{ s.key
                }}{{ s.readOnly ? "" : "（修改类接口，禁用）" }}
              </option>
            </select></label
          >
        </div>
        <p v-if="telecomGroup">
          按账户同步电信业务群组及成员到本地卡片。{{
            canSync ? "" : "需要卡号和库存编辑权限。"
          }}
        </p>
        <template v-else-if="query !== 'endpoint'">
          <label class="field"
            >ICCID（每行一张，支持逗号分隔）<textarea
              v-model="numbers"
              rows="3"
              :disabled="all"
              :required="!all"
            />
          </label>
          <label
            ><input
              v-model="all"
              type="checkbox"
            />查询此账户的全部库存卡</label
          >
        </template>
        <details
          :open="
            query === 'endpoint' || query === 'monthly' || query === 'daily'
          "
        >
          <summary>接口参数 / 历史日期</summary>
          <p v-if="selectedSpec && query === 'endpoint'">
            {{
              account.auth_method === "ak_sk" && selectedSpec.carrier === "移动"
                ? "POST"
                : selectedSpec.method
            }}
            {{ selectedSpec.path }}；允许参数：{{
              selectedSpec.parameters.join("、")
            }}；每次最多
            {{
              account.auth_method === "ak_sk"
                ? selectedSpec.akLimit
                : selectedSpec.tokenLimit
            }}
            张。{{ selectedSpec.hint }}
          </p>
          <p v-else>
            历史月流量可填写 {"date":"202611"}，历史日流量可填写
            {"date":"20261201"}；留空查询上月或昨日。其他查询保留 {}。
          </p>
          <textarea
            v-model="parameters"
            aria-label="接口 JSON 参数"
            rows="5"
            spellcheck="false"
          />
        </details>
      </form>
      <h3>最近任务</h3>
      <div class="list-table table-scroll">
        <ColumnTable list-key="CarrierQueryTasks-3">
          <thead>
            <tr>
              <th>任务</th>
              <th>查询</th>
              <th class="field-state">状态</th>
              <th>进度</th>
              <th class="field-state">提交时间</th>
              <th class="table-actions-heading">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="j in jobs" :key="j.id">
              <td>#{{ j.id }}</td>
              <td>{{ names[j.mode] || j.mode }}</td>
              <td>
                <StatusBadge
                  :value="j.state"
                  :label="states[j.state] || j.state"
                />
                <StatusBadge
                  v-if="Number(j.cancel_requested)"
                  value="已请求取消"
                />
              </td>
              <td>{{ j.processed_count }} / {{ j.total_count }}</td>
              <td>{{ date(j.created_at) }}</td>
              <td class="table-actions">
                <div class="row-actions">
                  <button
                    class="button small"
                    type="button"
                    @click="choose(Number(j.id))"
                  >
                    查看结果</button
                  ><button
                    v-if="canEdit && ['queued', 'running'].includes(j.state)"
                    class="button small danger-text"
                    type="button"
                    @click="cancel(Number(j.id))"
                  >
                    取消任务
                  </button>
                </div>
              </td>
            </tr>
            <tr v-if="!jobs.length">
              <td colspan="6">暂无后台查询任务</td>
            </tr>
          </tbody>
        </ColumnTable>
      </div>
      <section v-if="detail" aria-label="任务结果">
        <h3>
          #{{ detail.id }} ·
          <StatusBadge
            :value="detail.state"
            :label="states[detail.state] || detail.state"
          />
        </h3>
        <p>
          后台任务状态保存在服务器，可关闭弹窗后重新打开查看。成功写入的数据不会因其他查询失败而清空。
        </p>
        <article v-for="item in detail.items" :key="item.id" class="query-item">
          <strong
            >{{ item.iccid || "接口请求" }} ·
            <StatusBadge
              :value="item.state"
              :label="states[item.state] || item.state"
            />
            · 已尝试 {{ item.attempts }} 次{{
              Number(item.synced) ? " · 已写入成功结果" : ""
            }}</strong
          >
          <pre>{{ pretty(item.reading_json) }}</pre>
          <pre class="failure">{{ pretty(item.errors_json) }}</pre>
        </article>
        <div class="actions">
          <button
            class="button"
            :disabled="page <= 1"
            @click="
              page--;
              loadDetail(Number(detail.id));
            "
          >
            上一页</button
          ><span>第 {{ page }} 页</span
          ><button
            class="button"
            :disabled="page * 100 >= Number(detail.total_count)"
            @click="
              page++;
              loadDetail(Number(detail.id));
            "
          >
            下一页
          </button>
        </div>
      </section>
    </template>
  </Modal>
</template>
<style scoped>
.actions {
  display: flex;
  align-items: center;
  gap: 14px;
  justify-content: flex-end;
  margin: 16px 0;
  flex-wrap: wrap;
}
textarea {
  width: 100%;
}
details {
  margin: 16px 0;
}
summary {
  cursor: pointer;
}
.query-item {
  border-top: 1px solid var(--border);
  padding: 14px 0;
}
pre {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  max-height: 320px;
  overflow: auto;
  font-size: 12px;
}
.failure {
  color: #b42318;
}
</style>

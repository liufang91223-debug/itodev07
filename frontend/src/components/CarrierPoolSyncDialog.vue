<script setup lang="ts">
import { computed, onActivated, onDeactivated, onMounted, onBeforeUnmount, ref } from "vue";
import Modal from "./Modal.vue";
import { request, date, type Row } from "../api/http";
import { useSession } from "../stores/session";

const props = defineProps<{ accountId?: string }>();
const emit = defineEmits<{ close: []; changed: [] }>();
const session = useSession();
const accounts = ref<Row[]>([]),
  account = ref(props.accountId || ""),
  jobs = ref<Row[]>([]),
  detail = ref<Row | null>(null);
const loading = ref(false),
  submitting = ref(false),
  error = ref("");
const selected = computed(() =>
  accounts.value.find((a) => String(a.id) === account.value),
);
const active = computed(() =>
  ["queued", "running"].includes(detail.value?.state),
);
const editable = computed(() => session.can("carrier-traffic-pools", "edit"));
const states: Record<string, string> = {
  queued: "排队中",
  running: "执行中",
  retry: "等待重试",
  succeeded: "已完成",
  partial: "部分完成",
  failed: "执行失败",
  cancelled: "已取消",
};
let timer: ReturnType<typeof setTimeout> | undefined,
  version = 0,
  disposed = false,
  visible = true,
  requestKey = "";
const reported = new Set<number>();
const base = () => `/carrier-traffic-pools/accounts/${account.value}/sync-jobs`;

function schedule() {
  clearTimeout(timer);
  if (!disposed && visible && active.value && detail.value)
    timer = setTimeout(() => void readJob(detail.value!.id), 1500);
}
async function readJob(id: number) {
  clearTimeout(timer);
  const current = ++version,
    url = `${base()}/${id}`;
  error.value = "";
  try {
    const result = (await request<Row>(url)).data;
    if (disposed || current !== version) return;
    detail.value = result;
    jobs.value = jobs.value.map((j) =>
      j.id === id ? { ...j, state: result.state } : j,
    );
    if (!["queued", "running"].includes(result.state) && !reported.has(id)) {
      reported.add(id);
      emit("changed");
    }
    schedule();
  } catch (e) {
    if (!disposed && current === version) error.value = (e as Error).message;
  }
}
async function loadJobs() {
  clearTimeout(timer);
  version++;
  requestKey = "";
  detail.value = null;
  jobs.value = [];
  error.value = "";
  if (!account.value) return;
  const current = version;
  loading.value = true;
  try {
    const result = (await request<Row[]>(base())).data;
    if (disposed || current !== version) return;
    jobs.value = result;
    if (result.length) await readJob(result[0].id);
  } catch (e) {
    if (!disposed && current === version) error.value = (e as Error).message;
  } finally {
    if (!disposed) loading.value = false;
  }
}
async function submit() {
  if (
    submitting.value ||
    !selected.value?.supported ||
    !editable.value ||
    active.value
  )
    return;
  submitting.value = true;
  error.value = "";
  requestKey ||=
    globalThis.crypto?.randomUUID?.() ||
    `pool-sync-${Date.now()}-${Math.random().toString(36).slice(2)}`;
  try {
    const result = (
      await request<Row>(base(), {
        method: "POST",
        body: JSON.stringify({ request_key: requestKey }),
      })
    ).data;
    if (disposed) return;
    requestKey = "";
    jobs.value = (await request<Row[]>(base())).data;
    await readJob(result.id);
  } catch (e) {
    if (!disposed) error.value = (e as Error).message;
  } finally {
    submitting.value = false;
  }
}
onMounted(async () => {
  loading.value = true;
  try {
    accounts.value = (
      await request<Row[]>("/carrier-traffic-pools/sync-options")
    ).data;
    if (!account.value)
      account.value = String(
        accounts.value.find((a) => a.supported)?.id ||
          accounts.value[0]?.id ||
          "",
      );
    await loadJobs();
  } catch (e) {
    if (!disposed) error.value = (e as Error).message;
  } finally {
    loading.value = false;
  }
});
onDeactivated(() => {
  visible = false;
  clearTimeout(timer);
});
onActivated(() => {
  if (visible) return;
  visible = true;
  schedule();
});
onBeforeUnmount(() => {
  disposed = true;
  version++;
  clearTimeout(timer);
});
</script>

<template>
  <Modal :open="true" title="同步运营商流量池" wide @close="emit('close')">
    <template #actions>
      <div class="sync-actions">
        <button
          v-if="editable"
          class="button primary"
          :disabled="loading || submitting || !selected?.supported || active"
          @click="submit"
        >
          {{
            submitting ? "正在提交…" : active ? "同步任务进行中" : "开始同步"
          }}
        </button>
        <button
          class="button"
          :disabled="loading || submitting || !account"
          @click="loadJobs"
        >
          刷新任务
        </button>
      </div>
    </template>
    <template #default>
      <p class="sync-note">
        选择运营商账户，系统按该账户的外部分类调用对应
        API。任务在后台执行，关闭弹窗后仍会继续。
      </p>
      <div v-if="error" class="alert error" role="alert">{{ error }}</div>
      <label class="field"
        >运营商账户
        <select
          v-model="account"
          aria-label="运营商账户"
          :disabled="loading || submitting"
          @change="loadJobs"
        >
          <option value="">请选择账户</option>
          <option v-for="a in accounts" :key="a.id" :value="String(a.id)">
            {{ a.name }} ·
            {{
              a.external_api_category_name ||
              a.external_api_category ||
              "未配置分类"
            }}
          </option>
        </select>
      </label>
      <dl v-if="selected" class="detail-grid">
        <div>
          <dt>API 类型</dt>
          <dd>{{ selected.account_type }}</dd>
        </div>
        <div>
          <dt>外部分类</dt>
          <dd>
            {{ selected.external_api_category_name || "未配置" }}（{{
              selected.external_api_category || "—"
            }}）
          </dd>
        </div>
        <div>
          <dt>同步支持</dt>
          <dd>{{ selected.reason }}</dd>
        </div>
      </dl>
      <p class="sync-note">
        同步名称、额度及上游入池卡数和用量，保留本地计费、超卖和状态设置。上游未返回的历史池仍保留；接口失败保留对应历史读数并标记，运营商明确未提供的读数显示为空。本操作不调整卡片归属。
      </p>

      <label v-if="jobs.length" class="field"
        >同步记录
        <select
          :value="detail?.id || jobs[0]?.id"
          :disabled="submitting"
          @change="readJob(Number(($event.target as HTMLSelectElement).value))"
        >
          <option v-for="j in jobs" :key="j.id" :value="j.id">
            {{ date(j.created_at) }} · {{ states[j.state] || j.state }}
          </option>
        </select>
      </label>
      <div v-if="detail" class="sync-result" role="status">
        <strong>任务状态：{{ states[detail.state] || detail.state }}</strong>
        <p v-for="(item, index) in detail.items" :key="index">
          <template v-if="item.reading?.received != null"
            >获取 {{ item.reading.received }} 个流量池，新增
            {{ item.reading.created }} 个，更新
            {{ item.reading.updated }} 个。运营商缺少读数
            {{ item.reading.missing || 0 }} 个，部分查询失败
            {{ item.reading.partial || 0 }} 个。</template
          >
          <template v-else
            >{{ states[item.state] || item.state }}，已尝试
            {{ item.attempts }} 次。<span v-if="item.state === 'retry'"
              >下次重试：{{ date(item.next_run_at) }}</span
            ></template
          >
          <span
            v-for="(reason, key) in item.errors"
            :key="key"
            class="sync-error"
            >{{ reason }}</span
          >
        </p>
        <span>更新时间：{{ date(detail.updated_at) }}</span>
      </div>
      <p v-else-if="!loading && account" class="sync-note">
        该账户暂无同步记录。
      </p>
      <p v-if="loading" role="status">正在读取…</p>
    </template>
  </Modal>
</template>

<style scoped>
.sync-note {
  color: var(--text-muted);
  line-height: 1.8;
}
.sync-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin: 18px 0;
}
.sync-result {
  padding: 16px;
  border: 1px solid var(--border);
  border-radius: 8px;
  line-height: 1.8;
}
.sync-error {
  display: block;
  color: #b42318;
}
</style>

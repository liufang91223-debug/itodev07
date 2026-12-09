<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { date, request, type Row } from "../api/http";
import { useSession } from "../stores/session";

const route = useRoute(),
  router = useRouter(),
  session = useSession();
const inbox = computed(() => route.query.tab === "notifications");
const canDecide = computed(
  () => session.can("cards", "operate") && session.can("cards", "edit"),
);
const status = ref("pending"),
  page = ref(1),
  total = ref(0),
  rows = ref<Row[]>([]);
const loading = ref(false),
  saving = ref(false),
  error = ref("");
const selected = ref<{ row: Row; decision: "approve" | "reject" }>();
const root = "/cards/followup";
let loadSequence = 0;

async function load() {
  const sequence = ++loadSequence;
  loading.value = true;
  error.value = "";
  try {
    const path = inbox.value ? "notifications" : "requests";
    const result = await request(
      `${root}/${path}?page=${page.value}&status=${status.value}`,
    );
    if (sequence !== loadSequence) return;
    rows.value = result.data.items;
    total.value = result.data.total;
    if (!rows.value.length && page.value > 1) page.value--;
  } catch (e) {
    if (sequence === loadSequence) error.value = (e as Error).message;
  } finally {
    if (sequence === loadSequence) loading.value = false;
  }
}

watch(
  [inbox, status],
  () => {
    rows.value = [];
    selected.value = undefined;
    if (page.value === 1) void load();
    else page.value = 1;
  },
  { immediate: true },
);
watch(page, load);

async function decide() {
  if (!selected.value || saving.value) return;
  const { row, decision } = selected.value;
  saving.value = true;
  error.value = "";
  try {
    await request(`${root}/requests/${row.id}/${decision}`, { method: "POST" });
    selected.value = undefined;
    await load();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}

async function markRead(row: Row) {
  if (saving.value) return;
  saving.value = true;
  error.value = "";
  try {
    await request(`${root}/notifications/${row.id}/read`, { method: "POST" });
    row.read_by_me = true;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <section class="data-page">
    <header class="page-heading">
      <h1>销卡管理</h1>
    </header>
    <div class="panel list-controls followup-controls">
      <div class="followup-views" role="group" aria-label="销卡管理视图">
        <button
          type="button"
          class="button"
          :class="{ primary: !inbox }"
          :aria-pressed="!inbox"
          @click="router.push({ query: {} })"
        >
          销卡申请
        </button>
        <button
          type="button"
          class="button"
          :class="{ primary: inbox }"
          :aria-pressed="inbox"
          @click="router.push({ query: { tab: 'notifications' } })"
        >
          卡状态站内信
        </button>
      </div>
      <div class="list-filters">
        <label v-if="!inbox" class="field filter-select">
          申请状态
          <select v-model="status">
            <option value="pending">待确认</option>
            <option value="done">已办结</option>
            <option value="rejected">已驳回</option>
          </select>
        </label>
        <button type="button" class="button" :disabled="loading" @click="load">
          刷新
        </button>
      </div>
    </div>
    <p v-if="error" class="alert error" role="alert">{{ error }}</p>
    <div
      v-if="selected"
      class="toolbar"
      role="group"
      aria-label="确认处理销卡申请"
    >
      <span
        >{{ selected.row.iccid }}
        {{
          selected.decision === "approve"
            ? "确认后将转为已销户"
            : "确认驳回这条申请"
        }}</span
      >
      <button class="button primary" :disabled="saving" @click="decide">
        确认
      </button>
      <button class="button" :disabled="saving" @click="selected = undefined">
        取消
      </button>
    </div>
    <p v-if="loading">加载中…</p>
    <p v-else-if="!rows.length && !error">
      {{ inbox ? "暂无站内信" : "暂无销卡申请" }}
    </p>
    <div v-else-if="rows.length" class="list-table table-scroll">
      <ColumnTable v-if="inbox" list-key="card-followup-notifications">
        <thead>
          <tr>
            <th>通知时间</th>
            <th>内容</th>
            <th class="table-actions-heading">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in rows" :key="row.id">
            <td>{{ date(row.created_at) }}</td>
            <td class="notice-content">{{ row.content }}</td>
            <td>
              <button
                v-if="!row.read_by_me"
                class="button"
                :disabled="saving"
                @click="markRead(row)"
              >
                标为已读
              </button>
              <span v-else>已读</span>
              <RouterLink
                v-if="row.notify_type === 'carrier_status_missing'"
                :to="{
                  path: '/admin/cards',
                  query: { carrier_status_missing: '1' },
                }"
                >查看状态缺失卡</RouterLink
              >
              <RouterLink v-else to="/admin/card-followup"
                >查看销卡申请</RouterLink
              >
            </td>
          </tr>
        </tbody>
      </ColumnTable>
      <ColumnTable v-else list-key="card-followup-requests">
        <thead>
          <tr>
            <th>ICCID</th>
            <th>手机号码</th>
            <th>预销户起算时间</th>
            <th>申请时间</th>
            <th>处理时间</th>
            <th class="table-actions-heading">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in rows" :key="row.id">
            <td>{{ row.iccid }}</td>
            <td>{{ row.msisdn || "—" }}</td>
            <td>{{ date(row.precancel_started_at) }}</td>
            <td>{{ date(row.created_at) }}</td>
            <td>{{ date(row.processed_at) }}</td>
            <td v-if="canDecide && status === 'pending'">
              <button
                class="button"
                :disabled="saving"
                @click="selected = { row, decision: 'approve' }"
              >
                办结销户
              </button>
              <button
                class="button"
                :disabled="saving"
                @click="selected = { row, decision: 'reject' }"
              >
                驳回
              </button>
            </td>
            <td v-else>—</td>
          </tr>
        </tbody>
      </ColumnTable>
    </div>
    <div v-if="total > 30" class="toolbar">
      <button class="button" :disabled="page === 1 || loading" @click="page--">
        上一页
      </button>
      <span>第 {{ page }} 页 · 共 {{ total }} 条</span>
      <button
        class="button"
        :disabled="page * 30 >= total || loading"
        @click="page++"
      >
        下一页
      </button>
    </div>
  </section>
</template>

<style scoped>
.followup-controls {
  align-items: center;
  gap: 10px 20px;
  margin-bottom: 10px;
}
.followup-views {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.followup-controls .list-filters {
  align-items: center;
  flex: 0 1 auto;
}
.followup-controls :is(.followup-views, .list-filters) .button {
  height: 32px;
  padding-inline: 12px;
}
.followup-controls select {
  height: 32px;
  width: 96px;
}

.notice-content {
  white-space: normal;
  overflow-wrap: anywhere;
}
td > a {
  margin-inline-start: 0.75rem;
}
</style>

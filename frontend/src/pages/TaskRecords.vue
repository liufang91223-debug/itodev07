<script setup lang="ts">
import { onMounted, ref } from "vue";
import DataPage from "./DataPage.vue";
import StatusBadge from "../components/StatusBadge.vue";
import Modal from "../components/Modal.vue";
import { request, download, type Row } from "../api/http";
import { useSession } from "../stores/session";
import { columnGroup } from "../columnColors";
const detailLabels: Record<string, string> = {
  id: "编号",
  step_no: "步骤编号",
  progress: "进度",
  total: "总数",
  completed_count: "完成数",
  fail_count: "失败数",
  started_at: "开始时间",
  finished_at: "完成时间",
  iccid: "ICCID",
  status: "状态",
  fail_reason: "失败原因",
  retry_count: "重跑/尝试次数",
  created_at: "创建时间",
  updated_at: "更新时间",
  step_name: "步骤",
  result_message: "处理说明",
};
const session = useSession(),
  task = ref<Row | null>(null),
  rows = ref<Row[]>([]),
  page = ref(1),
  total = ref(0),
  failed = ref(false),
  busy = ref(false),
  error = ref("");
const statusOptions = ref<[string, string][]>([]);
const statusError = ref("");
onMounted(async () => {
  try {
    const options = (await request("/async-tasks/status-options")).data as Row[];
    statusOptions.value = options.map(({ code, label }) => [String(code), String(label)]);
  } catch (e) {
    statusError.value = (e as Error).message;
  }
});
function statusLabel(value: unknown) {
  return statusOptions.value.find(([code]) => code === String(value))?.[1];
}
async function show(row: Row, reset = true) {
  if (reset) {
    page.value = 1;
    failed.value = false;
  }
  busy.value = true;
  error.value = "";
  try {
    const r = await request(
      `/async-tasks/${row.source}/${row.record_id}/details?page=${page.value}&failed_only=${failed.value}`,
    );
    task.value = (r as unknown as { task: Row }).task;
    rows.value = r.items;
    total.value = r.total;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function exportRows() {
  try {
    await download(
      `/async-tasks/${task.value!.source}/${task.value!.record_id}/export?failed_only=${failed.value}`,
      `任务-${task.value!.record_id}-明细.csv`,
    );
  } catch (e) {
    error.value = (e as Error).message;
  }
}
function resultJson() {
  const b = new Blob([String(task.value!.result_data)], {
    type: "application/json;charset=utf-8",
  });
  const u = URL.createObjectURL(b);
  const a = document.createElement("a");
  a.href = u;
  a.download = `任务-${task.value!.record_id}-保存结果.json`;
  a.click();
  URL.revokeObjectURL(u);
}
function resultText(value: unknown) {
  if (value == null) return "—";
  if (typeof value === "object") return JSON.stringify(value, null, 2);
  try {
    return JSON.stringify(JSON.parse(String(value)), null, 2);
  } catch {
    return String(value);
  }
}
</script>
<template>
  <p v-if="error && !task" class="alert error" role="alert">{{ error }}</p>
  <p v-if="statusError" class="alert error" role="alert">任务状态字典加载失败：{{ statusError }}</p>
  <DataPage :status-options="statusOptions"
    ><template #row-actions="{ row }"
      ><button class="text-button" @click="show(row)">
        任务详情
      </button></template
    ></DataPage
  >
  <Modal
    v-if="task"
    :open="true"
    :busy="busy"
    title="任务详情"
    class="task-detail-modal"
    wide
    draggable
    @close="task = null"
  >
    <div class="task-detail-summary">
      <dl>
        <div><dt>任务类型</dt><dd>{{ task.task_type }}</dd></div>
        <div><dt>来源</dt><dd>{{ task.source }}</dd></div>
        <div><dt>状态</dt><dd><StatusBadge :value="task.status" :label="statusLabel(task.status)" /></dd></div>
        <div><dt>总数</dt><dd>{{ task.total }}</dd></div>
        <div><dt>已完成</dt><dd>{{ task.completed_count }}</dd></div>
        <div><dt>失败</dt><dd>{{ task.fail_count }}</dd></div>
      </dl>
      <p>{{ task.result_message || "未保存结果摘要" }}</p>
    </div>
    <div class="task-detail-toolbar">
      <label class="task-detail-filter"
        ><input
          v-model="failed"
          type="checkbox"
          :disabled="busy"
          @change="
            page = 1;
            show(task, false);
          "
        />只看失败/异常</label
      ><button
        v-if="session.can('async-tasks', 'export') && total > 0"
        class="button"
        @click="exportRows"
      >
        导出当前明细</button
      ><button
        v-if="session.can('async-tasks', 'export') && task.result_data"
        class="button"
        @click="resultJson"
      >
        下载已保存结果
      </button>
      <div id="task-detail-column-tools" />
    </div>
    <div v-if="rows.length" class="list-table table-scroll">
      <ColumnTable
        list-key="TaskRecords-1"
        tools-target="#task-detail-column-tools"
        class="data-table"
      >
        <thead>
          <tr>
            <th
              v-for="k in Object.keys(rows[0]!)"
              :key="k"
              :class="columnGroup({ key: k, label: k })"
            >
              {{ detailLabels[k] || k }}
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in rows" :key="row.id">
            <td
              v-for="(v, k) in row"
              :key="k"
              class="task-detail-cell"
            >
              <StatusBadge v-if="k === 'status'" :value="v" :label="statusLabel(v)" />
              <template v-else>{{ resultText(v) }}</template>
            </td>
          </tr>
        </tbody>
      </ColumnTable>
    </div>
    <p v-else class="task-detail-empty muted">
      {{ failed ? "没有失败或异常明细。" : "该任务没有保存逐条明细。" }}
    </p>
    <div v-if="total > 0" class="task-detail-pagination">
      <button
        class="button"
        :disabled="page <= 1 || busy"
        @click="
          page--;
          show(task, false);
        "
      >
        上一页</button
      ><span>第{{ page }}页 / 共{{ total }}条</span
      ><button
        class="button"
        :disabled="page * 20 >= total || busy"
        @click="
          page++;
          show(task, false);
        "
      >
        下一页
      </button>
    </div>
    <details v-if="task.result_data" class="task-detail-result">
      <summary>已保存的任务结果</summary>
      <pre>{{
        resultText(task.result_data)
      }}</pre>
    </details>
    <p v-if="error" class="alert error" role="alert">{{ error }}</p>
  </Modal>
</template>

<style scoped>
.modal.task-detail-modal {
  width: min(1040px, calc(100vw - 32px));
}
.task-detail-summary {
  padding: 12px 14px;
  border: 1px solid #e4eeec;
  border-radius: 10px;
  background: #f5faf9;
  overflow-wrap: anywhere;
}
.task-detail-summary dl {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(95px, 1fr));
  gap: 8px 14px;
  margin: 0;
}
.task-detail-summary dt,
.task-detail-summary p {
  color: #536e76;
}
.task-detail-summary dd {
  margin: 3px 0 0;
  font-weight: 600;
}
.task-detail-summary p {
  margin: 10px 0 0;
  padding-top: 8px;
  border-top: 1px solid #e4eeec;
}
.task-detail-toolbar,
.task-detail-pagination {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  padding: 10px 0;
}
.task-detail-filter {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-right: 4px;
}
#task-detail-column-tools {
  margin-left: auto;
}
.task-detail-modal .data-table {
  min-width: 760px;
}
.task-detail-modal .data-table .task-detail-cell {
  max-width: 480px;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.task-detail-pagination {
  justify-content: flex-end;
}
.task-detail-empty {
  padding: 12px;
  text-align: center;
}
.task-detail-result {
  margin-top: 10px;
}
.task-detail-result pre {
  max-height: 280px;
  overflow: auto;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>

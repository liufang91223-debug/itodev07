<script setup lang="ts">
import { ref } from "vue";
import DataPage from "./DataPage.vue";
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
  <p v-if="error" class="alert error" role="alert">{{ error }}</p>
  <DataPage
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
    wide
    @close="task = null"
  >
    <p>
      {{ task.task_type }} · {{ task.source }} · {{ task.status }} · 总数
      {{ task.total }} · 已完成 {{ task.completed_count }} · 失败
      {{ task.fail_count }}
    </p>
    <p>{{ task.result_message || "未保存结果摘要" }}</p>
    <div class="heading-actions">
      <label
        ><input
          v-model="failed"
          type="checkbox"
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
    </div>
    <div v-if="rows.length" class="list-table table-scroll">
      <ColumnTable list-key="TaskRecords-1" class="data-table">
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
              style="white-space: pre-wrap; max-width: 480px"
            >
              {{ resultText(v) }}
            </td>
          </tr>
        </tbody>
      </ColumnTable>
    </div>
    <p v-else class="muted">该任务没有保存逐条明细。</p>
    <div class="heading-actions">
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
    <details v-if="task.result_data">
      <summary>已保存的任务结果</summary>
      <pre style="white-space: pre-wrap; max-height: 400px; overflow: auto">{{
        resultText(task.result_data)
      }}</pre>
    </details>
    <p v-if="error" class="alert error">{{ error }}</p>
  </Modal>
</template>

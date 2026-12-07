<script setup lang="ts">
import type { Row } from "../api/http";
defineProps<{ report: Row; title: string; busy?: boolean }>();
function downloadErrors(file: Row) {
  const bytes = Uint8Array.from(atob(file.base64), (c) => c.charCodeAt(0));
  const url = URL.createObjectURL(
    new Blob([bytes], {
      type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    }),
  );
  const link = document.createElement("a");
  link.href = url;
  link.download = file.name || "order-iccid-errors.xlsx";
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
</script>
<template>
  <section class="iccid-import-result" :aria-label="title">
    <div class="order-section-title">
      <h3>{{ title }}</h3>
      <button
        v-if="report.error_file"
        class="button"
        type="button"
        :disabled="busy"
        @click="downloadErrors(report.error_file)"
      >
        下载失败明细 Excel
      </button>
    </div>
    <p role="status">
      共 {{ report.total }} 行，通过 {{ report.matched_count }} 行，失败
      {{ report.failed_count }} 行。
    </p>
    <div v-if="report.errors?.length" class="list-table table-wrap">
      <ColumnTable list-key="OrderIccidImportResult-1">
        <thead>
          <tr>
            <th>原始行号</th>
            <th>ICCID</th>
            <th>失败原因</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in report.errors" :key="row.row">
            <td>{{ row.row }}</td>
            <td>{{ row.iccid || "（空）" }}</td>
            <td>{{ row.reason }}</td>
          </tr>
        </tbody>
      </ColumnTable>
    </div>
    <p v-if="report.failed_count > 20" class="field-help">
      页面展示前20条失败记录，完整失败行和原因请下载文件查看。
    </p>
    <details v-if="report.matched?.length">
      <summary>查看通过的卡号（最多展示20行）</summary>
      <div class="list-table table-wrap">
        <ColumnTable list-key="OrderIccidImportResult-2">
          <thead>
            <tr>
              <th>原始行号</th>
              <th>ICCID</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in report.matched" :key="row.row">
              <td>{{ row.row }}</td>
              <td>{{ row.iccid }}</td>
            </tr>
          </tbody>
        </ColumnTable>
      </div>
    </details>
  </section>
</template>
<style scoped>
.iccid-import-result {
  border: 1px solid var(--line, #dbe5e8);
  border-radius: 12px;
  padding: 16px;
  margin: 16px 0;
  background: #f8fbfc;
}
.iccid-import-result h3 {
  margin: 0;
}
.iccid-import-result details {
  margin-top: 12px;
}
.iccid-import-result summary {
  cursor: pointer;
  color: #315460;
}
</style>

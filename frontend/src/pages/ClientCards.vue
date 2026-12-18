<script setup lang="ts">
import { ref } from "vue";
import DataPage from "./DataPage.vue";
import ClientCardDetail from "./ClientCardDetail.vue";
import StatusBadge from "../components/StatusBadge.vue";
import HolderBadge from "../components/HolderBadge.vue";
import UsageProgress from "../components/UsageProgress.vue";
import { cardTotalMb } from "../trafficUsage";
import { isStatusField } from "../status";
import Modal from "../components/Modal.vue";
import { request, type Row } from "../api/http";
import { useSession } from "../stores/session";
const session = useSession(),
  version = ref(0),
  error = ref(""),
  notice = ref(""),
  busy = ref(false);
const detailId = ref<number | null>(null);
const importing = ref(false),
  file = ref<File | null>(null),
  report = ref<Row | null>(null);
const transfer = ref(false),
  numbers = ref(""),
  transferType = ref("transfer"),
  target = ref(""),
  targets = ref<Row[]>([]),
  transferRemark = ref(""),
  confirm = ref<Row | null>(null);
function chooseFile(event: Event) {
  file.value = (event.target as HTMLInputElement).files?.[0] || null;
  report.value = null;
}
async function importRemarks(commit = false) {
  if (!file.value) return;
  busy.value = true;
  error.value = "";
  try {
    const body = new FormData();
    body.append("file", file.value);
    body.append("commit", String(commit));
    report.value = (
      await request("/cards/import-remarks", { method: "POST", body })
    ).data;
    if (commit) {
      importing.value = false;
      version.value++;
      notice.value = `已更新${report.value!.valid_count}张卡的备注`;
    }
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function openTransfer(rows: Row[]) {
  error.value = "";
  busy.value = true;
  try {
    targets.value = (
      await request("/card-transfers/form-options")
    ).data.targets;
    numbers.value = rows.map((r) => r.iccid).join("\n");
    transferType.value = "transfer";
    target.value = "";
    transferRemark.value = "";
    confirm.value = null;
    report.value = null;
    transfer.value = true;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function importNumbers(event: Event) {
  const f = (event.target as HTMLInputElement).files?.[0];
  if (!f) return;
  error.value = "";
  busy.value = true;
  try {
    const body = new FormData();
    body.append("file", f);
    report.value = (
      await request("/cards/preview-numbers", { method: "POST", body })
    ).data;
    numbers.value = report.value!.errors.length
      ? ""
      : report.value!.iccids.join("\n");
    confirm.value = null;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function submitTransfer(deep = false) {
  error.value = "";
  busy.value = true;
  try {
    const body = {
      iccids: numbers.value.split(/[\s,，;；]+/).filter(Boolean),
      transfer_type: transferType.value,
      target_agent_id:
        transferType.value === "revert" ? null : Number(target.value),
      remark: transferRemark.value,
      deep_confirm: deep,
    };
    const result = (
      await request("/card-transfers", {
        method: "POST",
        body: JSON.stringify(body),
      })
    ).data;
    if (result.need_confirm) confirm.value = result;
    else {
      transfer.value = false;
      version.value++;
      notice.value = `成功处理${result.success_count}张卡，批次${result.batch_no}`;
    }
  } catch (e) {
    confirm.value = null;
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div v-if="error" class="alert error" role="alert">{{ error }}</div>
  <div v-if="notice" class="alert success" role="status">{{ notice }}</div>
  <ClientCardDetail
    v-if="detailId !== null"
    :id="detailId"
    @back="detailId = null"
  />
  <DataPage v-else :key="version" :selectable="() => true">
    <template #cell="{ row, column, value }"
      ><button
        v-if="column.key === 'iccid'"
        class="record-link cell-text"
        @click="detailId = Number(row.id)"
      >
        {{ value }}</button
      ><HolderBadge
        v-else-if="column.key === 'current_holder_name'"
        :value="row[column.key]"
      /><UsageProgress
        v-else-if="column.key === 'customer_used_mb'"
        :used="row.customer_used_mb"
        :total="cardTotalMb(row)"
        :label="value"
      /><StatusBadge
        v-else-if="column.format === 'status' || isStatusField(column.key)"
        :value="row[column.key]"
        :label="value"
        :sim-status="column.key === 'status'"
      /><span
        v-else
        class="cell-text"
        :class="{
          'pool-tag': column.key === 'customer_pool_name' && value !== '—',
        }"
        :title="value"
        >{{ value }}</span
      ></template
    >
    <template #table-actions="{ selected }"
      ><div class="heading-actions">
        <button
          v-if="Number(session.user?.agent_level) < 3"
          class="button primary"
          :disabled="busy"
          @click="openTransfer(selected)"
        >
          划拨 ▾（已选 {{ selected.length }} 张）
        </button>
        <button
          class="button"
          @click="
            importing = true;
            file = null;
            report = null;
            error = '';
          "
        >
          批量修改备注
        </button>
      </div></template
    >
  </DataPage>
  <Modal configuration
    :open="true"
    v-if="importing"
    title="批量修改备注"
    @close="!busy && (importing = false)"
  >
    <template #actions>
      <div class="modal-footer">
        <button
          class="button"
          :disabled="!file || busy"
          @click="importRemarks(false)"
        >
          预览校验</button
        ><button
          class="button primary"
          :disabled="!report || report.errors.length > 0 || busy"
          @click="importRemarks(true)"
        >
          确认保存备注
        </button>
      </div>
    </template>
    <template #notice>
      上传 Excel 后先预览校验，通过后再保存。首行需包含 ICCID（或手机号码 / IMSI）和备注列，号码使用文本格式，最多 5000 行。空备注会清除原值。
    </template>
    <template #default>
      <input
        type="file"
        accept=".xlsx,.xls"
        aria-label="备注文件"
        :disabled="busy"
        @change="chooseFile"
      />
      <div v-if="error" class="alert error">{{ error }}</div>
      <div v-if="report">
        <p>
          共{{ report.total }}行，可更新{{ report.valid_count }}行，错误{{
            report.errors.length
          }}行。
        </p>
        <ul>
          <li v-for="e in report.errors" :key="e.row">
            第{{ e.row }}行 {{ e.identifier }}：{{ e.reason }}
          </li>
        </ul>
      </div>
    </template>
  </Modal>
  <Modal configuration
    :open="true"
    v-if="transfer"
    title="卡号划拨"
    @close="!busy && (transfer = false)"
  >
    <template #actions="{ formId }">
      <template v-if="confirm">
        <button
          class="button danger"
          type="button"
          :disabled="busy"
          @click="submitTransfer(true)"
          :form="`${formId}-1`"
        >
          确认收回并继续
        </button>
      </template>
      <button
        class="button primary"
        :disabled="busy || !!confirm || !!report?.errors.length"
        :form="`${formId}-1`"
      >
        提交划拨
      </button>
    </template>
    <template #default="{ formId }">
      <form
        class="form-grid"
        @submit.prevent="submitTransfer(false)"
        :id="`${formId}-1`"
      >
        <label class="field"
          >操作类型<select
            v-model="transferType"
            :disabled="busy"
            @change="confirm = null"
          >
            <option value="transfer">划拨给下级</option>
            <option value="revert">从下级回退</option>
            <option value="transfer_again">转划拨</option>
          </select></label
        >
        <label v-if="transferType !== 'revert'" class="field"
          >目标单位<select
            v-model="target"
            :required="true"
            :disabled="busy"
            @change="confirm = null"
          >
            <option value="">请选择直属下级单位</option>
            <option v-for="a in targets" :key="a.id" :value="String(a.id)">
              {{ a.name }}（{{ a.id }}）
            </option>
          </select></label
        >
        <label class="field wide"
          >卡号（ICCID / 手机号码 / IMSI）<textarea
            v-model="numbers"
            required
            rows="6"
            :disabled="busy"
            @input="
              confirm = null;
              report = null;
            "
          />
        </label>
        <label class="field wide"
          >从Excel导入卡号<input
            type="file"
            accept=".xlsx,.xls"
            :disabled="busy"
            @change="importNumbers"
        /></label>
        <ul v-if="report?.errors.length">
          <li v-for="e in report.errors" :key="e.row">
            第{{ e.row }}行：{{ e.reason }}
          </li>
        </ul>
        <label class="field wide"
          >备注<input
            v-model="transferRemark"
            maxlength="256"
            :disabled="busy"
            @input="confirm = null"
        /></label>
        <div v-if="error" class="alert error">{{ error }}</div>
        <div v-if="confirm" class="alert warning">
          {{ confirm.message }}
        </div>
      </form>
    </template>
  </Modal>
</template>

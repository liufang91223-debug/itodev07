<script setup lang="ts">
import { ref } from "vue";
import DataPage from "./DataPage.vue";
import Modal from "../components/Modal.vue";
import { request, download, money, type Row } from "../api/http";
import { useSession } from "../stores/session";
import { columnGroup } from "../columnColors";
const session = useSession(),
  detail = ref<Row | null>(null),
  rows = ref<Row[]>([]),
  pools = ref<Row[]>([]),
  page = ref(1),
  total = ref(0),
  keyword = ref(""),
  appliedKeyword = ref(""),
  busy = ref(false),
  error = ref("");
const fields = [
  ["iccid", "ICCID"],
  ["msisdn", "手机号码"],
  ["order_no", "订单号"],
  ["package_name", "业务套餐"],
  ["pool_name", "客户流量池"],
  ["package_capacity_mb", "套餐容量(MB)"],
  ["flow_used_mb", "已用流量(MB)"],
  ["excess_flow_mb", "超额流量(MB)"],
  ["package_fee", "套餐费"],
  ["function_fee", "功能费"],
  ["excess_fee", "超额费"],
  ["suspend_fee", "停机保号费"],
  ["bill_status", "出账状态"],
];
const canExport = () =>
  session.actor === "client" || session.can("monthly-bills", "export");
async function load(id = detail.value?.id) {
  busy.value = true;
  error.value = "";
  try {
    const queriedKeyword = keyword.value;
    const result = await request(
      `/monthly-bills/${id}/details?page=${page.value}&size=20&keyword=${encodeURIComponent(queriedKeyword)}`,
    );
    appliedKeyword.value = queriedKeyword;
    detail.value = (result as any).bill;
    rows.value = result.items;
    total.value = result.total;
    pools.value = (result as any).pool_summaries;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
function open(row: Row) {
  page.value = 1;
  keyword.value = "";
  void load(row.id);
}
async function excel(row: Row) {
  error.value = "";
  try {
    await download(
      `/monthly-bills/${row.id}/excel?keyword=${encodeURIComponent(detail.value?.id === row.id ? appliedKeyword.value : "")}`,
      `账单-${row.bill_month}-${row.id}.xlsx`,
    );
  } catch (e) {
    error.value = (e as Error).message;
  }
}
function show(row: Row, key: string) {
  return key.endsWith("_fee") ? money(row[key]) : (row[key] ?? "—");
}
async function printBill(row: Row) {
  const popup = window.open("", "_blank");
  if (!popup) {
    error.value = "请允许弹出打印窗口后重试";
    return;
  }
  popup.document.body.textContent = "正在准备账单…";
  error.value = "";
  busy.value = true;
  try {
    const all: Row[] = [];
    let bill: Row = row;
    for (let p = 1; ; p++) {
      const r = await request(
        `/monthly-bills/${row.id}/details?page=${p}&size=100`,
      );
      if (r.total > 10000) throw Error("超过一万条明细，请使用Excel导出");
      bill = (r as any).bill;
      all.push(...r.items);
      if (all.length >= r.total) break;
    }
    const doc = popup.document;
    doc.title = `账单-${bill.bill_month}-${bill.id}`;
    doc.body.textContent = "";
    const style = doc.createElement("style");
    style.textContent =
      "body{font:12px sans-serif;padding:20px}table{border-collapse:collapse;width:100%;font-size:10px}td,th{border:1px solid #aaa;padding:5px}thead{display:table-header-group}@page{size:A4 landscape;margin:10mm}";
    doc.head.append(style);
    const title = doc.createElement("h1");
    title.textContent = `${bill.agent_name} ${bill.bill_month}月账单`;
    doc.body.append(title);
    const summary = doc.createElement("p");
    summary.textContent = `账单ID ${bill.id}　${bill.bill_status}　${bill.payment_status}　合计 ¥${money(bill.total_amount)}`;
    doc.body.append(summary);
    const table = doc.createElement("table"),
      head = table.createTHead().insertRow();
    for (const [, label] of fields) {
      const th = doc.createElement("th");
      th.textContent = label;
      head.append(th);
    }
    const body = table.createTBody();
    for (const r of all) {
      const tr = body.insertRow();
      for (const [key] of fields)
        tr.insertCell().textContent = String(show(r, key));
    }
    doc.body.append(table);
    if (!all.length) {
      const empty = doc.createElement("p");
      empty.textContent = "此账单没有卡片详单记录。";
      doc.body.append(empty);
    }
    popup.focus();
    popup.print();
  } catch (e) {
    popup.close();
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div v-if="error" class="alert error" role="alert">{{ error }}</div>
  <DataPage
    ><template #row-actions="{ row }"
      ><button class="text-button primary" :disabled="busy" @click="open(row)">
        账单明细</button
      ><button
        v-if="canExport()"
        class="text-button"
        :disabled="busy"
        @click="excel(row)"
      >
        Excel</button
      ><button
        v-if="canExport()"
        class="text-button"
        :disabled="busy"
        @click="printBill(row)"
      >
        打印 / PDF
      </button></template
    ></DataPage
  >
  <Modal
    :open="true"
    v-if="detail"
    :title="`账单明细 · ${detail.bill_month}`"
    wide
    @close="detail = null"
  >
    <p>
      {{ detail.agent_name }} · {{ detail.bill_status }} ·
      {{ detail.payment_status }} · 合计 ¥{{ money(detail.total_amount) }}
    </p>
    <p v-if="detail.bill_status === '未出'">
      显示已保存的账单明细，费用以正式出账结果为准。
    </p>
    <div v-if="error" class="alert error">{{ error }}</div>
    <form
      class="heading-actions"
      @submit.prevent="
        page = 1;
        load();
      "
    >
      <input
        v-model="keyword"
        placeholder="ICCID / 手机号码 / 订单号"
        aria-label="账单明细搜索"
      /><button class="button" :disabled="busy">查询明细</button
      ><button
        type="button"
        v-if="canExport()"
        class="button"
        @click="excel(detail)"
      >
        导出当前筛选Excel
      </button>
    </form>
    <div class="list-table table-scroll">
      <ColumnTable list-key="MonthlyBills-1" class="data-table">
        <thead>
          <tr>
            <th v-for="[key, label] in fields" :key="key" :class="columnGroup({ key, label })">{{ label }}</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in rows" :key="row.id">
            <td v-for="[key] in fields" :key="key">{{ show(row, key) }}</td>
          </tr>
          <tr v-if="!busy && !rows.length">
            <td :colspan="fields.length">暂无卡片详单记录</td>
          </tr>
        </tbody>
      </ColumnTable>
    </div>
    <div class="pagination">
      <span>共{{ total }}条</span>
      <div>
        <button
          class="button"
          :disabled="busy || page === 1"
          @click="
            page--;
            load();
          "
        >
          上一页</button
        ><span>第{{ page }}页</span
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
    </div>
    <div v-if="pools.length">
      <h3>关联流量池汇总</h3>
      <p v-for="pool in pools" :key="pool.id">
        {{ pool.pool_name }}：{{ pool.card_count }}张，使用{{
          pool.used_mb
        }}MB，超额费¥{{ money(pool.excess_fee) }}
      </p>
    </div>
  </Modal>
</template>

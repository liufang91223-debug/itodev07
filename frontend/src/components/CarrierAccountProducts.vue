<script setup lang="ts">
import StatusBadge from "./StatusBadge.vue";
import { computed, ref, watch, onBeforeUnmount, useId } from "vue";
import { request, money, date, type Row } from "../api/http";
import { useSession } from "../stores/session";
import Modal from "./Modal.vue";
import DeleteConfirmation from "./DeleteConfirmation.vue";
import CarrierProductPricing from "./CarrierProductPricing.vue";
import CarrierAccountCards from "./CarrierAccountCards.vue";
const props = defineProps<{ account: Row }>();
const emit = defineEmits<{ close: [] }>();
const session = useSession();
const tableTools = `account-products-${useId()}`;
const importTools = `account-import-${useId()}`;
const editable = computed(() => session.can("carrier-accounts", "edit"));
const rows = ref<Row[]>([]),
  total = ref(0),
  page = ref(1),
  keyword = ref(""),
  tab = ref("products");
const loading = ref(false),
  busy = ref(false),
  error = ref(""),
  notice = ref("");
const importing = ref(false),
  available = ref<Row[]>([]),
  availableTotal = ref(0),
  importPage = ref(1),
  importKeyword = ref(""),
  selected = ref<number[]>([]);
const pricing = ref<Row | null>(null),
  deleting = ref<Row | null>(null);
const creating = ref(false),
  newName = ref(""),
  newMode = ref("预付"),
  createError = ref("");
const base = computed(() => `/carrier-accounts/${props.account.id}`);
let loadVersion = 0,
  optionVersion = 0;
const batchSelected = ref<number[]>([]),
  deletingBatch = ref(false);
onBeforeUnmount(() => {
  loadVersion++;
  optionVersion++;
});
function closeImport() {
  optionVersion++;
  importing.value = false;
  loading.value = false;
}
async function load() {
  const version = ++loadVersion;
  if (tab.value === "cards") {
    loading.value = false;
    return;
  }
  loading.value = true;
  error.value = "";
  try {
    const q = new URLSearchParams({
      page: String(page.value),
      size: "20",
      keyword: keyword.value,
    });
    const result = await request(`${base.value}/${tab.value}?${q}`);
    if (version === loadVersion) {
      rows.value = result.items;
      total.value = result.total;
      batchSelected.value = [];
      if (page.value > 1 && !rows.value.length) {
        page.value--;
        void load();
      }
    }
  } catch (e) {
    if (version === loadVersion) error.value = (e as Error).message;
  } finally {
    if (version === loadVersion) loading.value = false;
  }
}
async function options() {
  const version = ++optionVersion;
  importing.value = true;
  loading.value = true;
  error.value = "";
  try {
    const q = new URLSearchParams({
      page: String(importPage.value),
      size: "20",
      keyword: importKeyword.value,
    });
    const result = await request(
      `${base.value}/products/available-for-import?${q}`,
    );
    if (version === optionVersion) {
      available.value = result.items;
      availableTotal.value = result.total;
    }
  } catch (e) {
    if (version === optionVersion) error.value = (e as Error).message;
  } finally {
    if (version === optionVersion) loading.value = false;
  }
}
async function createProduct() {
  if (busy.value || !newName.value.trim()) return;
  busy.value = true;
  createError.value = "";
  try {
    const result = await request(`${base.value}/products`, {
      method: "POST",
      body: JSON.stringify({
        name: newName.value.trim(),
        billing_mode: newMode.value,
      }),
    });
    creating.value = false;
    pricing.value = { id: result.data.binding_id, name: newName.value.trim() };
    keyword.value = "";
    page.value = 1;
    await load();
  } catch (e) {
    createError.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function bind() {
  if (busy.value || !selected.value.length) return;
  busy.value = true;
  error.value = "";
  try {
    const result = await request(`${base.value}/products/batch-import`, {
      method: "POST",
      body: JSON.stringify({ base_product_ids: selected.value }),
    });
    notice.value = `已导入 ${result.data.imported} 个套餐，跳过 ${result.data.skipped} 个重复。`;
    selected.value = [];
    importing.value = false;
    page.value = 1;
    await load();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function unbind() {
  if (!deleting.value || busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    await request(`${base.value}/products/${deleting.value.id}`, {
      method: "DELETE",
    });
    deleting.value = null;
    await load();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function batch(status: number) {
  if (busy.value || !batchSelected.value.length) return;
  busy.value = true;
  error.value = "";
  try {
    await request(`${base.value}/products/batch-toggle-status`, {
      method: "POST",
      body: JSON.stringify({ ids: batchSelected.value, status }),
    });
    notice.value = `已${status === 1 ? "生效" : "失效"} ${batchSelected.value.length} 个账户套餐。`;
    deletingBatch.value = false;
    batchSelected.value = [];
    await load();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
watch(
  () => props.account.id,
  () => {
    page.value = 1;
    void load();
  },
  { immediate: true },
);
function switchTab(value: string) {
  if (tab.value === value) return;
  rows.value = [];
  total.value = 0;
  batchSelected.value = [];
  notice.value = "";
  error.value = "";
  tab.value = value;
  page.value = 1;
  keyword.value = "";
  void load();
}
</script>
<template>
  <Modal
    open
    :title="`${account.name} · 账户套餐、卡片与历史`"
    :busy="busy"
    wide
    draggable
    class="carrier-account-workspace"
    @close="emit('close')"
  >
    <nav class="account-tabs" aria-label="账户管理">
      <button
        v-for="item in [
          { key: 'products', label: '账户套餐' },
          { key: 'cards', label: '账户卡片' },
          { key: 'logs', label: '操作历史' },
        ]"
        :key="item.key"
        type="button"
        :aria-pressed="tab === item.key"
        :disabled="busy || loading"
        @click="switchTab(item.key)"
      >
        {{ item.label }}
      </button>
    </nav>
    <div
      v-if="error && !importing && !deleting && !deletingBatch"
      class="alert error"
      role="alert"
    >
      {{ error }}
    </div>
    <p v-if="notice" class="account-notice" role="status">{{ notice }}</p>
    <CarrierAccountCards
      v-if="tab === 'cards'"
      :account-id="Number(account.id)"
    />
    <form
      v-if="tab === 'products'"
      class="account-toolbar"
      @submit.prevent="
        page = 1;
        load();
      "
    >
      <label class="inline-field"
        >套餐名称<input
          v-model="keyword"
          maxlength="200"
          placeholder="请输入套餐名称" /></label
      ><button class="button" :disabled="loading">查询</button
      ><span class="toolbar-spacer"></span
      ><button
        v-if="editable"
        type="button"
        class="button primary"
        :disabled="loading"
        @click="
          importPage = 1;
          selected = [];
          options();
        "
      >
        导入通用套餐
      </button>
      <button
        v-if="editable"
        type="button"
        class="button primary"
        :disabled="busy || loading"
        @click="
          newName = '';
          newMode = '预付';
          createError = '';
          creating = true;
        "
      >
        新增账户专属套餐
      </button>
    </form>
    <div v-if="tab !== 'cards'" class="account-toolbar account-tools">
      <template v-if="tab === 'products' && editable">
        <span>已选 {{ batchSelected.length }} 个</span
        ><button
          class="button"
          :disabled="busy || loading || !batchSelected.length"
          @click="batch(1)"
        >
          批量生效</button
        ><button
          class="button"
          :disabled="busy || loading || !batchSelected.length"
          @click="batch(0)"
        >
          批量失效
        </button>
      </template>
      <span class="toolbar-spacer"></span>
      <div :id="tableTools"></div>
    </div>
    <p v-if="loading" role="status">正在加载…</p>
    <div v-if="tab !== 'cards'" class="list-table table-scroll">
      <ColumnTable
        list-key="CarrierAccountProducts-1"
        :tools-target="`#${tableTools}`"
        v-if="tab === 'products'"
      >
        <thead>
          <tr>
            <th v-if="editable" class="list-selection-heading">选择</th>
            <th>套餐名称</th>
            <th class="field-business">运营商套餐ID</th>
            <th>容量(MB)</th>
            <th>计费模式</th>
            <th>流量属性</th>
            <th class="field-finance">停机保号费</th>
            <th class="field-state">状态</th>
            <th class="table-actions-heading">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="r in rows" :key="r.id">
            <td v-if="editable">
              <input
                v-model="batchSelected"
                type="checkbox"
                class="row-selection"
                :value="Number(r.id)"
                :disabled="busy || loading"
                :aria-label="`选择账户套餐 ${r.name}`"
              />
            </td>
            <td>
              {{ r.name
              }}<small v-if="r.carrier_account_id != null"> · 账户专属</small>
            </td>
            <td>{{ r.operator_product_id || "—" }}</td>
            <td>{{ r.capacity }}</td>
            <td>{{ r.billing_mode }}</td>
            <td>{{ r.traffic_attribute || "—" }}</td>
            <td>{{ r.suspend_fee == null ? "—" : money(r.suspend_fee) }}</td>
            <td>
              <StatusBadge
                :value="r.status"
                :label="Number(r.status) === 1 ? '有效' : '无效'"
              />
            </td>
            <td class="table-actions">
              <div class="row-actions">
                <button class="button small" @click="pricing = r">
                  {{ editable ? "配置与资费" : "查看配置" }}</button
                ><button
                  v-if="editable && r.carrier_account_id == null"
                  class="button small danger"
                  @click="
                    error = '';
                    deleting = r;
                  "
                >
                  移除绑定
                </button>
              </div>
            </td>
          </tr>
        </tbody>
      </ColumnTable>
      <ColumnTable
        list-key="CarrierAccountProducts-2"
        :tools-target="`#${tableTools}`"
        v-else
      >
        <thead>
          <tr>
            <th>操作人</th>
            <th>操作</th>
            <th>详情</th>
            <th class="field-state">时间</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="r in rows" :key="r.id">
            <td>{{ r.operator }}</td>
            <td>{{ r.action }}</td>
            <td>{{ r.detail }}</td>
            <td>{{ date(r.created_at) }}</td>
          </tr>
        </tbody>
      </ColumnTable>
    </div>
    <p v-if="tab !== 'cards' && !loading && !rows.length">
      暂无{{ tab === "products" ? "账户套餐" : "操作历史" }}。
    </p>
    <div v-if="tab !== 'cards'" class="account-pagination">
      <span>共 {{ total }} 条 · 第 {{ page }} 页</span
      ><button
        class="button"
        :disabled="loading || page <= 1"
        @click="
          page--;
          load();
        "
      >
        上一页</button
      ><button
        class="button"
        :disabled="loading || page * 20 >= total"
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
    :open="importing"
    title="导入已维护的运营商通用套餐"
    :busy="busy"
    wide
    draggable
    configuration
    class="carrier-account-import"
    @close="closeImport"
  >
    <template #notice
      >选择已维护的通用套餐，导入后可独立配置本账户的资费。</template
    >
    <template #actions>
      <button
        type="button"
        class="button modal-dismiss"
        :disabled="busy"
        @click="closeImport"
      >
        取消
      </button>
      <button
        class="button primary"
        :disabled="busy || loading || !selected.length"
        @click="bind"
      >
        {{ busy ? "导入中…" : "确认导入" }}
      </button>
    </template>
    <template #default>
      <div v-if="error" class="alert error" role="alert">{{ error }}</div>
      <form
        class="account-toolbar"
        @submit.prevent="
          importPage = 1;
          options();
        "
      >
        <label class="inline-field"
          >搜索通用套餐<input v-model="importKeyword" maxlength="200" /></label
        ><button class="button" :disabled="loading || busy">查询</button>
        <span class="toolbar-spacer"></span>
        <div :id="importTools"></div>
      </form>
      <div class="list-table table-scroll">
        <ColumnTable
          list-key="CarrierAccountProducts-3"
          :tools-target="`#${importTools}`"
        >
          <thead>
            <tr>
              <th class="list-selection-heading">选择</th>
              <th>套餐名称</th>
              <th>共享属性</th>
              <th>计费模式</th>
              <th>容量(MB)</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="p in available" :key="p.id">
              <td>
                <label
                  ><input
                    v-model="selected"
                    type="checkbox"
                    class="row-selection"
                    :value="Number(p.id)"
                    :disabled="!!Number(p.already_bound) || busy || loading"
                    :aria-label="`选择 ${p.name}`"
                /></label>
              </td>
              <td>
                {{ p.name
                }}<span v-if="Number(p.already_bound)" class="cell-sub"
                  >已绑定</span
                >
              </td>
              <td>{{ p.share_type }}</td>
              <td>{{ p.billing_mode }}</td>
              <td>{{ p.capacity }}</td>
            </tr>
          </tbody>
        </ColumnTable>
      </div>
      <div class="account-pagination">
        <span>共 {{ availableTotal }} 条，已选 {{ selected.length }} 个</span
        ><button
          class="button"
          :disabled="busy || loading || importPage <= 1"
          @click="
            importPage--;
            options();
          "
        >
          上一页</button
        ><button
          class="button"
          :disabled="busy || loading || importPage * 20 >= availableTotal"
          @click="
            importPage++;
            options();
          "
        >
          下一页
        </button>
      </div>
    </template>
  </Modal>
  <Modal
    :open="creating"
    title="新增账户专属套餐"
    configuration
    :busy="busy"
    @close="creating = false"
  >
    <template #notice>新增后可继续设置套餐属性及资费档位。</template>
    <template #actions="{ formId }">
      <button
        type="button"
        class="button modal-dismiss"
        :disabled="busy"
        @click="creating = false"
      >
        取消
      </button>
      <button
        class="button primary"
        :form="`${formId}-create`"
        :disabled="busy || !newName.trim()"
      >
        创建并配置
      </button>
    </template>
    <template #default="{ formId }">
      <form
        :id="`${formId}-create`"
        class="form-grid"
        @submit.prevent="createProduct"
      >
        <p v-if="createError" class="alert error" role="alert">
          {{ createError }}
        </p>
        <label class="field"
          >套餐名称<input v-model="newName" required maxlength="200"
        /></label>
        <label class="field"
          >计费模式<select v-model="newMode">
            <option>预付</option>
            <option>后付</option>
          </select></label
        >
      </form>
    </template>
  </Modal>
  <CarrierProductPricing
    v-if="pricing"
    :endpoint="`${base}/products/${pricing.id}`"
    :name="pricing.name"
    binding
    :readonly="!editable"
    @close="pricing = null"
    @saved="load"
  />
  <DeleteConfirmation
    :open="!!deleting || deletingBatch"
    :busy="busy"
    :error="error"
    :message="
      deletingBatch
        ? `移除选中的 ${batchSelected.length} 个账户套餐绑定？已入库引用的任一绑定会阻止整批删除。`
        : `移除 ${deleting?.name || ''} 的账户绑定？已被入库引用的绑定不能移除。`
    "
    @close="
      deleting = null;
      deletingBatch = false;
    "
    @confirm="unbind()"
  />
</template>
<style scoped>
.carrier-account-workspace.modal.wide {
  width: min(1280px, calc(100vw - 32px));
}
.carrier-account-import.modal.wide {
  width: min(960px, calc(100vw - 32px));
}
.account-tabs {
  display: flex;
  gap: 24px;
  border-bottom: 1px solid #e4ecee;
  margin-bottom: 14px;
}
.account-tabs button {
  background: transparent;
  border: 0;
  border-bottom: 2px solid transparent;
  padding: 10px 12px;
  color: #52666b;
  font-weight: 500;
  cursor: pointer;
}
.account-tabs button[aria-pressed="true"] {
  color: #087e73;
  border-bottom-color: #087e73;
  font-weight: 650;
}
.account-tabs button:focus-visible {
  outline: 2px solid #087e73;
  outline-offset: -2px;
}
.account-toolbar,
.account-pagination {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin: 10px 0;
}
.account-toolbar .inline-field {
  display: flex;
  align-items: center;
  gap: 8px;
}
.inline-field input {
  width: min(220px, 45vw);
}
.toolbar-spacer {
  flex: 1;
}
.account-tools {
  padding: 8px 0;
  border-top: 1px solid #edf2f3;
}
.account-pagination {
  justify-content: flex-end;
  margin-bottom: 0;
}
.account-pagination > span {
  margin-right: auto;
  color: #61747a;
}
.account-notice {
  background: #eef8f3;
  color: #16764e;
  border: 1px solid #d4ebdf;
  border-radius: 8px;
  padding: 9px 12px;
  margin: 8px 0;
}
.account-toolbar :deep(.column-table-tools) {
  padding: 0;
}
.table-scroll {
  overflow-x: auto;
  max-width: 100%;
}
.table-scroll :deep(table > :is(thead, tbody) > tr > :is(th, td)) {
  min-width: 90px;
  padding: 8px 10px;
}
.table-scroll :deep(table > :is(thead, tbody) > tr > .table-actions-heading),
.table-scroll :deep(table > tbody > tr > .table-actions) {
  min-width: 185px;
}
</style>

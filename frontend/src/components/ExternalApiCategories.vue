<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { request, type Row } from "../api/http";
import { useSession } from "../stores/session";
import Modal from "./Modal.vue";
import StatusBadge from "./StatusBadge.vue";
import DeleteConfirmation from "./DeleteConfirmation.vue";
const emit = defineEmits<{ close: []; changed: [] }>();
const session = useSession();
const base = "/carrier-accounts/external-categories";
const rows = ref<Row[]>([]),
  handlers = ref<Row[]>([]),
  selected = ref<Row | null>(null),
  form = ref<Row | null>(null),
  removing = ref<Row | null>(null),
  detail = ref<Row | null>(null),
  catalog = ref<Row | null>(null);
const busy = ref(false),
  error = ref(""),
  notice = ref(""),
  filter = ref("");
const filtered = computed(() =>
  rows.value.filter((r) =>
    `${r.code} ${r.name} ${r.handler}`
      .toLowerCase()
      .includes(filter.value.toLowerCase()),
  ),
);
const routingLocked = computed(
  () =>
    selected.value &&
    (Number(selected.value.builtin) === 1 ||
      Number(selected.value.account_count) > 0),
);
async function load() {
  const r = await request<Row>(base);
  rows.value = r.data.items;
  handlers.value = r.data.handlers;
}
function edit(row?: Row) {
  selected.value = row || null;
  form.value = row
    ? { ...row }
    : {
        code: "",
        name: "",
        handler: "CTBOSS",
        status: 1,
        sort_order: 100,
        description: "",
      };
  error.value = "";
}
async function save() {
  if (!form.value) return;
  busy.value = true;
  error.value = "";
  try {
    const payload: Row = {};
    for (const k of [
      "code",
      "name",
      "handler",
      "status",
      "sort_order",
      "description",
    ])
      payload[k] = form.value[k];
    await request(selected.value ? `${base}/${selected.value.id}` : base, {
      method: selected.value ? "PUT" : "POST",
      body: JSON.stringify(payload),
    });
    form.value = null;
    notice.value = "外部分类已保存。";
    emit("changed");
    await load();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function showCatalog(row: Row) {
  busy.value = true;
  error.value = "";
  try {
    catalog.value = (await request<Row>(`${base}/${row.code}/catalog`)).data;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function remove() {
  if (!removing.value) return;
  busy.value = true;
  error.value = "";
  try {
    await request(`${base}/${removing.value.id}`, { method: "DELETE" });
    removing.value = null;
    detail.value = null;
    notice.value = "分类已删除。";
    emit("changed");
    await load();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
onMounted(async () => {
  busy.value = true;
  try {
    await load();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
});
</script>
<template>
  <Modal open wide title="外部分类字典" :busy="busy" @close="emit('close')">
    <template #actions="{ formId }">
      <template v-if="form">
        <div class="form-actions">
          <button
            type="button"
            class="button"
            @click="form = null"
            :form="`${formId}-1`"
            :disabled="busy"
          >
            取消编辑</button
          ><button
            class="button primary"
            :form="`${formId}-1`"
            :disabled="busy"
          >
            保存分类
          </button>
        </div>
      </template>
    </template>
    <template #default="{ formId }">
      <p>
        账户按外部分类选择对应的鉴权、查询和响应处理。新增分类可复用已接入协议；全新供应商协议须先接入对应处理器。
      </p>
      <div v-if="error" class="alert error" role="alert">{{ error }}</div>
      <p v-if="notice" role="status">{{ notice }}</p>
      <div class="category-toolbar">
        <label class="field"
          >筛选分类<input
            v-model="filter"
            placeholder="编码、名称或协议" /></label
        ><button
          v-if="session.can('carrier-accounts', 'create')"
          class="button primary"
          :disabled="busy"
          @click="edit()"
        >
          新增分类</button
        ><button
          class="button"
          :disabled="busy"
          @click="load().catch((e) => (error = e.message))"
        >
          刷新分类
        </button>
      </div>
      <div class="list-table table-wrap">
        <ColumnTable list-key="ExternalApiCategories-1">
          <thead>
            <tr>
              <th>分类编码</th>
              <th>分类名称</th>
              <th>协议处理器</th>
              <th>账户类型</th>
              <th class="field-state">状态</th>
              <th>引用账户</th>
              <th class="table-actions-heading">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in filtered" :key="row.id">
              <td>{{ row.code }}</td>
              <td>
                <button class="record-link" @click="detail = row">
                  {{ row.name }}</button
                ><small v-if="Number(row.builtin) === 1">（内置）</small>
              </td>
              <td>{{ row.handler }}</td>
              <td>{{ row.account_type }}</td>
              <td>
                <StatusBadge
                  :value="Number(row.status) === 1 ? '启用' : '停用'"
                />
              </td>
              <td>{{ row.account_count }}</td>
              <td class="table-actions">
                <div class="row-actions">
                  <button
                    class="text-button"
                    :disabled="busy"
                    @click="showCatalog(row)"
                  >
                    查看接口</button
                  ><button
                    v-if="session.can('carrier-accounts', 'edit')"
                    class="text-button"
                    :disabled="busy"
                    @click="edit(row)"
                  >
                    编辑分类
                  </button>
                </div>
              </td>
            </tr>
            <tr v-if="!filtered.length">
              <td colspan="7">{{ busy ? "正在加载…" : "暂无分类" }}</td>
            </tr>
          </tbody>
        </ColumnTable>
      </div>
      <form
        v-if="form"
        class="category-form"
        @submit.prevent="save"
        :id="`${formId}-1`"
      >
        <h3>{{ selected ? "编辑分类" : "新增分类" }}</h3>
        <fieldset :disabled="busy">
          <div class="form-grid">
            <label class="field"
              >分类编码<input
                v-model="form.code"
                required
                pattern="[A-Z][A-Z0-9_]{1,39}"
                maxlength="40"
                :disabled="!!routingLocked"
                placeholder="例如 PARTNER_A" /></label
            ><label class="field"
              >分类名称<input
                v-model="form.name"
                required
                maxlength="100" /></label
            ><label class="field"
              >协议处理器<select
                v-model="form.handler"
                required
                :disabled="!!routingLocked"
              >
                <option v-for="h in handlers" :key="h.code" :value="h.code">
                  {{ h.name }}（{{ h.code }}）
                </option>
              </select></label
            ><label class="field"
              >分类状态<select v-model="form.status">
                <option :value="1">启用</option>
                <option :value="0">停用</option>
              </select></label
            ><label class="field"
              >排序<input
                v-model="form.sort_order"
                type="number"
                min="0"
                max="99999"
                required /></label
            ><label class="field"
              >分类说明<textarea v-model="form.description" maxlength="500" />
            </label>
          </div>
          <p v-if="routingLocked">
            内置或已被账户引用的分类，编码和协议处理器保持固定。停用后，该分类的手动及自动查询均停止调用。
          </p>
        </fieldset>
      </form>
      <Modal :open="!!detail" title="分类详情" @close="detail = null">
        <dl v-if="detail" class="detail-grid">
          <div>
            <dt>分类编码</dt>
            <dd>{{ detail.code }}</dd>
          </div>
          <div>
            <dt>分类名称</dt>
            <dd>{{ detail.name }}</dd>
          </div>
          <div>
            <dt>协议处理器</dt>
            <dd>{{ detail.handler }}</dd>
          </div>
          <div>
            <dt>引用账户</dt>
            <dd>{{ detail.account_count }}</dd>
          </div>
        </dl>
        <template #actions
          ><div class="form-actions">
            <button
              v-if="
                detail &&
                session.can('carrier-accounts', 'delete') &&
                Number(detail.builtin) !== 1
              "
              class="button danger"
              :disabled="busy || Number(detail.account_count) > 0"
              @click="
                removing = detail;
                error = '';
              "
            >
              删除分类
            </button>
            <button class="button" @click="detail = null">关闭</button>
          </div></template
        >
      </Modal>
      <Modal
        v-if="catalog"
        open
        wide
        :title="`分类接口 · ${catalog.category.code}`"
        @close="catalog = null"
        ><p>{{ catalog.category.name }} · {{ catalog.category.handler }}</p>
        <p v-for="method in catalog.authentication || []" :key="method">
          {{ method }}
        </p>
        <div v-if="catalog.endpoints.length" class="list-table table-wrap">
          <ColumnTable list-key="ExternalApiCategories-2">
            <thead>
              <tr>
                <th>分类</th>
                <th>接口</th>
                <th>名称</th>
                <th>请求</th>
                <th>用途</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="s in catalog.endpoints" :key="s.key">
                <td>{{ catalog.category.code }}</td>
                <td>{{ s.key }}</td>
                <td>{{ s.name }}</td>
                <td>{{ s.method }} {{ s.path }}</td>
                <td>{{ s.readOnly ? "查询" : "写操作（查询任务禁用）" }}</td>
              </tr>
            </tbody>
          </ColumnTable>
        </div>
        <p v-else>
          该分类复用供应商协议查询：{{
            catalog.operations.join("、")
          }}。具体请求签名和响应适配由协议处理器维护。
        </p></Modal
      >
      <DeleteConfirmation
        :open="!!removing"
        :message="`确定删除分类“${removing?.name}”？`"
        :busy="busy"
        :error="error"
        @close="removing = null"
        @confirm="remove"
      />
    </template>
  </Modal>
</template>
<style scoped>
.category-toolbar {
  display: flex;
  align-items: end;
  gap: 12px;
  flex-wrap: wrap;
  margin: 18px 0;
}
.category-toolbar .field {
  flex: 1;
  min-width: 180px;
}
.category-form {
  margin-top: 24px;
}
.category-form fieldset {
  border: 0;
  padding: 0;
  min-width: 0;
}
td {
  overflow-wrap: anywhere;
}
.category-form p {
  color: var(--text-muted);
}
</style>

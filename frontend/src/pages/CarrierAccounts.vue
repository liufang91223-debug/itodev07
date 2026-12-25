<script setup lang="ts">
import StatusBadge from "../components/StatusBadge.vue";
import { computed, onMounted, ref } from "vue";
import { Radio, Search, Settings } from "lucide-vue-next";
import { request, date, type Row } from "../api/http";
import { useSession } from "../stores/session";
import DataPage from "./DataPage.vue";
import Modal from "../components/Modal.vue";
import CarrierAccountForm from "../components/CarrierAccountForm.vue";
import ExternalApiCategories from "../components/ExternalApiCategories.vue";
const categoriesOpen = ref(false),
  externalCategories = ref<Row[]>([]);
import CarrierQueryTasks from "../components/CarrierQueryTasks.vue";
const queryAccount = ref<Row | null>(null);
import CarrierAccountProducts from "../components/CarrierAccountProducts.vue";
const productAccount = ref<Row | null>(null);

const session = useSession();
interface QueryResult {
  iccid: string;
  reading: Row;
  errors: Record<string, string>;
  complete: boolean;
  synced: boolean;
}
const visible = computed(
  () => session.actor === "admin" && session.can("carrier-accounts"),
);
const canEdit = computed(() => session.can("carrier-accounts", "edit"));
const accounts = ref<Row[]>([]),
  accountId = ref(""),
  version = ref(0);
const loading = ref(false),
  querying = ref(false),
  saving = ref(false),
  opening = ref(false);
const error = ref(""),
  notice = ref(""),
  formError = ref("");
const iccid = ref(""),
  query = ref("both"),
  sync = ref(false),
  result = ref<QueryResult | null>(null);
const editing = ref(false),
  editId = ref<number | null>(null);
const form = ref<Row>({});
const suppliers = ref<Row[]>([]);
const selected = computed(() =>
  accounts.value.find((a) => String(a.id) === accountId.value),
);
const occupied = computed(
  () => loading.value || querying.value || saving.value || opening.value,
);

async function load(preferred = accountId.value) {
  loading.value = true;
  error.value = "";
  try {
    accounts.value = (await request<Row[]>("/cmcc/accounts")).data;
    accountId.value = accounts.value.some((a) => String(a.id) === preferred)
      ? preferred
      : String(accounts.value[0]?.id || "");
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    loading.value = false;
  }
}
async function openEditor(row?: Row) {
  if (occupied.value) return;
  formError.value = "";
  error.value = "";
  opening.value = true;
  try {
    editId.value = row ? Number(row.id) : null;
    const [options, detail] = await Promise.all([
      request("/carrier-accounts/form-options"),
      row
        ? request(`/carrier-accounts/${editId.value}`)
        : Promise.resolve(null),
    ]);
    suppliers.value = options.data.suppliers;
    externalCategories.value = options.data.external_categories || [];
    form.value = detail
      ? detail.data
      : {
          name: "",
          supplier_id: "",
          carrier_type: "移动",
          status: 1,
          account_type: "运营商API",
          api_enabled: 0,
          auth_method: "appid_password",
          api_app_code: "",
          billing_cycle_day: 27,
          cancel_card_day: 1,
          suspend_duration_normal: 3,
          suspend_duration_nb: 3,
        };
    for (const [field, value] of Object.entries({
      billing_cycle_day: 27,
      cancel_card_day: 1,
      suspend_duration_normal: 3,
      suspend_duration_nb: 3,
    }))
      if (form.value[field] == null) form.value[field] = value;
    form.value.carrier_type =
      (
        {
          中国移动: "移动",
          中国联通: "联通",
          中国电信: "电信",
          中国广电: "广电",
        } as Record<string, string>
      )[form.value.carrier_type] || form.value.carrier_type;
    for (const key of [
      "api_password",
      "api_access_key",
      "api_secret_key",
      "platform_password",
    ])
      form.value[key] = "";
    editing.value = true;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    opening.value = false;
  }
}
function closeEditor() {
  if (saving.value) return;
  editing.value = false;
  form.value = {};
}
async function save() {
  if (saving.value) return;
  saving.value = true;
  formError.value = "";
  try {
    const payload: Row = {};
    for (const key of [
      "name",
      "supplier_id",
      "carrier_type",
      "province_city",
      "contact_person",
      "contact_phone",
      "contact_email",
      "platform_url",
      "platform_account",
      "platform_password",
      "status",
      "account_type",
      "cust_nbr",
      "remarks",
      "api_enabled",
      "auth_method",
      "api_adapter",
      "external_api_category",
      "api_server_domain",
      "api_app_code",
      "api_password",
      "api_access_key",
      "api_secret_key",
      "billing_cycle_day",
      "cancel_card_day",
      "suspend_duration_normal",
      "suspend_duration_nb",
    ])
      payload[key] = form.value[key];
    payload.supplier_id = Number(form.value.supplier_id);
    const response = await request(
      editId.value ? `/carrier-accounts/${editId.value}` : "/carrier-accounts",
      {
        method: editId.value ? "PUT" : "POST",
        body: JSON.stringify(payload),
      },
    );
    editing.value = false;
    form.value = {};
    result.value = null;
    notice.value = "运营商账户已保存。";
    version.value++;
    await load(String(response.data.id));
  } catch (e) {
    formError.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}
async function runQuery() {
  if (occupied.value || !accountId.value) return;
  querying.value = true;
  error.value = "";
  notice.value = "";
  result.value = null;
  try {
    result.value = (
      await request<QueryResult>(`/cmcc/accounts/${accountId.value}/query`, {
        method: "POST",
        body: JSON.stringify({
          iccid: iccid.value.trim(),
          query: query.value,
          sync: sync.value,
        }),
      })
    ).data;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    querying.value = false;
  }
}
onMounted(() => {
  if (visible.value) void load();
});
</script>

<template>
  <DataPage
    :key="version"
    external-editor
    @create="openEditor()"
    @edit="openEditor"
  >
    <template #heading-actions
      ><button v-if="visible" class="button" @click="categoriesOpen = true">
        外部分类字典
      </button></template
    >
    <template #row-actions="{ row }"
      ><button class="button small" @click="productAccount = row">
        账户套餐、卡片与历史</button
      ><button class="button small" @click="queryAccount = row">
        接口调试与任务
      </button></template
    >
  </DataPage>
  <ExternalApiCategories
    v-if="categoriesOpen"
    @close="categoriesOpen = false"
    @changed="
      version++;
      load();
    "
  />
  <CarrierQueryTasks
    v-if="queryAccount"
    :account="queryAccount"
    @close="queryAccount = null"
  />
  <CarrierAccountProducts
    v-if="productAccount"
    :account="productAccount"
    @close="productAccount = null"
  />
  <section v-if="visible" class="cmcc-panel panel">
    <div class="cmcc-heading">
      <div>
        <h2><Radio :size="20" />中国移动接入与查询</h2>
        <p>配置移动账户，查询单卡实时流量与运营商状态。</p>
      </div>
    </div>
    <div v-if="error" class="alert error" role="alert">{{ error }}</div>
    <p v-if="notice" role="status">{{ notice }}</p>
    <form v-if="accounts.length" @submit.prevent="runQuery">
      <fieldset :disabled="occupied" class="cmcc-fields">
        <div class="cmcc-query-fields">
          <label class="field cmcc-account-field"
            >移动账户<select v-model="accountId" @change="result = null">
              <option v-for="a in accounts" :key="a.id" :value="String(a.id)">
                {{ a.name }} ·
                {{ a.auth_method === "ak_sk" ? "AK/SK" : "AppID/Password"
                }}{{ Number(a.api_enabled) === 1 ? "" : "（未启用）" }}
              </option>
            </select></label
          >
          <label class="field cmcc-query-type"
            >查询内容<select v-model="query" @change="result = null">
              <option value="both">流量与卡状态</option>
              <option value="usage">流量</option>
              <option value="status">卡状态</option>
            </select></label
          >
          <label class="field cmcc-iccid-field"
            >测试卡 ICCID<input
              v-model="iccid"
              required
              inputmode="numeric"
              pattern="[0-9]{18,22}"
              minlength="18"
              maxlength="22"
              placeholder="18至22位数字"
              @input="result = null"
          /></label>
          <div class="cmcc-buttons">
            <button
              v-if="canEdit"
              type="button"
              class="button secondary"
              @click="openEditor(selected)"
            >
              <Settings :size="16" />配置账户
            </button>
            <button
              v-if="canEdit"
              class="button primary"
              :disabled="Number(selected?.api_enabled) !== 1"
            >
              <Search :size="16" />{{ querying ? "查询中…" : "查询移动接口" }}
            </button>
          </div>
        </div>
        <label v-if="canEdit && session.can('cards', 'edit')" class="cmcc-sync"
          ><input
            v-model="sync"
            type="checkbox"
            @change="result = null"
          />将成功查询的数据同步到本账户名下的本地卡片</label
        >
      </fieldset>
    </form>
    <p v-else class="cmcc-muted">
      {{
        loading
          ? "正在加载移动账户…"
          : "暂无移动账户，请先新增账户并填写鉴权信息。"
      }}
    </p>
    <div v-if="result" class="cmcc-result" role="status">
      <p>
        <strong>查询卡号：{{ result.iccid }}</strong>
      </p>
      <dl>
        <template v-if="result.reading.carrier_card_status"
          ><dt>运营商卡状态</dt>
          <dd><StatusBadge :value="result.reading.carrier_card_status" /></dd>
          <dt>状态变更时间</dt>
          <dd>
            {{ date(result.reading.carrier_status_changed_at) }}
          </dd></template
        >
        <template v-if="result.reading.flow_used !== undefined"
          ><dt>已用流量</dt>
          <dd>{{ result.reading.flow_used }} MB</dd></template
        >
      </dl>
      <p v-for="(message, key) in result.errors" :key="key" class="cmcc-error">
        {{ key === "status" ? "卡状态" : "流量" }}：{{ message }}
      </p>
      <p v-if="!result.complete">部分或全部查询失败，请根据错误信息重试。</p>
      <p v-if="sync">
        {{
          result.synced
            ? "成功查询的数据已同步到本地卡片。"
            : "未同步：没有可用结果，或该卡尚未归属到当前账户。"
        }}
      </p>
    </div>
  </section>
  <Modal
    configuration
    :open="editing"
    :title="editId ? '编辑运营商账户' : '新增运营商账户'"
    :busy="saving"
    wide
    draggable
    class="carrier-account-editor"
    @close="closeEditor"
  >
    <template #actions="{ formId }">
      <button
        type="button"
        class="button modal-dismiss"
        :disabled="saving"
        @click="closeEditor"
        :form="`${formId}-1`"
      >
        取消</button
      ><button class="button primary" :disabled="saving" :form="`${formId}-1`">
        {{ saving ? "保存中…" : "保存账户" }}
      </button>
    </template>
    <template #default="{ formId }">
      <form @submit.prevent="save" :id="`${formId}-1`">
        <div v-if="formError" class="alert error" role="alert">
          {{ formError }}
        </div>
        <CarrierAccountForm
          :model="form"
          :suppliers="suppliers"
          :categories="externalCategories"
          :busy="saving"
        />
      </form>
    </template>
  </Modal>
</template>

<style scoped>
.carrier-account-editor.modal.wide {
  width: min(1120px, calc(100vw - 32px));
}
.cmcc-panel {
  margin-top: 24px;
  padding: 24px;
}
.cmcc-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 20px;
  flex-wrap: wrap;
}
.cmcc-heading h2 {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0 0 8px;
  font-size: 20px;
}
.cmcc-heading p,
.cmcc-muted {
  color: var(--text-muted, #64748b);
}
.cmcc-fields {
  padding: 0;
  margin: 0 0 20px;
  border: 0;
  min-width: 0;
}
.cmcc-query-fields {
  display: flex;
  align-items: end;
  flex-wrap: wrap;
  gap: 12px 16px;
}
.cmcc-query-fields > .field {
  margin: 0;
}
.cmcc-query-fields > .cmcc-iccid-field {
  width: min(100%, 250px);
}
.cmcc-query-fields > .cmcc-account-field {
  width: min(100%, 280px);
}
.cmcc-query-fields > .cmcc-query-type {
  width: min(100%, 136px);
}
.cmcc-query-fields > .cmcc-buttons {
  justify-content: flex-start;
  margin-top: 0;
}
.cmcc-buttons {
  display: flex;
  align-items: flex-end;
  justify-content: flex-end;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: 20px;
}
.cmcc-sync {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-top: 16px;
}
.cmcc-result {
  border-top: 1px solid var(--border, #e2e8f0);
  padding-top: 16px;
}
.cmcc-result dl {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 10px 20px;
}
.cmcc-result dd {
  margin: 0;
  overflow-wrap: anywhere;
}
.cmcc-error {
  color: #b42318;
}
</style>

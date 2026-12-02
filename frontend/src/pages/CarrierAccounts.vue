<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { Plus, Radio, Search, Settings } from "lucide-vue-next";
import { request, date, type Row } from "../api/http";
import { useSession } from "../stores/session";
import DataPage from "./DataPage.vue";
import Modal from "../components/Modal.vue";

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
const canCreate = computed(() => session.can("carrier-accounts", "create"));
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
async function openEditor(create: boolean) {
  if (occupied.value) return;
  formError.value = "";
  opening.value = true;
  try {
    editId.value = create ? null : Number(accountId.value);
    form.value = create
      ? {
          name: "",
          supplier_id: "",
          api_enabled: 1,
          auth_method: "appid_password",
          api_app_code: "",
        }
      : (await request(`/cmcc/accounts/${editId.value}`)).data;
    form.value.api_password = "";
    form.value.api_access_key = "";
    form.value.api_secret_key = "";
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
      "api_enabled",
      "auth_method",
      "api_app_code",
      "api_password",
      "api_access_key",
      "api_secret_key",
    ])
      payload[key] = form.value[key];
    const response = await request(
      editId.value ? `/cmcc/accounts/${editId.value}` : "/cmcc/accounts",
      {
        method: editId.value ? "PUT" : "POST",
        body: JSON.stringify(payload),
      },
    );
    editing.value = false;
    form.value = {};
    result.value = null;
    notice.value = "账户配置已保存，可手动查询流量和卡状态。";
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
  <DataPage :key="version" />
  <section v-if="visible" class="cmcc-panel panel">
    <div class="cmcc-heading">
      <div>
        <h2><Radio :size="20" />中国移动接入与查询</h2>
        <p>配置移动账户，查询单卡实时流量与运营商状态。</p>
      </div>
      <button
        v-if="canCreate"
        class="button secondary"
        :disabled="occupied"
        @click="openEditor(true)"
      >
        <Plus :size="16" />新增移动账户
      </button>
    </div>
    <div v-if="error" class="alert error" role="alert">{{ error }}</div>
    <p v-if="notice" role="status">{{ notice }}</p>
    <form v-if="accounts.length" @submit.prevent="runQuery">
      <fieldset :disabled="occupied" class="cmcc-fields">
        <div class="form-grid">
          <label class="field"
            >移动账户<select v-model="accountId" @change="result = null">
              <option v-for="a in accounts" :key="a.id" :value="String(a.id)">
                {{ a.name }} ·
                {{ a.auth_method === "ak_sk" ? "AK/SK" : "AppID/Password"
                }}{{ Number(a.api_enabled) === 1 ? "" : "（未启用）" }}
              </option>
            </select></label
          >
          <label class="field"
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
          <label class="field"
            >查询内容<select v-model="query" @change="result = null">
              <option value="both">流量与卡状态</option>
              <option value="usage">流量</option>
              <option value="status">卡状态</option>
            </select></label
          >
          <div class="cmcc-buttons">
            <button
              v-if="canEdit"
              type="button"
              class="button secondary"
              @click="openEditor(false)"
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
          <dd>{{ result.reading.carrier_card_status }}</dd>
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
    :open="editing"
    :title="editId ? '配置移动账户' : '新增移动账户'"
    :busy="saving"
    @close="closeEditor"
  >
    <form @submit.prevent="save">
      <div v-if="formError" class="alert error" role="alert">
        {{ formError }}
      </div>
      <fieldset :disabled="saving" class="cmcc-fields form-grid">
        <label class="field"
          >账户名称<input v-model="form.name" required maxlength="200"
        /></label>
        <label class="field"
          >供应商编号<input
            v-model="form.supplier_id"
            required
            type="number"
            min="1"
            step="1"
          /><small>使用“供应商”页面中已有的供应商编号。</small></label
        >
        <label class="field"
          >鉴权方式<select v-model="form.auth_method">
            <option value="appid_password">AppID / Password</option>
            <option value="ak_sk">AK / SK</option>
          </select></label
        >
        <label class="field"
          >API 状态<select v-model="form.api_enabled">
            <option :value="1">启用</option>
            <option :value="0">停用</option>
          </select></label
        >
        <template v-if="form.auth_method === 'appid_password'">
          <label class="field"
            >AppID<input
              v-model="form.api_app_code"
              :required="Number(form.api_enabled) === 1"
              maxlength="200"
              autocomplete="off"
          /></label>
          <label class="field"
            >Password<input
              v-model="form.api_password"
              type="password"
              maxlength="500"
              autocomplete="new-password"
              :required="
                Number(form.api_enabled) === 1 && !form.api_password_configured
              "
            /><small>{{
              form.api_password_configured
                ? "已配置，留空保留现有密码。"
                : "填写移动平台提供的接口密码。"
            }}</small></label
          >
        </template>
        <template v-else>
          <label class="field"
            >Access Key<input
              v-model="form.api_access_key"
              type="password"
              maxlength="200"
              autocomplete="new-password"
              :required="
                Number(form.api_enabled) === 1 &&
                !form.api_access_key_configured
              "
            /><small v-if="form.api_access_key_configured"
              >已配置，留空保留。</small
            ></label
          >
          <label class="field"
            >Secret Key<input
              v-model="form.api_secret_key"
              type="password"
              maxlength="500"
              autocomplete="new-password"
              :required="
                Number(form.api_enabled) === 1 &&
                !form.api_secret_key_configured
              "
            /><small v-if="form.api_secret_key_configured"
              >已配置，留空保留。</small
            ></label
          >
        </template>
      </fieldset>
      <div class="cmcc-buttons">
        <button
          type="button"
          class="button secondary"
          :disabled="saving"
          @click="closeEditor"
        >
          取消</button
        ><button class="button primary" :disabled="saving">
          {{ saving ? "保存中…" : "保存配置" }}
        </button>
      </div>
    </form>
  </Modal>
</template>

<style scoped>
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
.cmcc-buttons {
  display: flex;
  align-items: flex-end;
  justify-content: flex-end;
  gap: 12px;
  flex-wrap: wrap;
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

<script setup lang="ts">
import { ref } from "vue";
import { useRoute } from "vue-router";
import { useSession } from "../stores/session";
import { request, type Row } from "../api/http";
import DataPage from "./DataPage.vue";
import Modal from "../components/Modal.vue";
const key = String(useRoute().params.resource),
  session = useSession();
const version = ref(0),
  busy = ref(false),
  error = ref(""),
  notice = ref("");
const login = ref<Row | null>(null),
  reset = ref<Row | null>(null),
  password = ref("");
const importing = ref(false),
  agents = ref<Row[]>([]),
  products = ref<Row[]>([]),
  agent = ref(""),
  ids = ref<number[]>([]),
  keyword = ref("");
async function loginAs() {
  if (!login.value) return;
  const popup = window.open("about:blank", "_blank");
  if (!popup) {
    error.value = "请允许弹出客户端窗口后重试";
    return;
  }
  popup.document.body.textContent = "正在登录客户端…";
  busy.value = true;
  error.value = "";
  try {
    const result = await request(`/agents/${login.value.id}/client-login`, {
      method: "POST",
    });
    popup.sessionStorage.setItem("iot_token", result.data.token);
    popup.sessionStorage.setItem("iot_area", "client");
    popup.opener = null;
    popup.location.replace("/client");
    login.value = null;
  } catch (e) {
    popup.close();
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function resetPassword() {
  busy.value = true;
  error.value = "";
  try {
    await request(`/admin-users/${reset.value!.id}`, {
      method: "PUT",
      body: JSON.stringify({ password: password.value }),
    });
    reset.value = null;
    password.value = "";
    notice.value = "密码已重置，原登录凭证已失效";
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function openImport() {
  busy.value = true;
  error.value = "";
  try {
    const r = (await request("/agent-products/form-options")).data;
    agents.value = r.agents;
    products.value = r.base_products.filter((p: Row) => p.status === "有效");
    agent.value = "";
    ids.value = [];
    keyword.value = "";
    importing.value = true;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
async function importProducts() {
  busy.value = true;
  error.value = "";
  try {
    const r = (
      await request("/agent-products/batch-import", {
        method: "POST",
        body: JSON.stringify({
          agent_id: Number(agent.value),
          base_product_ids: ids.value,
        }),
      })
    ).data;
    notice.value = `已导入${r.added.length}个套餐，跳过${r.skipped.length}个已有套餐`;
    importing.value = false;
    version.value++;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div v-if="error" class="alert error" role="alert">{{ error }}</div>
  <div v-if="notice" class="alert success" role="status">{{ notice }}</div>
  <DataPage :key="version">
    <template #table-actions
      ><div
        v-if="key === 'agent-products' && session.can(key, 'create')"
        class="heading-actions"
      >
        <button class="button" :disabled="busy" @click="openImport">
          导入通用套餐
        </button>
      </div></template
    >
    <template #row-actions="{ row }">
      <RouterLink
        v-if="key === 'suppliers' && session.can('carrier-accounts')"
        class="text-button"
        :to="{
          path: '/admin/carrier-accounts',
          query: { supplier_id: row.id, supplier_name: row.name },
        }"
        >运营商账户（{{ row.account_count ?? 0 }}）</RouterLink
      >
      <button
        v-if="key === 'admin-users' && session.can(key, 'edit')"
        class="text-button"
        @click="
          reset = row;
          password = '';
          error = '';
        "
      >
        重置密码
      </button>
    </template>
    <template #detail-actions="{ row }">
      <button v-if="key === 'agents' && session.can(key, 'edit')" class="button" :disabled="!row.account_enabled || row.status !== 1" @click="login = row; error = ''">客户端登录</button>
    </template>
  </DataPage>
  <Modal
    v-if="login"
    :open="true"
    :busy="busy"
    title="客户端登录"
    @close="login = null"
  >
    <template #actions>
      <button class="button primary" :disabled="busy" @click="loginAs">
        打开客户端
      </button>
    </template>
    <template #default
      ><p>
        以客户「{{
          login.name
        }}」身份打开客户端。后续操作使用该客户权限，并记录本次登录操作。
      </p>
      <p v-if="error" class="alert error">{{ error }}</p>
    </template>
  </Modal>
  <Modal
    v-if="reset"
    :open="true"
    :busy="busy"
    title="重置账号密码"
    @close="
      reset = null;
      password = '';
    "
  >
    <template #actions="{ formId }">
      <button class="button primary" :disabled="busy" :form="`${formId}-1`">
        确认重置
      </button>
    </template>
    <template #default="{ formId }"
      ><form @submit.prevent="resetPassword" :id="`${formId}-1`">
        <p>{{ reset.name }}（{{ reset.login_account }}）</p>
        <label class="field"
          >新密码<input
            v-model="password"
            type="password"
            minlength="12"
            maxlength="72"
            required
            autocomplete="new-password"
          /><span>至少12个字符；保存后该账号原登录凭证失效。</span></label
        >
        <p v-if="error" class="alert error">{{ error }}</p>
      </form>
    </template>
  </Modal>
  <Modal
    v-if="importing"
    :open="true"
    :busy="busy"
    title="导入通用套餐"
    wide
    @close="importing = false"
  >
    <template #actions="{ formId }">
      <button
        class="button primary"
        :disabled="busy || !agent || !ids.length"
        :form="`${formId}-1`"
      >
        确认导入 {{ ids.length }} 个套餐
      </button>
    </template>
    <template #default="{ formId }"
      ><form @submit.prevent="importProducts" :id="`${formId}-1`">
        <p>
          将选中套餐及套餐价、超额价、功能费、卡板价复制到客户；已有的关联会跳过，不覆盖客户已维护的价格。
        </p>
        <label class="field"
          >客户<select v-model="agent" required>
            <option value="">请选择客户</option>
            <option v-for="a in agents" :value="String(a.id)" :key="a.id">
              {{ a.name }}（{{ a.id }}）
            </option>
          </select></label
        >
        <label class="field"
          >搜索套餐<input v-model="keyword" placeholder="套餐名称"
        /></label>
        <div class="list-table table-scroll" style="max-height: 350px">
          <ColumnTable list-key="AdminLists-1" class="data-table">
            <thead>
              <tr>
                <th class="list-selection-heading">选择</th>
                <th>套餐名称</th>
                <th class="field-business">运营商</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="p in products.filter((p) =>
                  String(p.name).includes(keyword),
                )"
                :key="p.id"
              >
                <td>
                  <input
                    v-model="ids"
                    type="checkbox"
                    class="row-selection"
                    :value="Number(p.id)"
                    :aria-label="`选择${p.name}`"
                  />
                </td>
                <td>{{ p.name }}</td>
                <td>{{ p.carrier_type }}</td>
              </tr>
            </tbody>
          </ColumnTable>
        </div>
        <p v-if="error" class="alert error">{{ error }}</p>
      </form>
    </template>
  </Modal>
</template>

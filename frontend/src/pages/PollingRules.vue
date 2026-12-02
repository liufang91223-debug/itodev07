<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { Save, RefreshCw, Timer, Info } from "lucide-vue-next";
import { request, type Row } from "../api/http";
import { useSession } from "../stores/session";

interface Rule {
  rule_key: string;
  rule_name: string;
  rule_value: string;
  unit: string;
  units: string[];
  start_time: string;
  description: string;
  status: number;
  global_rule: boolean;
  continuous: boolean;
  deprecated: boolean;
}
const session = useSession();
const accounts = ref<Row[]>([]),
  accountId = ref("");
const rules = ref<Rule[]>([]),
  baseline = ref("");
const busy = ref(false),
  loading = ref(false),
  loaded = ref(false);
const error = ref(""),
  message = ref(""),
  notice = ref("");
const selectedAccount = computed(() =>
  accounts.value.find((a) => String(a.id) === accountId.value),
);
const editable = computed(
  () => session.actor === "admin" && session.can("api-call-rules", "edit"),
);
const dirty = computed(() => JSON.stringify(rules.value) !== baseline.value);
const groups = computed(() => [
  {
    title: "账户轮询与接口控制",
    subtitle: "此组配置仅作用于当前运营商账户。",
    items: rules.value.filter((r) => !r.global_rule && !r.deprecated),
  },
  {
    title: "平台定时任务",
    subtitle: "配置全局共用，保存后同步至全部运营商账户。时间按北京时间填写。",
    items: rules.value.filter((r) => r.global_rule),
  },
]);
function timeHint(rule: Rule) {
  return rule.unit === "月"
    ? "日-HH:mm，如 3-00:05"
    : rule.unit === "周"
      ? "星期-HH:mm，如 3-12:00（周三）"
      : "HH:mm，如 09:00";
}
function changeUnit(rule: Rule) {
  rule.start_time =
    rule.unit === "天" ? "00:00" : rule.unit === "月" ? "1-00:00" : "";
}
async function load() {
  if (!accountId.value) return;
  loading.value = true;
  loaded.value = false;
  rules.value = [];
  error.value = "";
  message.value = "";
  try {
    const result = await request(
      `/carrier-accounts/${accountId.value}/api-call-rules`,
    );
    rules.value = result.data.rules;
    notice.value = result.data.execution_notice;
    baseline.value = JSON.stringify(rules.value);
    loaded.value = true;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    loading.value = false;
  }
}
async function changeAccount(event: Event) {
  const select = event.target as HTMLSelectElement;
  if (
    dirty.value &&
    !window.confirm("当前修改尚未保存，切换账户将放弃修改。是否继续？")
  ) {
    select.value = accountId.value;
    return;
  }
  accountId.value = select.value;
  await load();
}
async function reload() {
  if (
    dirty.value &&
    !window.confirm("重新加载将放弃尚未保存的修改。是否继续？")
  )
    return;
  await load();
}
async function save() {
  busy.value = true;
  error.value = "";
  message.value = "";
  try {
    const result = await request(
      `/carrier-accounts/${accountId.value}/api-call-rules`,
      {
        method: "PUT",
        body: JSON.stringify({
          rules: rules.value
            .filter((r) => !r.deprecated)
            .map((r) => ({
              rule_key: r.rule_key,
              rule_value: String(r.rule_value),
              unit: r.unit,
              start_time: r.start_time,
              status: Number(r.status),
            })),
        }),
      },
    );
    rules.value = result.data.rules;
    baseline.value = JSON.stringify(rules.value);
    message.value =
      "配置已保存。平台定时任务已同步至全部账户；执行器尚未接入。";
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
onMounted(async () => {
  if (session.actor !== "admin" || !session.can("api-call-rules")) {
    error.value = "没有查看接口调用规则的权限";
    return;
  }
  loading.value = true;
  try {
    accounts.value = (await request<Row[]>("/api-call-rules/accounts")).data;
    accountId.value = accounts.value.length ? String(accounts.value[0].id) : "";
    if (accountId.value) await load();
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    loading.value = false;
  }
});
</script>

<template>
  <section class="polling-page">
    <div class="page-heading">
      <div>
        <span class="eyebrow"><Timer :size="15" /> API RULES</span>
        <h1>接口调用规则<span class="heading-dot">.</span></h1>
        <p>清晰安排每一次查询，让连接有条不紊。</p>
      </div>
      <div class="polling-actions">
        <button
          class="button secondary"
          :disabled="loading || busy || !loaded"
          @click="reload"
        >
          <RefreshCw :size="16" />重新加载
        </button>
        <button
          v-if="editable"
          class="button primary"
          :disabled="loading || busy || !loaded"
          @click="save"
        >
          <Save :size="16" />{{ busy ? "保存中…" : "保存配置" }}
        </button>
      </div>
    </div>
    <div v-if="error" class="alert error" role="alert">{{ error }}</div>
    <div v-if="message" class="polling-message" role="status">
      {{ message }}
    </div>
    <section class="panel polling-account">
      <label class="field"
        >运营商账户<select
          :value="accountId"
          :disabled="busy || loading || !accounts.length"
          @change="changeAccount"
        >
          <option v-if="!accounts.length" value="">暂无运营商账户</option>
          <option
            v-for="account in accounts"
            :key="account.id"
            :value="String(account.id)"
          >
            {{ account.name
            }}{{ account.carrier_type ? ` · ${account.carrier_type}` : "" }}
          </option>
        </select></label
      >
      <div v-if="selectedAccount" class="polling-account-meta">
        <span
          class="badge"
          :class="Number(selectedAccount.api_enabled) === 1 ? 'positive' : ''"
          >接口{{
            Number(selectedAccount.api_enabled) === 1 ? "已启用" : "未启用"
          }}</span
        ><span>{{
          selectedAccount.auth_method === "ak_sk"
            ? "AK / SK 签名"
            : "Token 认证"
        }}</span
        ><span v-if="dirty" class="badge">有未保存的修改</span>
      </div>
    </section>
    <div class="polling-notice">
      <Info :size="19" />
      <div>
        <strong>执行状态：待接入</strong>
        <p>
          {{
            notice ||
            "当前仅保存配置，运营商轮询与定时任务执行器尚未接入，保存后不会自动调用运营商或生成账单。"
          }}
        </p>
      </div>
    </div>
    <p v-if="loading" role="status">正在加载配置…</p>
    <div v-else-if="!accounts.length && !error" class="panel polling-empty">
      暂无运营商账户。接入运营商账户后，即可按账户配置轮询规则。
    </div>
    <template v-if="loaded">
      <p class="polling-help">
        轮询间隔为 0 表示连续轮询，停用请使用状态开关。天 /
        月按固定时点执行，沿用旧版调度方式。账户接口未启用时，可预先保存配置。
      </p>
      <section v-for="group in groups" :key="group.title" class="polling-group">
        <header>
          <h2>{{ group.title }}</h2>
          <p>{{ group.subtitle }}</p>
        </header>
        <div class="polling-grid">
          <article
            v-for="rule in group.items"
            :key="rule.rule_key"
            class="panel polling-rule"
            :data-rule="rule.rule_key"
          >
            <div class="polling-rule-heading">
              <h3>{{ rule.rule_name }}</h3>
              <label class="polling-toggle"
                ><input
                  v-model="rule.status"
                  type="checkbox"
                  :true-value="1"
                  :false-value="0"
                  :aria-label="`${rule.rule_name}启用`"
                  :disabled="
                    !editable ||
                    busy ||
                    rule.rule_key === 'token_refresh_interval'
                  "
                />启用</label
              >
            </div>
            <p>{{ rule.description }}</p>
            <div class="polling-inputs">
              <label
                v-if="!rule.global_rule && rule.rule_key !== 'reserved_6'"
                class="field"
                >{{ rule.continuous ? "间隔值" : "数值"
                }}<input
                  v-model="rule.rule_value"
                  type="number"
                  min="0"
                  max="1000000"
                  step="1"
                  :aria-label="`${rule.rule_name}数值`"
                  :disabled="!editable || busy"
              /></label>
              <label class="field"
                >单位<select
                  v-model="rule.unit"
                  :aria-label="`${rule.rule_name}单位`"
                  :disabled="!editable || busy || rule.units.length === 1"
                  @change="changeUnit(rule)"
                >
                  <option v-for="unit in rule.units" :key="unit" :value="unit">
                    {{ unit }}
                  </option>
                </select></label
              >
              <label
                v-if="['天', '月', '周'].includes(rule.unit)"
                class="field polling-time"
                >开始时间<input
                  v-model="rule.start_time"
                  :type="rule.unit === '天' ? 'time' : 'text'"
                  :aria-label="`${rule.rule_name}开始时间`"
                  :placeholder="timeHint(rule)"
                  maxlength="16"
                  :disabled="!editable || busy"
                /><small>{{ timeHint(rule) }}</small></label
              >
            </div>
            <small
              v-if="rule.continuous && String(rule.rule_value) === '0'"
              class="polling-rule-hint"
              >连续模式：完成一轮后继续下一轮。</small
            >
            <small
              v-if="rule.rule_key === 'token_refresh_interval'"
              class="polling-rule-hint"
              >启停由账户接口开关与认证方式决定，AK / SK 无需续期。</small
            >
          </article>
        </div>
      </section>
      <details class="panel polling-legacy">
        <summary>历史兼容规则（已废弃，不可编辑）</summary>
        <p
          v-for="rule in rules.filter((r) => r.deprecated)"
          :key="rule.rule_key"
        >
          <strong>{{ rule.rule_name }}</strong
          >：{{ rule.rule_value }}
          {{ rule.unit }}。实际状态轮询由“状态变更查询间隔”控制。
        </p>
      </details>
    </template>
  </section>
</template>

<style scoped>
.polling-actions,
.polling-account-meta,
.polling-rule-heading,
.polling-toggle,
.polling-inputs {
  display: flex;
  align-items: center;
  gap: 12px;
}
.polling-actions {
  flex-wrap: wrap;
}
.polling-account {
  padding: 22px;
  display: flex;
  align-items: center;
  gap: 24px;
  flex-wrap: wrap;
}
.polling-account > .field {
  width: min(100%, 380px);
}
.polling-account-meta {
  flex-wrap: wrap;
  color: #49545d;
  font-size: 12px;
}
.polling-notice {
  display: flex;
  gap: 12px;
  margin: 20px 0;
  padding: 17px 20px;
  border: 1px solid #e8d8b6;
  border-radius: 12px;
  background: #fffbef;
  color: #75541b;
}
.polling-notice > svg {
  flex-shrink: 0;
  margin-top: 2px;
}
.polling-notice p {
  margin: 7px 0 0;
  font-size: 13px;
  line-height: 1.8;
}
.polling-help {
  color: #52616a;
  font-size: 13px;
  line-height: 1.9;
}
.polling-group {
  margin: 28px 0;
}
.polling-group header {
  margin-bottom: 16px;
}
.polling-group h2 {
  font-size: 18px;
  color: #171c24;
  margin: 0 0 7px;
}
.polling-group header p {
  color: #62727c;
  font-size: 13px;
  margin: 0;
  line-height: 1.8;
}
.polling-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}
.polling-rule {
  padding: 22px;
  min-width: 0;
}
.polling-rule-heading {
  justify-content: space-between;
}
.polling-rule h3 {
  margin: 0;
  font-size: 15px;
  color: #171c24;
}
.polling-toggle {
  flex-shrink: 0;
  gap: 6px;
  font-size: 12px;
  color: #35424a;
}
.polling-toggle input {
  accent-color: #079b86;
  width: 16px;
  height: 16px;
}
.polling-rule > p {
  color: #62727c;
  font-size: 12px;
  line-height: 1.9;
  min-height: 45px;
}
.polling-inputs {
  align-items: flex-start;
  flex-wrap: wrap;
}
.polling-inputs > .field {
  flex: 1 1 90px;
  min-width: 0;
}
.polling-inputs > .polling-time {
  flex-basis: 160px;
}
.polling-time small,
.polling-rule-hint {
  color: #6b7982;
  font-size: 11px;
  line-height: 1.8;
}
.polling-rule-hint {
  display: block;
  margin-top: 10px;
}
.polling-legacy,
.polling-empty {
  padding: 22px;
  color: #5b6972;
  font-size: 13px;
  line-height: 1.9;
}
.polling-legacy summary {
  cursor: pointer;
  color: #303c45;
  font-weight: 400;
}
.polling-message {
  background: #e9f8f1;
  color: #156b50;
  padding: 14px 20px;
  border-radius: 10px;
  margin-bottom: 16px;
  font-size: 13px;
}
@media (max-width: 1050px) {
  .polling-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
@media (max-width: 600px) {
  .page-heading {
    flex-direction: column;
  }
  .polling-actions {
    width: 100%;
  }
  .polling-actions .button {
    flex: 1;
  }
  .polling-rule,
  .polling-account {
    padding: 18px;
  }
  .polling-rule h3 {
    font-size: 14px;
  }
  .polling-rule-heading {
    align-items: flex-start;
  }
  .polling-account-meta {
    gap: 8px;
  }
}
</style>

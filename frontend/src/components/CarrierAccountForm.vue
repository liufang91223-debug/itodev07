<script setup lang="ts">
import { computed, watch } from "vue";
import type { Row } from "../api/http";
const props = defineProps<{
  model: Row;
  suppliers: Row[];
  categories: Row[];
  busy: boolean;
}>();
const categoryLocked = computed(
  () => Number(props.model.active_query_job_count || 0) > 0,
);
const availableCategories = computed(() =>
  props.categories.filter(
    (c) =>
      c.account_type === props.model.account_type &&
      (c.account_type === "第三方API" ||
        c.carrier_type === props.model.carrier_type),
  ),
);
watch(
  [
    () => props.model.account_type,
    () => props.model.carrier_type,
    () => props.categories,
  ],
  () => {
    if (
      availableCategories.value.some(
        (c) => c.code === props.model.external_api_category,
      )
    )
      return;
    const match =
      availableCategories.value.find(
        (c) =>
          Number(c.status) === 1 &&
          (props.model.account_type !== "第三方API" ||
            c.handler === props.model.api_adapter),
      ) || availableCategories.value.find((c) => Number(c.status) === 1);
    props.model.external_api_category = match?.code || "";
  },
  { immediate: true },
);
watch(
  () => props.model.external_api_category,
  (code) => {
    const c = props.categories.find((c) => c.code === code);
    if (c?.account_type === "第三方API") {
      props.model.api_adapter = c.handler;
      props.model.auth_method = "ak_sk";
      if (c.handler === "SHANGHAI_YIXI" && !props.model.api_server_domain)
        props.model.api_server_domain = "http://global.anhuiyk.cn:8006";
    }
  },
  { immediate: true },
);
const isServerConfigured = computed(
  () =>
    props.model.account_type === "第三方API" &&
    ["YIRAN_CM", "KQL_EX"].includes(props.model.api_adapter),
);
const isYixi = computed(
  () =>
    props.model.account_type === "第三方API" &&
    props.model.api_adapter === "SHANGHAI_YIXI",
);
const protocolNames: Record<string, string> = {
  SHUORUAN_CMCC: "硕软移动",
  SHUORUAN_CT: "硕软电信",
  SHUORUAN_CU: "硕软联通",
  XUNZHONG: "讯众",
  SUNMAO: "孙茂（无流量查询）",
  HUAWEI_CT: "华为电信",
  SHANGHAI_YIXI: "上海伊息",
  YIRAN_CM: "意然CM",
  KQL_EX: "康琪乐EX",
};
watch(
  () => props.model.carrier_type,
  (carrier) => {
    if (carrier === "电信" && props.model.account_type !== "第三方API")
      props.model.auth_method = "ak_sk";
  },
);
watch(
  () => props.model.account_type,
  (type) => {
    if (type === "无API") props.model.api_enabled = 0;
    if (type === "第三方API") props.model.auth_method = "ak_sk";
  },
);
</script>

<template>
  <fieldset :disabled="busy" class="carrier-account-fields">
    <section class="account-section full">
      <h3>基本信息</h3>
      <div v-if="categoryLocked" class="alert" role="status">
        该账户有
        {{ model.active_query_job_count }}
        个未结束的查询任务，暂不能修改外部分类、账户类型和运营商种类。请等待任务全部结束，或取消任务并等待执行停止后，重新打开编辑。
      </div>
      <div class="form-grid">
        <label class="field"
          ><span>账户名称<b class="required"> *</b></span>
          <input
            v-model="model.name"
            required
            maxlength="200"
            placeholder="例如：移动-广州查询账户"
          />
        </label>
        <label class="field"
          ><span>所属供应商<b class="required"> *</b></span>
          <select v-model="model.supplier_id" required>
            <option value="" disabled>请选择供应商</option>
            <option
              v-for="supplier in suppliers"
              :key="supplier.id"
              :value="Number(supplier.id)"
            >
              {{ supplier.name }}{{ supplier.code ? `（${supplier.code}）` : ""
              }}{{ Number(supplier.status) === 2 ? "（停用）" : "" }}
            </option>
          </select>
          <small v-if="!suppliers.length"
            >暂无供应商，请先在基础资料的“供应商”页面维护。</small
          >
        </label>
        <label class="field"
          ><span>运营商种类<b class="required"> *</b></span>
          <select
            v-model="model.carrier_type"
            required
            :disabled="categoryLocked"
          >
            <option
              v-for="carrier in ['移动', '联通', '电信', '广电', '第三方']"
              :key="carrier"
              :value="carrier"
            >
              {{ carrier }}
            </option>
          </select>
        </label>
        <label class="field"
          >所属省市<input v-model="model.province_city" maxlength="100"
        /></label>
        <label class="field"
          >账户状态<select v-model="model.status">
            <option :value="1">有效</option>
            <option :value="0">无效</option>
          </select></label
        >
        <label class="field"
          >账户类型<select
            v-model="model.account_type"
            :disabled="categoryLocked"
          >
            <option>运营商API</option>
            <option>第三方API</option>
            <option>无API</option>
          </select></label
        >
        <label v-if="model.account_type !== '无API'" class="field"
          ><span>外部分类</span
          ><select
            v-model="model.external_api_category"
            :disabled="categoryLocked"
            :required="Number(model.api_enabled) === 1"
          >
            <option value="">请选择外部分类</option>
            <option
              v-for="c in availableCategories"
              :key="c.code"
              :value="c.code"
              :disabled="Number(c.status) !== 1"
            >
              {{ c.name }}（{{ c.code }}）{{
                Number(c.status) !== 1 ? "（停用）" : ""
              }}
            </option></select
          ><small
            >按分类选择鉴权、接口查询和数据处理逻辑。新增分类在“外部分类字典”中维护。</small
          ></label
        >
      </div>
    </section>
    <section class="account-section">
      <h3>联系信息</h3>
      <div class="form-grid">
        <label class="field"
          >联系人<input v-model="model.contact_person" maxlength="100"
        /></label>
        <label class="field"
          >联系电话<input
            v-model="model.contact_phone"
            type="tel"
            maxlength="20"
        /></label>
        <label class="field"
          >联系邮箱<input
            v-model="model.contact_email"
            type="email"
            maxlength="200"
        /></label>
      </div>
    </section>
    <section class="account-section">
      <h3>运营商平台登录</h3>
      <div class="form-grid">
        <label class="field"
          >运营商平台网址<input
            v-model="model.platform_url"
            type="url"
            maxlength="500"
            placeholder="https://"
        /></label>
        <label class="field"
          >运营商平台账号<input
            v-model="model.platform_account"
            maxlength="200"
            autocomplete="off"
        /></label>
        <label class="field"
          >运营商平台密码<input
            v-model="model.platform_password"
            type="password"
            maxlength="500"
            autocomplete="new-password"
          />
          <small>{{
            model.platform_password_configured
              ? "已配置，留空保留现有密码。"
              : "填写运营商网站的登录密码。"
          }}</small>
        </label>
      </div>
    </section>
    <section class="account-section full">
      <h3>接口查询凭据</h3>
      <p v-if="isServerConfigured" class="carrier-account-hint">
        {{ protocolNames[model.api_adapter] }} 使用服务端配置的 HTTPS BaseUrl
        和接口鉴权凭据。
      </p>
      <p v-else class="carrier-account-hint">
        填写运营商提供的接口凭据。网站登录账号与接口查询账号可能不同。
      </p>
      <div v-if="model.account_type === '第三方API'" class="form-grid">
        <label class="field"
          >供应商协议<input
            :value="
              protocolNames[model.api_adapter] ||
              model.api_adapter ||
              '请先选择外部分类'
            "
            readonly
          /><small>由外部分类决定。</small></label
        >
        <label v-if="!isServerConfigured" class="field"
          >供应商 API 地址<input
            v-model="model.api_server_domain"
            type="url"
            maxlength="500"
            :required="Number(model.api_enabled) === 1"
            placeholder="供应商提供的实际接口地址"
          /><small>{{
            isYixi
              ? "伊息平台根地址：http://global.anhuiyk.cn:8006；也支持文档完整 v1 查询地址。"
              : "硕软填写完整网关地址；Jasper 填写 SOAP 地址；其他协议填写平台根地址。"
          }}</small></label
        >
        <label
          v-if="
            ['HUAWEI_CT', 'JASPER', 'SHANGHAI_YIXI'].includes(model.api_adapter)
          "
          class="field"
          >{{
            isYixi
              ? "API_PWD（接口密码）"
              : model.api_adapter === "HUAWEI_CT"
                ? "API Credential（9位）"
                : "License Key"
          }}<input
            v-model="model.api_password"
            type="password"
            autocomplete="new-password"
            :required="
              Number(model.api_enabled) === 1 && !model.api_password_configured
            "
          /><small v-if="model.api_password_configured"
            >已配置，留空保留。</small
          ></label
        >
      </div>
      <div class="form-grid">
        <label class="field"
          >接口调用<select
            v-model="model.api_enabled"
            :disabled="model.account_type === '无API'"
          >
            <option :value="0">停用</option>
            <option :value="1">启用</option>
          </select></label
        >
        <label v-if="!isServerConfigured" class="field"
          >鉴权方式<select
            v-model="model.auth_method"
            :disabled="
              model.carrier_type === '电信' ||
              model.account_type === '第三方API'
            "
          >
            <option value="appid_password">AppID / Password</option>
            <option value="ak_sk">
              {{ isYixi ? "API_ID / API_KEY / API_PWD" : "AK / SK" }}
            </option>
          </select>
          <small v-if="model.carrier_type === '电信'"
            >电信账户使用 AK/SK 鉴权。</small
          >
        </label>
        <template
          v-if="!isServerConfigured && model.auth_method === 'appid_password'"
        >
          <label class="field"
            >查询账号（AppID）<input
              v-model="model.api_app_code"
              :required="Number(model.api_enabled) === 1"
              maxlength="200"
              autocomplete="off"
          /></label>
          <label class="field"
            >查询密码（Password）<input
              v-model="model.api_password"
              type="password"
              maxlength="500"
              autocomplete="new-password"
              :required="
                Number(model.api_enabled) === 1 &&
                !model.api_password_configured
              "
            />
            <small>{{
              model.api_password_configured
                ? "已配置，留空保留现有密码。"
                : "填写运营商接口提供的 Password。"
            }}</small>
          </label>
        </template>
        <template v-else-if="!isServerConfigured">
          <label class="field"
            >{{
              isYixi
                ? "API_ID（接口账号）"
                : model.account_type === "第三方API"
                  ? "API Key / 用户名"
                  : "Access Key"
            }}<input
              v-model="model.api_access_key"
              type="password"
              maxlength="200"
              autocomplete="new-password"
              :required="
                Number(model.api_enabled) === 1 &&
                !model.api_access_key_configured
              "
            /><small v-if="model.api_access_key_configured"
              >已配置，留空保留。</small
            ></label
          >
          <label class="field"
            >{{
              isYixi
                ? "API_KEY（XOR密钥）"
                : model.account_type === "第三方API"
                  ? "API Secret / 密码"
                  : "Secret Key"
            }}<input
              v-model="model.api_secret_key"
              type="password"
              maxlength="500"
              autocomplete="new-password"
              :required="
                Number(model.api_enabled) === 1 &&
                !model.api_secret_key_configured
              "
            /><small v-if="model.api_secret_key_configured"
              >已配置，留空保留。</small
            ></label
          >
        </template>
        <label v-if="model.carrier_type === '电信'" class="field"
          >电信客户编码<input v-model="model.cust_nbr" maxlength="50"
        /></label>
      </div>
    </section>
    <section class="account-section full billing">
      <h3>计费与停机保号</h3>
      <div class="form-grid">
        <label class="field"
          >计费周期日（每月几号）<input
            v-model="model.billing_cycle_day"
            type="number"
            min="1"
            max="31"
            required
        /></label>
        <label class="field"
          >提请销卡日（每月几号）<input
            v-model="model.cancel_card_day"
            type="number"
            min="1"
            max="31"
            required
        /></label>
        <label class="field"
          >普通卡停机保号时长（月）<input
            v-model="model.suspend_duration_normal"
            type="number"
            min="0"
            max="1200"
            required
        /></label>
        <label class="field"
          >NB卡停机保号时长（月）<input
            v-model="model.suspend_duration_nb"
            type="number"
            min="0"
            max="1200"
            required
        /></label>
      </div>
      <label class="field carrier-account-remarks"
        >备注<textarea v-model="model.remarks" maxlength="100000" rows="3" />
      </label>
    </section>
  </fieldset>
</template>

<style scoped>
.carrier-account-fields {
  padding: 0;
  margin: 0;
  border: 0;
  min-width: 0;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.account-section {
  min-width: 0;
  padding: 14px;
  border: 1px solid #e2ebed;
  border-radius: 10px;
  background: #fff;
}
.account-section.full {
  grid-column: 1 / -1;
}
.account-section h3 {
  margin: 0 0 12px;
  padding-bottom: 9px;
  border-bottom: 1px solid #edf2f3;
  color: #087e73;
  font-size: 15px;
  font-weight: 650;
}
.account-section .form-grid {
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px 14px;
}
.account-section.full .form-grid {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}
.account-section.billing .form-grid {
  grid-template-columns: repeat(4, minmax(0, 1fr));
}
.account-section .form-grid + .form-grid {
  margin-top: 12px;
}
.account-section .field {
  min-width: 0;
}
.account-section .field :is(input, select, textarea) {
  width: 100%;
  min-width: 0;
}
.carrier-account-hint {
  color: #42666b;
  background: #f0f8f7;
  border-radius: 6px;
  padding: 9px 12px;
  margin: 0 0 12px;
}
.carrier-account-remarks {
  margin-top: 12px;
}
@media (max-width: 800px) {
  .carrier-account-fields {
    grid-template-columns: minmax(0, 1fr);
  }
  .account-section.full .form-grid,
  .account-section.billing .form-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 480px) {
  .account-section .form-grid,
  .account-section.full .form-grid,
  .account-section.billing .form-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>

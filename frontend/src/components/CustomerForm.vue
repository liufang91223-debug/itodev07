<script setup lang="ts">
import { ref, watch } from "vue";
import { Plus, UsersRound } from "lucide-vue-next";
import type { Field } from "../resources";
import type { Row } from "../api/http";
import CustomerFields from "./CustomerFields.vue";
import DeleteConfirmation from "./DeleteConfirmation.vue";
import Modal from "./Modal.vue";
const props = defineProps<{
  fields: Field[];
  model: Row;
  busy: boolean;
  regions: Row[];
}>();
defineEmits<{ toggleAccount: [] }>();
const basic = [
  "name",
  "short_name",
  "manager_id",
  "phone",
  "legal_representative",
  "business_license_no",
  "registered_address",
  "registered_capital",
];
const logoError = ref("");
let logoReadVersion = 0;
function selectLogo(event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  if (!file) return;
  const version = ++logoReadVersion;
  logoError.value = "";
  if (!['image/png', 'image/jpeg'].includes(file.type) || file.size > 1024 * 1024) {
    logoError.value = "请选择不超过 1 MB 的 PNG 或 JPEG 图片。";
    return;
  }
  const reader = new FileReader();
  reader.onload = () => { if (version === logoReadVersion) props.model.logo_data = String(reader.result); };
  reader.onerror = () => { if (version === logoReadVersion) logoError.value = "图片读取失败，请重新选择。"; };
  reader.readAsDataURL(file);
}
function removeLogo() { logoReadVersion++; props.model.logo_data = ""; logoError.value = ""; }
const account = ["login_account", "login_password", "status"];
const pick = (keys: string[]) =>
  keys.flatMap((key) => props.fields.filter((f) => f.key === key));
function addContact() {
  props.model.contacts.push({
    name: "",
    phone: "",
    landline: "",
    department: "",
    email: "",
    province_code: "",
    city_code: "",
    district_code: "",
    address: "",
    is_default: props.model.contacts.length === 0,
  });
}
const deletingContact = ref<Row | null>(null);
const contactDetail = ref<Row | null>(null);
watch(
  () => props.model,
  () => (deletingContact.value = null),
);
function removeContact() {
  if (props.busy || !deletingContact.value) return;
  const index = props.model.contacts.indexOf(deletingContact.value);
  if (index >= 0) props.model.contacts.splice(index, 1);
  deletingContact.value = null;
  contactDetail.value = null;
}
function defaultContact(index: number) {
  props.model.contacts.forEach(
    (c: Row, i: number) => (c.is_default = i === index),
  );
}
const children = (nodes: Row[], code: string) =>
  nodes.find((n) => n.code === code)?.children || [];
const cities = (row: Row) => children(props.regions, row.province_code);
const districts = (row: Row) => children(cities(row), row.city_code);
function provinceChanged(row: Row) {
  row.city_code = "";
  row.district_code = "";
}
</script>
<template>
  <div v-if="Array.isArray(model.contacts)" class="customer-form">
    <section class="customer-section">
      <div class="section-heading">
        <h3>基本信息</h3>
        <span>带 * 为必填项</span>
      </div>
      <p
        v-if="!fields.find((f) => f.key === 'manager_id')?.options?.length"
        class="alert warning"
      >
        尚无在职客户经理，请先在<a
          href="/admin/business-persons"
          target="_blank"
          rel="noopener noreferrer"
          >基础资料 → 商务人员</a
        >中维护在职人员，再重新打开本弹窗。
      </p>
      <CustomerFields :fields="pick(basic)" :model="model" :busy="busy" />
      <div class="customer-logo-field">
        <span>客户 Logo</span>
        <img v-if="model.logo_data" :src="model.logo_data" alt="客户 Logo 预览" />
        <label class="button">{{ model.logo_data ? '更换图片' : '上传图片' }}<input type="file" accept="image/png,image/jpeg" :disabled="busy" @change="selectLogo" /></label>
        <button v-if="model.logo_data" type="button" class="button" :disabled="busy" @click="removeLogo">移除</button>
        <small>选填，仅一张 PNG 或 JPEG 图片，最大 1 MB；未上传时显示平台 Logo。</small>
        <small v-if="logoError" role="alert" class="customer-logo-error">{{ logoError }}</small>
      </div>
    </section>
    <section class="customer-section">
      <div class="section-heading">
        <div>
          <h3>联系人</h3>
          <p>按需添加联系人，同一客户最多设置一位默认联系人。</p>
        </div>
        <button
          class="button contact-add"
          type="button"
          :disabled="busy || model.contacts.length >= 100"
          @click="addContact"
        >
          <Plus :size="16" /> 添加联系人
        </button>
      </div>
      <div v-if="!model.contacts.length" class="contacts-empty">
        <UsersRound :size="24" /><span
          >暂无联系人，点击“＋ 添加联系人”后填写。</span
        >
      </div>
      <div
        v-else
        class="table-wrap customer-contacts-wrap"
        role="region"
        aria-label="客户联系人横向列表"
        tabindex="0"
      >
        <table class="customer-contacts-table">
          <thead>
            <tr>
              <th>联系人 <b class="required">*</b></th>
              <th>联系电话</th>
              <th>座机</th>
              <th>部门</th>
              <th>邮箱</th>
              <th>省 / 市 / 区</th>
              <th>详细地址</th>
              <th>默认</th>
              <th class="table-actions-heading">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="(contact, index) in model.contacts"
              :key="contact.id || `new-${index}`"
            >
              <td>
                <input
                  v-model="contact.name"
                  :aria-label="`联系人${index + 1}姓名`"
                  required
                  maxlength="100"
                  placeholder="必填"
                  :disabled="busy"
                />
              </td>
              <td>
                <input
                  v-model="contact.phone"
                  :aria-label="`联系人${index + 1}联系电话`"
                  type="tel"
                  maxlength="20"
                  :disabled="busy"
                />
              </td>
              <td>
                <input
                  v-model="contact.landline"
                  :aria-label="`联系人${index + 1}座机`"
                  type="tel"
                  maxlength="30"
                  :disabled="busy"
                />
              </td>
              <td>
                <input
                  v-model="contact.department"
                  :aria-label="`联系人${index + 1}部门`"
                  maxlength="100"
                  :disabled="busy"
                />
              </td>
              <td>
                <input
                  v-model="contact.email"
                  :aria-label="`联系人${index + 1}邮箱`"
                  type="email"
                  maxlength="100"
                  :disabled="busy"
                />
              </td>
              <td>
                <div class="contact-region-selects">
                  <select
                    v-model="contact.province_code"
                    :aria-label="`联系人${index + 1}省份`"
                    :disabled="busy"
                    @change="provinceChanged(contact)"
                  >
                    <option value="">请选择省份</option>
                    <option v-for="p in regions" :key="p.code" :value="p.code">
                      {{ p.name }}
                    </option>
                  </select>
                  <select
                    v-model="contact.city_code"
                    :aria-label="`联系人${index + 1}城市`"
                    :disabled="busy || !cities(contact).length"
                    :required="cities(contact).length > 0"
                    @change="contact.district_code = ''"
                  >
                    <option value="">
                      {{
                        contact.province_code && !cities(contact).length
                          ? "无下级数据"
                          : "请选择城市"
                      }}
                    </option>
                    <option
                      v-for="c in cities(contact)"
                      :key="c.code"
                      :value="c.code"
                    >
                      {{ c.name }}
                    </option>
                  </select>
                  <select
                    v-model="contact.district_code"
                    :aria-label="`联系人${index + 1}区县`"
                    :disabled="busy || !districts(contact).length"
                    :required="districts(contact).length > 0"
                  >
                    <option value="">
                      {{
                        contact.city_code && !districts(contact).length
                          ? "无下级数据"
                          : "请选择区县"
                      }}
                    </option>
                    <option
                      v-for="d in districts(contact)"
                      :key="d.code"
                      :value="d.code"
                    >
                      {{ d.name }}
                    </option>
                  </select>
                </div>
              </td>
              <td>
                <input
                  v-model="contact.address"
                  :aria-label="`联系人${index + 1}详细地址`"
                  maxlength="500"
                  :disabled="busy"
                />
              </td>
              <td class="contact-default-cell">
                <input
                  type="radio"
                  name="customer-default-contact"
                  :aria-label="`设联系人${index + 1}为默认`"
                  :checked="contact.is_default"
                  :disabled="busy"
                  @change="defaultContact(index)"
                />
              </td>
              <td class="table-actions">
                <div class="row-actions">
                  <button
                    type="button"
                    class="button"
                    :aria-label="`查看联系人${index + 1}详情`"
                    :disabled="busy"
                    @click="contactDetail = contact"
                  >
                    查看详情
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <small v-if="model.contacts.length" class="contact-scroll-hint"
        >左右滑动查看全部字段；省市区数据来自国家地名信息库，来源未提供的下级区划可在详细地址中补充。</small
      >
    </section>
    <section class="customer-section">
      <div class="section-heading"><h3>业务信息</h3></div>
      <CustomerFields
        :fields="
          fields.filter(
            (f) => !basic.includes(f.key) && !account.includes(f.key),
          )
        "
        :model="model"
        :busy="busy"
      />
    </section>
    <section class="customer-section">
      <div class="account-switch-panel">
        <div>
          <strong>登录账号</strong>
          <p>
            {{
              model.account_enabled
                ? "已开启，可配置账号、密码及账号状态。"
                : "默认关闭，开启后可维护账号和密码。"
            }}
          </p>
        </div>
        <div class="account-switch-control">
          <span>{{ model.account_enabled ? "开启" : "关闭" }}</span
          ><button
            type="button"
            role="switch"
            aria-label="开启账号"
            :aria-checked="!!model.account_enabled"
            class="account-switch"
            :class="{ active: model.account_enabled }"
            :disabled="busy"
            @click="$emit('toggleAccount')"
          >
            <span />
          </button>
        </div>
      </div>
      <CustomerFields
        v-if="model.account_enabled"
        :fields="pick(account)"
        :model="model"
        :busy="busy"
      />
    </section>
    <Modal
      :open="!!contactDetail"
      title="联系人详情"
      @close="contactDetail = null"
    >
      <template #actions>
        <div class="form-actions">
          <button
            type="button"
            class="button danger"
            :disabled="busy"
            @click="deletingContact = contactDetail"
          >
            删除</button
          ><button type="button" class="button modal-dismiss" @click="contactDetail = null">
            关闭
          </button>
        </div>
      </template>
      <template #default>
        <dl v-if="contactDetail" class="detail-grid">
          <div>
            <dt>姓名</dt>
            <dd>{{ contactDetail.name || "未填写姓名" }}</dd>
          </div>
          <div>
            <dt>电话</dt>
            <dd>{{ contactDetail.phone || "—" }}</dd>
          </div>
        </dl>
      </template>
    </Modal>
    <DeleteConfirmation
      :open="!!deletingContact"
      :message="`确认删除联系人「${deletingContact?.name || '未填写姓名'}」？${deletingContact?.is_default ? '该联系人为默认联系人，删除后可重新指定默认联系人。' : ''}删除将在保存客户信息后生效。`"
      :busy="busy"
      @close="deletingContact = null"
      @confirm="removeContact"
    />
  </div>
</template>

<style scoped>
.customer-logo-field { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; margin-top: 16px; }
.customer-logo-field img { width: 48px; height: 48px; object-fit: contain; border: 1px solid #e1e8eb; border-radius: 6px; }
.customer-logo-field label input { display: none; }
.customer-logo-field small { color: #74848b; }
.customer-logo-field .customer-logo-error { color: #c83737; }
</style>

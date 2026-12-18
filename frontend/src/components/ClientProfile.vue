<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { trackWorkspaceEdit } from "../layouts/workspacePages";
import { request, type Row } from "../api/http";
const profile = ref<Row>({}),
  original = ref<Row>({}),
  busy = ref(true),
  error = ref(""),
  notice = ref("");
const fields = [
  { key: "contact_person", label: "联系人", max: 50 },
  { key: "phone", label: "联系电话", max: 20 },
  { key: "email", label: "电子邮箱", max: 100 },
  { key: "city", label: "所在城市", max: 50 },
  { key: "remark", label: "备注", max: 256 },
];
trackWorkspaceEdit(computed(() => fields.some(({ key }) =>
  (profile.value[key] || "") !== (original.value[key] || ""),
)));
onMounted(async () => {
  try {
    profile.value = (await request("/profile")).data;
    original.value = { ...profile.value };
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
});
async function save() {
  busy.value = true;
  error.value = "";
  notice.value = "";
  try {
    const body = Object.fromEntries(
      fields.map((f) => [f.key, profile.value[f.key] || ""]),
    );
    await request("/profile", { method: "PUT", body: JSON.stringify(body) });
    original.value = body;
    notice.value = "个人资料已保存";
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <section class="panel password-panel">
    <header class="panel-heading">
      <div>
        <h2>个人资料</h2>
        <p>保持联系信息准确，便于及时处理业务。</p>
      </div>
    </header>
    <form @submit.prevent="save">
      <div class="form-grid">
        <label v-for="field in fields" :key="field.key" class="field"
          >{{ field.label
          }}<input
            v-model="profile[field.key]"
            :type="field.key === 'email' ? 'email' : 'text'"
            :maxlength="field.max"
            :disabled="busy"
        /></label>
      </div>
      <div v-if="error" class="alert error" role="alert">{{ error }}</div>
      <div v-if="notice" class="alert success" role="status">{{ notice }}</div>
      <div class="form-actions">
        <button class="button primary" :disabled="busy">
          {{ busy ? "正在处理…" : "保存个人资料" }}
        </button>
      </div>
    </form>
  </section>
</template>

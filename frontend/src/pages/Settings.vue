<script setup lang="ts">
import { computed, inject, ref, type Ref } from "vue";
import { trackWorkspaceEdit } from "../layouts/workspacePages";
import BrandLogo from "../components/BrandLogo.vue";
import ClientProfile from "../components/ClientProfile.vue";
import { useRouter } from "vue-router";
import { ShieldCheck, LockKeyhole } from "lucide-vue-next";
import { request } from "../api/http";
import { useSession } from "../stores/session";
import { clearSavedLogin } from "../stores/saved-login";
const session = useSession(),
  router = useRouter(),
  oldPassword = ref(""),
  newPassword = ref(""),
  confirm = ref(""),
  busy = ref(false),
  error = ref("");
const customerLogo = inject<Readonly<Ref<string | null>>>("customerLogo");

trackWorkspaceEdit(computed(() => !!(oldPassword.value || newPassword.value || confirm.value)));

async function save() {
  error.value = "";
  if (newPassword.value !== confirm.value) {
    error.value = "两次输入的新密码不一致";
    return;
  }
  if (new TextEncoder().encode(newPassword.value).length > 72) {
    error.value = "新密码的 UTF-8 编码不能超过72字节";
    return;
  }
  busy.value = true;
  try {
    await request("/auth/password", {
      method: "PUT",
      body: JSON.stringify({
        old_password: oldPassword.value,
        new_password: newPassword.value,
      }),
    });
    const area = session.actor;
    clearSavedLogin(area);
    session.clear();
    await router.replace(`/${area}/login?passwordChanged=1`);
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <section>
    <div class="page-heading">
      <div>
        <span class="eyebrow">MY ACCOUNT</span>
        <h1>账户设置<span class="heading-dot">.</span></h1>
        <p>管理你的登录信息，让日常使用更安心。</p>
      </div>
    </div>
    <div
      class="settings-grid"
      :class="{ 'client-settings-grid': session.actor === 'client' }"
    >
      <section class="panel settings-profile">
        <BrandLogo
          class="large-avatar account-logo"
          :src="session.actor === 'client' ? customerLogo : null"
        />
        <h2>{{ session.user?.name }}</h2>
        <span class="badge positive">{{
          session.isSuper
            ? "超级管理员"
            : session.actor === "admin"
              ? "平台管理员"
              : "客户账户"
        }}</span>
        <dl class="profile-info">
          <div>
            <dt>登录账号</dt>
            <dd>{{ session.user?.login_account || "—" }}</dd>
          </div>
          <div>
            <dt>账户编号</dt>
            <dd>{{ session.user?.id }}</dd>
          </div>
        </dl>
        <p class="security-note">
          <ShieldCheck :size="17" />请妥善保管账号密码
        </p>
      </section>
      <section class="panel password-panel">
        <header class="panel-heading">
          <div>
            <h2><LockKeyhole :size="19" />修改登录密码</h2>
            <p>修改后当前会话将退出，请使用新密码重新登录。</p>
          </div>
        </header>
        <form @submit.prevent="save">
          <label class="field"
            >当前密码<input
              v-model="oldPassword"
              type="password"
              autocomplete="current-password"
              required
              maxlength="1024"
              :disabled="busy" /></label
          ><label class="field"
            >新密码<input
              v-model="newPassword"
              type="password"
              autocomplete="new-password"
              minlength="12"
              maxlength="72"
              required
              :disabled="busy"
            /><small>至少12位字符，建议使用字母、数字和符号组合。</small></label
          ><label class="field"
            >确认新密码<input
              v-model="confirm"
              type="password"
              autocomplete="new-password"
              required
              minlength="12"
              maxlength="72"
              :disabled="busy"
          /></label>
          <div v-if="error" class="alert error" role="alert">{{ error }}</div>
          <div class="form-actions">
            <button class="button primary" :disabled="busy">
              {{ busy ? "正在保存…" : "保存新密码" }}
            </button>
          </div>
        </form>
      </section>
      <ClientProfile v-if="session.actor === 'client'" />
    </div>
  </section>
</template>

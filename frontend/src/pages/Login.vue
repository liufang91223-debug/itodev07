<script setup lang="ts">
import { ref, computed } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  ArrowRight,
  Radio,
  ShieldCheck,
  Network,
  Eye,
  EyeOff,
} from "lucide-vue-next";
import { useSession } from "../stores/session";
import BrandLogo from "../components/BrandLogo.vue";
const route = useRoute(),
  router = useRouter(),
  session = useSession();
const type = ref<"admin" | "client">(
  route.params.area === "client" ? "client" : "admin",
);
const account = ref(""),
  password = ref(""),
  visible = ref(false),
  busy = ref(false),
  error = ref("");
const title = computed(() =>
  type.value === "admin" ? "让连接，更有价值。" : "你的连接，尽在掌握。",
);
async function submit() {
  busy.value = true;
  error.value = "";
  try {
    await session.login(type.value, account.value.trim(), password.value);
    await router.replace(`/${type.value}`);
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <main class="login-page">
    <section class="login-story">
      <a class="brand" href="/"
        ><BrandLogo /> <span>砚云物联<small>YANYUN CONNECT</small></span></a
      >
      <div class="story-content">
        <span class="eyebrow"
          ><span class="live-dot" />万物互联 · 从容运营</span
        >
        <h1>{{ title }}</h1>
        <p>
          从一张卡，到每一个业务连接。<br />在清晰有序的工作台，轻松管理物联业务。
        </p>
        <div class="connection-art" aria-hidden="true">
          <div class="orbit orbit-one"></div>
          <div class="orbit orbit-two"></div>
          <div class="art-center"><Network :size="48" /></div>
          <span class="art-node node-one"><Radio /></span
          ><span class="art-node node-two"><ShieldCheck /></span
          ><span class="art-node node-three"><Network /></span>
        </div>
        <div class="story-tags">
          <span><ShieldCheck :size="17" /> 权限分级</span
          ><span><Network :size="17" /> 业务协同</span>
        </div>
      </div>
      <small class="login-copyright">砚云物联 · 让每一次连接简单一点</small>
    </section>
    <section class="login-panel">
      <form class="login-form" @submit.prevent="submit">
        <span class="eyebrow">WELCOME BACK</span>
        <h2>欢迎回来</h2>
        <p class="muted">登录你的账户，开启高效的一天。</p>
        <div
          v-if="route.query.passwordChanged"
          class="alert success"
          role="status"
        >
          密码已修改，请使用新密码登录。
        </div>
        <div class="segmented" aria-label="登录身份">
          <button
            type="button"
            :disabled="busy"
            :class="{ active: type === 'admin' }"
            @click="
              type = 'admin';
              error = '';
            "
          >
            管理端</button
          ><button
            type="button"
            :disabled="busy"
            :class="{ active: type === 'client' }"
            @click="
              type = 'client';
              error = '';
            "
          >
            客户端
          </button>
        </div>
        <label class="field"
          >登录账号<input
            v-model="account"
            name="username"
            autocomplete="username"
            placeholder="请输入登录账号"
            required
            maxlength="100"
            autofocus
            :disabled="busy" /></label
        ><label class="field"
          >登录密码<span class="password-input"
            ><input
              v-model="password"
              :type="visible ? 'text' : 'password'"
              name="password"
              autocomplete="current-password"
              placeholder="请输入登录密码"
              required
              maxlength="1024"
              :disabled="busy" /><button
              type="button"
              class="icon-button"
              :aria-label="visible ? '隐藏密码' : '显示密码'"
              @click="visible = !visible"
            >
              <component
                :is="visible ? EyeOff : Eye"
                :size="18"
              /></button></span
        ></label>
        <div v-if="error" class="alert error" role="alert">{{ error }}</div>
        <button
          type="submit"
          class="button primary login-submit"
          :disabled="busy"
        >
          {{ busy ? "正在登录…" : "登录工作台" }}<ArrowRight :size="18" />
        </button>
        <p class="login-hint">
          <ShieldCheck :size="15" /> 账号由平台管理员开通，如需帮助请联系管理员
        </p>
      </form>
    </section>
  </main>
</template>

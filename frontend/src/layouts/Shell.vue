<script setup lang="ts">
import { computed, ref, useId, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  LayoutDashboard,
  LogOut,
  Menu,
  X,
  Settings,
  ChevronRight,
  ChevronDown,
  ArrowUpRight,
  Bell,
} from "lucide-vue-next";
import { resources, resourceFor } from "../resources";
import { request, type Row } from "../api/http";
import BrandLogo from "../components/BrandLogo.vue";
import { useSession } from "../stores/session";
const session = useSession(),
  route = useRoute(),
  router = useRouter(),
  mobileOpen = ref(false);
const branding = ref<Row>({});
watch(() => [session.actor, session.user?.id], async ([actor], _previous, onCleanup) => {
  branding.value = {};
  if (actor !== "client") return;
  let active = true;
  onCleanup(() => { active = false; });
  try {
    const result = await request("/branding");
    if (active) branding.value = result.data;
  } catch { /* Keep the platform branding when customer branding is unavailable. */ }
}, { immediate: true });
const clientGroups: Record<string, string> = {
  products: "订单管理", "shopping-cart": "订单管理", orders: "订单管理",
  cards: "卡号管理", "agent-pools": "卡号管理", "expiry-management": "卡号管理",
  "sub-units": "单位管理", "card-transfers": "单位管理",
  wallets: "财务管理", "recharge-orders": "财务管理", "monthly-bills": "财务管理",
  "wallet-logs": "财务管理",
  addresses: "账户设置",
};
function groupFor(key: string) {
  return (session.actor === "client" && clientGroups[key]) || resources[key]?.group;
}
const groups = computed(() => {
  const result: Record<
    string,
    { key: string; item: (typeof resources)[string] }[]
  > = {};
  for (const [key, item] of Object.entries(resources)) {
    if (
      (session.actor === "client" && !item.client) ||
      (item.clientOnly && session.actor !== "client") ||
      (item.superOnly && !session.isSuper) ||
      !session.can(key)
    )
      continue;
    (result[groupFor(key)] ||= []).push({
      key,
      item: resourceFor(key, session.actor),
    });
  }
  return result;
});
const remindersOpen = ref(false),
  remindersBusy = ref(false),
  remindersError = ref(""),
  reminders = ref<Row[]>([]);
async function refreshReminders() {
  remindersBusy.value = true;
  remindersError.value = "";
  try {
    const result = await request("/cards/disconnect-manual/summary");
    reminders.value = result.data.reminders || [];
  } catch (e) {
    remindersError.value = (e as Error).message;
  } finally {
    remindersBusy.value = false;
  }
}
function toggleReminders() {
  remindersOpen.value = !remindersOpen.value;
  if (remindersOpen.value) void refreshReminders();
}
const expandedGroup = ref<string | null>(null);
const navigationId = useId();
watch(
  () => route.params.resource,
  (resource) => {
    const group = groupFor(String(resource));
    expandedGroup.value = group && groups.value[group] ? group : null;
  },
  { immediate: true },
);
function toggleGroup(group: string) {
  expandedGroup.value = expandedGroup.value === group ? null : group;
}
const title = computed(() =>
  route.params.resource
    ? resourceFor(String(route.params.resource), session.actor)?.title
    : route.path.endsWith("settings")
      ? "账户设置"
      : "工作台",
);
function logout() {
  const actor = session.actor;
  session.clear();
  router.replace(`/${actor}/login`);
}
</script>
<template>
  <div class="app-shell">
    <button
      v-if="mobileOpen"
      class="sidebar-scrim"
      aria-label="关闭导航"
      @click="mobileOpen = false"
    ></button>
    <aside class="sidebar" :class="{ open: mobileOpen }">
      <RouterLink class="brand" :to="`/${session.actor}`"
        ><BrandLogo :src="session.actor === 'client' ? branding.logo_data : null" />
        <span>{{ (session.actor === 'client' && branding.short_name) || '砚云物联' }}<small v-if="session.actor !== 'client' || !branding.short_name">YANYUN CONNECT</small></span></RouterLink
      ><button
        class="icon-button mobile-close"
        aria-label="关闭导航"
        @click="mobileOpen = false"
      >
        <X :size="20" />
      </button>
      <div class="workspace-tag">
        <span class="live-dot" />{{
          session.actor === "admin" ? "物联业务管理平台" : "客户服务中心"
        }}
      </div>
      <nav class="navigation" aria-label="主导航">
        <RouterLink
          v-if="session.can('dashboard')"
          :to="`/${session.actor}`"
          class="nav-item"
          exact-active-class="selected"
          @click="mobileOpen = false"
          ><LayoutDashboard :size="19" />工作台</RouterLink
        >
        <section
          v-for="(items, group, index) in groups"
          :key="group"
          class="nav-group"
        >
          <h2>
            <button
              type="button"
              class="nav-group-toggle"
              :aria-expanded="expandedGroup === group"
              :aria-controls="`${navigationId}-group-${index}`"
              @click="toggleGroup(group)"
            >
              {{ group }}
              <ChevronDown
                :size="16"
                class="nav-group-arrow"
                :class="{ expanded: expandedGroup === group }"
              />
            </button>
          </h2>
          <div
            v-show="expandedGroup === group"
            :id="`${navigationId}-group-${index}`"
            class="nav-group-items"
          >
            <RouterLink
              v-for="{ key, item } in items"
              :key="key"
              :to="`/${session.actor}/${key}`"
              class="nav-item"
              active-class="selected"
              @click="mobileOpen = false"
              ><component :is="item.icon" :size="18" />{{ item.title
              }}<ChevronRight class="nav-chevron" :size="14"
            /></RouterLink>
          </div>
        </section>
      </nav>
      <div class="sidebar-footer">
        <BrandLogo />
        <div>连接每一种可能<small>CONNECTED TO POSSIBILITIES</small></div>
        <ArrowUpRight :size="16" />
      </div>
    </aside>
    <div class="main-shell">
      <header class="topbar">
        <div class="breadcrumb">
          <button
            class="icon-button mobile-menu"
            aria-label="打开导航"
            @click="mobileOpen = true"
          >
            <Menu :size="22" /></button
          ><span>{{ session.actor === "admin" ? "运营平台" : "客户中心" }}</span
          ><ChevronRight :size="14" /><strong>{{ title }}</strong>
        </div>
        <div class="topbar-actions">
          <div
            v-if="session.actor === 'admin' && session.can('cards')"
            class="reminder-wrap"
          >
            <button
              class="icon-button"
              aria-label="人工处置提醒"
              :aria-expanded="remindersOpen"
              @click="toggleReminders"
            >
              <Bell :size="19" />
            </button>
            <div v-if="remindersOpen" class="reminder-panel">
              <div class="reminder-heading">
                <strong>人工处置提醒</strong
                ><button
                  type="button"
                  :disabled="remindersBusy"
                  @click="refreshReminders"
                >
                  刷新
                </button>
              </div>
              <p v-if="remindersError" class="error" role="alert">
                {{ remindersError }}
              </p>
              <p v-else-if="remindersBusy">加载中…</p>
              <p v-else-if="!reminders.length">暂无待处理提醒</p>
              <RouterLink
                to="/admin/card-followup?tab=notifications"
                class="reminder-item"
                @click="remindersOpen = false"
              >查看卡状态站内信</RouterLink>
              <RouterLink
                v-for="item in reminders"
                :key="item.key"
                :to="item.target_route"
                class="reminder-item"
                @click="remindersOpen = false"
                ><strong>{{ item.title }}</strong
                ><small>{{ item.desc }}</small></RouterLink
              >
            </div>
          </div>
          <span class="today">{{
            new Intl.DateTimeFormat("zh-CN", {
              month: "long",
              day: "numeric",
              weekday: "long",
              timeZone: "Asia/Shanghai",
            }).format(new Date())
          }}</span
          ><RouterLink
            v-if="session.actor === 'admin' || session.can('settings')"
            :to="`/${session.actor}/settings`"
            class="icon-button"
            aria-label="账户设置"
            ><Settings :size="19"
          /></RouterLink>
          <div class="profile">
            <span class="avatar">{{
              session.user?.name?.slice(0, 1) || "砚"
            }}</span>
            <div>
              <strong>{{ session.user?.name }}</strong
              ><small>{{
                session.isSuper
                  ? "超级管理员"
                  : session.actor === "client"
                    ? "客户账户"
                    : "平台管理员"
              }}</small>
            </div>
          </div>
          <button
            class="icon-button"
            aria-label="退出登录"
            title="退出登录"
            @click="logout"
          >
            <LogOut :size="18" />
          </button>
        </div>
      </header>
      <main class="page-content">
        <RouterView :key="route.fullPath.split('?')[0]" />
      </main>
    </div>
  </div>
</template>

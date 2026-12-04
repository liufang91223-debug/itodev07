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
} from "lucide-vue-next";
import { resources, resourceFor } from "../resources";
import BrandLogo from "../components/BrandLogo.vue";
import { useSession } from "../stores/session";
const session = useSession(),
  route = useRoute(),
  router = useRouter(),
  mobileOpen = ref(false);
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
    (result[item.group] ||= []).push({
      key,
      item: resourceFor(key, session.actor),
    });
  }
  return result;
});
const expandedGroup = ref<string | null>(null);
const navigationId = useId();
watch(
  () => route.params.resource,
  (resource) => {
    const group = resources[String(resource)]?.group;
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
        ><BrandLogo />
        <span>砚云物联<small>YANYUN CONNECT</small></span></RouterLink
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
          <span class="today">{{
            new Intl.DateTimeFormat("zh-CN", {
              month: "long",
              day: "numeric",
              weekday: "long",
              timeZone: "Asia/Shanghai",
            }).format(new Date())
          }}</span
          ><RouterLink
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
      <footer class="page-footer">
        砚云物联<span>让连接简单，让运营从容。</span>
      </footer>
    </div>
  </div>
</template>

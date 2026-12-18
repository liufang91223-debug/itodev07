<script setup lang="ts">
import { useWarningConfirmation } from "../components/warningConfirmation";
import Modal from "../components/Modal.vue";
import { computed, markRaw, nextTick, onScopeDispose, provide, ref, shallowReactive, useId, watch } from "vue";
import { isNavigationFailure, NavigationFailureType, useRoute, useRouter, type RouteLocationNormalizedLoaded } from "vue-router";
import {
  LayoutDashboard,
  LogOut,
  Menu,
  X,
  Settings,
  ChevronRight,
  ChevronLeft,
  ChevronDown,
  ArrowUpRight,
  Bell,
} from "lucide-vue-next";
import { resources, resourceFor } from "../resources";
import { request, type Row } from "../api/http";
import { workspaceView, type WorkspacePage } from "./workspacePages";
import BrandLogo from "../components/BrandLogo.vue";
import { useSession } from "../stores/session";
const session = useSession(),
  route = useRoute(),
  router = useRouter(),
  mobileOpen = ref(false);
const branding = ref<Row>({});
const customerLogo = computed<string | null>(
  () => branding.value.logo_data || null,
);
provide("customerLogo", customerLogo);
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
const reminderTrigger = ref<HTMLButtonElement | null>(null),
  remindersOpen = ref(false),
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
function closeReminders() {
  remindersOpen.value = false;
  reminderTrigger.value?.focus();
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
const confirmDiscard = useWarningConfirmation();
const tabLimit = 20;
const liveLimit = 8;
const tabs = shallowReactive<WorkspacePage[]>([]);
const recentlyUsed = ref<string[]>([]);
const tabNotice = ref("");
const tabLimitOpen = ref(false);
const tabStrip = ref<HTMLElement>();
const canScrollLeft = ref(false);
const canScrollRight = ref(false);
let nextTab = 0;
const pathKey = (path: string) => path.replace(/\/$/, "");
const activePath = computed(() => pathKey(route.path));
const activeTab = computed(() => tabs.find((tab) => tab.path === activePath.value));
const cachedNames = computed(() => tabs.filter((tab) =>
  recentlyUsed.value.slice(0, liveLimit).includes(tab.path) || tab.dirty(),
).map((tab) => tab.name));

watch(cachedNames, (names) => {
  for (const tab of tabs) tab.capture = !names.includes(tab.name);
});

function canOpen(location: RouteLocationNormalizedLoaded) {
  const resource = String(location.params.resource || "");
  const item = resources[resource];
  if (location.params.area !== session.actor || !session.user) return false;
  if (!resource) return session.actor === "client" || location.path.endsWith("/settings") || session.can("dashboard");
  return !!item && (session.actor !== "client" || (item.client && resource !== "announcements")) &&
    (!item.clientOnly || session.actor === "client") &&
    (!item.superOnly || session.isSuper) && session.can(resource);
}
function removeTab(tab: WorkspacePage) {
  const index = tabs.indexOf(tab);
  if (index >= 0) tabs.splice(index, 1);
  recentlyUsed.value = recentlyUsed.value.filter((path) => path !== tab.path);
}
function syncTab(location: RouteLocationNormalizedLoaded) {
  if (!canOpen(location)) return;
  const path = pathKey(location.path);
  let tab = tabs.find((item) => item.path === path);
  if (!tab) {
    const resource = String(location.params.resource || "");
    const title = resource
      ? resourceFor(resource, session.actor).title
      : path.endsWith("/settings") ? "账户设置" : "工作台";
    tab = shallowReactive({
      path, route: location, title: location.params.productId ? `${title} #${location.params.productId}` : title,
      name: `WorkspacePage${++nextTab}`, view: {} as WorkspacePage["view"],
      state: new Map<string, unknown>(), dirty: () => false, capture: false, scroll: 0, tableScroll: [],
    });
    tab.view = markRaw(workspaceView(tab));
    tabs.push(tab);
  } else if (tab.route.fullPath !== location.fullPath) {
    tab.route = location;
    tab.state.clear();
  }
  recentlyUsed.value = [path, ...recentlyUsed.value.filter((item) => item !== path)];
}
function menuTarget(path: string) {
  return tabs.find((tab) => tab.path === path)?.route.fullPath ?? path;
}
function updateTabArrows() {
  const strip = tabStrip.value;
  if (!strip) return;
  canScrollLeft.value = strip.scrollLeft > 1;
  canScrollRight.value = strip.scrollLeft + strip.clientWidth < strip.scrollWidth - 1;
}
function scrollTabs(direction: number) {
  tabStrip.value?.scrollBy({ left: direction * 240, behavior: "smooth" });
}
function revealTab() {
  const strip = tabStrip.value;
  const selected = strip?.querySelector<HTMLElement>(".workspace-tab.active");
  if (strip && selected) {
    const offset = selected.offsetLeft - strip.scrollLeft;
    if (offset < 0) strip.scrollLeft += offset;
    else if (offset + selected.offsetWidth > strip.clientWidth)
      strip.scrollLeft += offset + selected.offsetWidth - strip.clientWidth;
  }
  updateTabArrows();
}
watch(tabStrip, (strip, _old, onCleanup) => {
  if (!strip) return;
  const observer = new ResizeObserver(revealTab);
  observer.observe(strip.parentElement ?? strip);
  onCleanup(() => observer.disconnect());
});
const stopGuard = router.beforeResolve(async (to) => {
  if (to.matched[0] !== route.matched[0]) return true;
  const existing = tabs.find((item) => item.path === pathKey(to.path));
  if (existing && existing !== activeTab.value) {
    try {
      await session.restore(true);
    } catch {
      tabNotice.value = "暂时无法验证账户权限，请重试。";
      return false;
    }
    if (!canOpen(to)) {
      tabNotice.value = "当前账户无法访问该页面。";
      return false;
    }
  }
  if (canOpen(to) && !existing && tabs.length >= tabLimit) {
    tabLimitOpen.value = true;
    return false;
  }
  return true;
});
const stopAfter = router.afterEach((to, from, failure) => {
  if (failure || to.matched[0] !== from.matched[0]) return;
  const previous = tabs.find((tab) => tab.path === pathKey(from.path));
  if (previous) previous.scroll = window.scrollY;
  tabNotice.value = "";
  syncTab(to);
  if (pathKey(to.path) !== pathKey(from.path)) {
    const scroll = activeTab.value?.scroll ?? 0;
    void nextTick(() => window.scrollTo(0, scroll));
  }
});
onScopeDispose(stopGuard);
onScopeDispose(stopAfter);
watch(() => [session.actor, session.user?.id, session.user?.agent_id, session.user?.unit_id, session.user?.agent_level, session.user?.parent_id].join("/"), () => {
  tabs.splice(0);
  recentlyUsed.value = [];
  if (session.user) void router.replace(`/${session.actor}`);
}, { flush: "sync" });
watch(() => [session.permissions, session.isSuper], () => {
  for (const tab of [...tabs]) if (!canOpen(tab.route)) removeTab(tab);
  if (session.user && !canOpen(route) && route.params.area === session.actor)
    void router.replace(`/${session.actor}`);
}, { flush: "sync" });
watch(() => [activePath.value, tabs.length], revealTab, { flush: "post" });
syncTab(router.currentRoute.value);
async function closeTab(tab: WorkspacePage) {
  if (tab.dirty() && !(await confirmDiscard("关闭此页签将放弃未保存的修改。"))) return;
  if (!tabs.includes(tab)) return;
  if (tab === activeTab.value) {
    const next = recentlyUsed.value.find((path) => path !== tab.path);
    const target = next ? menuTarget(next) : `/${session.actor}`;
    const failure = await router.replace(target);
    if (isNavigationFailure(failure, NavigationFailureType.duplicated)) {
      removeTab(tab);
      syncTab(router.currentRoute.value);
      window.scrollTo(0, 0);
      return;
    }
    if (failure) return;
  }
  removeTab(tab);
  tabNotice.value = "";
}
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
      <RouterLink class="brand" :to="menuTarget(`/${session.actor}`)"
        ><BrandLogo :src="session.actor === 'client' ? customerLogo : null" />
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
          session.actor === "admin" ? "ERP管理平台" : "CRM管理中心"
        }}
      </div>
      <nav class="navigation" aria-label="主导航">
        <RouterLink
          v-if="session.actor === 'client' || session.can('dashboard')"
          :to="menuTarget(`/${session.actor}`)"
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
              :to="menuTarget(`/${session.actor}/${key}`)"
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
      <header class="topbar workspace-topbar">
        <div class="workspace-navigation">
          <button class="icon-button mobile-menu" aria-label="打开导航" @click="mobileOpen = true">
            <Menu :size="22" />
          </button>
          <nav class="workspace-tabs" aria-label="已打开页面">
            <div ref="tabStrip" class="workspace-tab-strip" @scroll.passive="updateTabArrows">
              <div v-for="tab in tabs" :key="tab.name" class="workspace-tab" :class="{ active: tab === activeTab }">
                <RouterLink :to="tab.route.fullPath" :title="tab.title"
                  :aria-current="tab === activeTab ? 'page' : undefined">{{ tab.title }}</RouterLink>
                <button type="button" :aria-label="`关闭${tab.title}页签`" :title="`关闭${tab.title}`"
                  @click="closeTab(tab)"><X :size="14" /></button>
              </div>
            </div>
            <div class="workspace-tab-controls" v-show="canScrollLeft || canScrollRight">
              <button type="button" class="workspace-scroll" aria-label="向左滑动页签"
                :disabled="!canScrollLeft" @click="scrollTabs(-1)"><ChevronLeft :size="16" /></button>
              <button type="button" class="workspace-scroll" aria-label="向右滑动页签"
                :disabled="!canScrollRight" @click="scrollTabs(1)"><ChevronRight :size="16" /></button>
            </div>
          </nav>
        </div>
        <div class="topbar-actions">
          <div
            v-if="session.actor === 'admin' && session.can('cards')"
            class="reminder-wrap"
            @keydown.esc.stop="closeReminders"
          >
            <button
              class="icon-button"
              ref="reminderTrigger"
              type="button"
              aria-label="人工处置提醒"
              :aria-expanded="remindersOpen"
              @click="toggleReminders"
            >
              <Bell :size="19" />
            </button>
            <div v-if="remindersOpen" class="reminder-panel">
              <div class="reminder-heading">
                <strong>人工处置提醒</strong>
                <div class="reminder-actions">
                  <button
                    class="button"
                    type="button"
                    :disabled="remindersBusy"
                    @click="refreshReminders"
                  >
                    刷新
                  </button>
                  <button
                    class="icon-button"
                    type="button"
                    aria-label="关闭人工处置提醒"
                    title="关闭"
                    @click="closeReminders"
                  >
                    <X :size="17" />
                  </button>
                </div>
              </div>
              <p v-if="remindersError" class="alert error" role="alert">
                {{ remindersError }}
              </p>
              <p v-else-if="remindersBusy" class="reminder-status" role="status">
                加载中…
              </p>
              <p v-else-if="!reminders.length" class="reminder-status" role="status">
                暂无待处理提醒
              </p>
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
            :to="menuTarget(`/${session.actor}/settings`)"
            class="icon-button"
            aria-label="账户设置"
            ><Settings :size="19"
          /></RouterLink>
          <div class="profile">
            <BrandLogo
              class="avatar account-logo"
              :src="session.actor === 'client' ? customerLogo : null"
            />
            <strong>{{ session.user?.name }}</strong>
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
      <Modal warning :open="tabLimitOpen" title="已达到页签上限" @close="tabLimitOpen = false">
        <p>已打开 <strong>{{ tabLimit }} 个页签</strong>。请关闭一个页签后，再打开新页面。</p>
        <template #footer>
          <button type="button" class="button warning-confirm" autofocus @click="tabLimitOpen = false">知道了</button>
        </template>
      </Modal>
      <main class="page-content">
        <p v-if="tabNotice" class="alert" role="status">{{ tabNotice }}</p>
        <RouterView v-slot="{ Component, route: current }">
          <KeepAlive :include="cachedNames">
            <component v-if="activeTab && canOpen(current)" :is="activeTab.view" :key="activeTab.name" :component="Component" />
          </KeepAlive>
          <p v-if="!activeTab && session.user" class="alert" role="status">当前账户无法访问该页面。</p>
        </RouterView>
      </main>
    </div>
  </div>
</template>

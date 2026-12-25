import TaskRecords from "./pages/TaskRecords.vue";
import AdminLists from "./pages/AdminLists.vue";
import MonthlyBills from "./pages/MonthlyBills.vue";
import { createRouter, createWebHistory } from "vue-router";
import { useSession } from "./stores/session";
import Shell from "./layouts/Shell.vue";
import Login from "./pages/Login.vue";
import Dashboard from "./pages/Dashboard.vue";
import DataPage from "./pages/DataPage.vue";
import Settings from "./pages/Settings.vue";
import NotFound from "./pages/NotFound.vue";
import WalletPage from "./pages/Wallet.vue";
import Purchasing from "./pages/Purchasing.vue";
import ProductPurchase from "./pages/ProductPurchase.vue";
import PollingRules from "./pages/PollingRules.vue";
import CarrierAccounts from "./pages/CarrierAccounts.vue";
import CarrierProducts from "./pages/CarrierProducts.vue";
import CarrierTrafficPools from "./pages/CarrierTrafficPools.vue";
import Inventory from "./pages/Inventory.vue";
import Orders from "./pages/Orders.vue";
import CardFollowup from "./pages/CardFollowup.vue";
import Cards from "./pages/Cards.vue";
import ClientPools from "./pages/ClientPools.vue";
import ClientExpiry from "./pages/ClientExpiry.vue";
import { resources } from "./resources";
export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: "/login", redirect: "/admin/login" },
    { path: "/:area(admin|client)/login", component: Login },
    {
      path: "/:area(admin|client)",
      component: Shell,
      children: [
        { path: "", component: Dashboard },
        { path: "settings", component: Settings },
        {
          path: ":resource(base-carrier-products)",
          component: CarrierProducts,
          beforeEnter: (to) => (to.params.area === "admin" ? true : "/client"),
        },
        {
          path: ":resource(sim-card-inventories)",
          component: Inventory,
          beforeEnter: (to) => (to.params.area === "admin" ? true : "/client"),
        },
        {
          path: ":resource(carrier-traffic-pools)",
          component: CarrierTrafficPools,
          beforeEnter: (to) => (to.params.area === "admin" ? true : "/client"),
        },
        {
          path: ":resource(carrier-accounts)",
          component: CarrierAccounts,
          beforeEnter: (to) => (to.params.area === "admin" ? true : "/client"),
        },
        {
          path: ":resource(api-call-rules)",
          component: PollingRules,
          beforeEnter: (to) => (to.params.area === "admin" ? true : "/client"),
        },
        { path: ":resource(cards)", component: Cards },
        {
          path: ":resource(card-followup)",
          component: CardFollowup,
          beforeEnter: (to) =>
            to.params.area === "admin" && useSession().can("cards") ? true : "/404",
        },
        {
          path: ":resource(agent-pools)",
          component: ClientPools,
          beforeEnter: (to) => (to.params.area === "client" ? true : "/admin"),
        },
        {
          path: ":resource(expiry-management)", component: ClientExpiry,
          beforeEnter: (to) => (to.params.area === "client" ? true : "/admin"),
        },
        {
          path: ":resource(async-tasks)",
          component: TaskRecords,
          beforeEnter: (to) => (to.params.area === "admin" ? true : "/client"),
        },
        { path: ":resource(monthly-bills)", component: MonthlyBills },
        {
          path: ":resource(agents|suppliers|agent-products|admin-users)",
          component: AdminLists,
          beforeEnter: (to) => (to.params.area === "admin" ? true : "/client"),
        },
        { path: ":resource(orders)", component: Orders },
        { path: ":resource(wallets)", component: WalletPage },
        {
          path: ":resource(products)/:productId(\\d+)",
          component: ProductPurchase,
          beforeEnter: (to) => (to.params.area === "client" ? true : "/admin"),
        },
        {
          path: ":resource(products|shopping-cart|addresses)",
          component: Purchasing,
        },
        {
          path: ":resource",
          component: DataPage,
          beforeEnter: (to) =>
            resources[String(to.params.resource)] ? true : "/404",
        },
      ],
    },
    {
      path: "/",
      redirect: "/admin",
    },
    { path: "/:pathMatch(.*)*", component: NotFound },
  ],
});
router.beforeEach(async (to) => {
  if (to.path.endsWith("/login") || to.path === "/login" || !to.params.area)
    return true;
  const session = useSession();
  if (!sessionStorage.getItem("iot_token"))
    return { path: `/${to.params.area}/login` };
  if (to.params.area !== (sessionStorage.getItem("iot_area") || "admin"))
    return `/${to.params.area}/login`;
  try {
    await session.restore();
  } catch {
    session.clear();
    return `/${to.params.area}/login`;
  }
  if (to.params.area !== session.actor) return `/${to.params.area}/login`;
  if (to.params.resource === "notifications" && session.actor !== "client") return "/404";
  if (session.actor === "client") {
    if (to.params.resource === "announcements") return "/client";
    const level = Number(session.user?.agent_level);
    const resource = String(to.params.resource || (to.path.endsWith("/settings") ? "settings" : "dashboard"));
    if ((level === 2 || level === 3) && to.path.replace(/\/$/, "") !== "/client" && !session.can(resource)) return "/client/cards";
  }
  if (to.path === "/admin" && !session.can("dashboard")) {
    const first = Object.entries(resources).find(
      ([key, item]) =>
        !item.clientOnly &&
        (!item.superOnly || session.isSuper) &&
        session.can(key),
    );
    return first ? `/admin/${first[0]}` : "/admin/settings";
  }
  return true;
});

router.afterEach((to, _from, failure) => {
  if (!failure) {
    document.title = to.params.area === "client" ? "物联网管理平台" : "砚云物联 · 运营平台";
  }
});

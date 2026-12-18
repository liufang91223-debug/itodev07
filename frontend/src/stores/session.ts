import { defineStore } from "pinia";
import { ref, computed } from "vue";
import { area, request } from "../api/http";
export const permissionKey = (resource: string) =>
  ({
    dashboard: "/",
    cards: "/sim_cards",
    "card-followup": "/sim_cards",
    "recharge-orders": "/account_recharge",
    orders: "/agent_purchase_orders",
    "wallet-logs": "/wallets",
    "admin-users": "/user_management",
    "business-persons": "/businesses",
    "async-tasks": "/batch_operation_records",
  })[resource] || `/${resource.replaceAll("-", "_")}`;
export const useSession = defineStore("session", () => {
  const user = ref<Record<string, any> | null>(null);
  const permissions = ref<Record<string, Record<string, boolean>>>({});
  const actor = ref(area());
  const ready = ref(false);
  const isSuper = computed(
    () => actor.value === "admin" && user.value?.role_code === "SUPER_ADMIN",
  );
  function can(resource: string, action = "view") {
    if (actor.value === "client") {
      const level = Number(user.value?.agent_level);
      if (level === 2 || level === 3) {
        return ["cards", "agent-pools", "expiry-management", "notifications"].includes(resource) ||
          (level === 2 && ["sub-units", "card-transfers"].includes(resource));
      }
      return (
        ![
          "wallets",
          "wallet-logs",
          "monthly-bills",
          "recharge-orders",
        ].includes(resource) || level === 1
      );
    }
    return (
      isSuper.value ||
      permissions.value[permissionKey(resource)]?.[action] === true
    );
  }
  function clear() {
    user.value = null;
    permissions.value = {};
    ready.value = false;
    sessionStorage.removeItem("iot_token");
  }
  async function login(
    type: "admin" | "client",
    account: string,
    password: string,
  ) {
    clear();
    actor.value = type;
    sessionStorage.setItem("iot_area", type);
    const result = await request("/auth/login", {
      method: "POST",
      body: JSON.stringify(
        type === "admin"
          ? { login_account: account, password }
          : { account, password },
      ),
    });
    sessionStorage.setItem(
      "iot_token",
      result.data.token || result.data.accessToken,
    );
    user.value = result.data.user;
    permissions.value = result.data.permissions || {};
    ready.value = true;
  }
  async function restore(refresh = false) {
    if (ready.value && !refresh) return;
    const token = sessionStorage.getItem("iot_token");
    const result = await request("/auth/me");
    if (sessionStorage.getItem("iot_token") !== token) return;
    user.value = result.data.user;
    permissions.value = result.data.permissions || {};
    ready.value = true;
  }
  return {
    user,
    permissions,
    actor,
    ready,
    isSuper,
    can,
    login,
    restore,
    clear,
  };
});

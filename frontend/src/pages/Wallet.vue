<script setup lang="ts">
import PaymentConfirmation from "../components/PaymentConfirmation.vue";
import StatusBadge from "../components/StatusBadge.vue";
import { computed, onMounted, ref } from "vue";
import {
  ArrowUpRight,
  CreditCard,
  RefreshCw,
  ShieldCheck,
  Wallet,
} from "lucide-vue-next";
import { ApiError, money, request, type Row } from "../api/http";
import { useSession } from "../stores/session";
import DataPage from "./DataPage.vue";
import Modal from "../components/Modal.vue";

const session = useSession();
const wallet = ref<Row | null>(null),
  busy = ref(false),
  error = ref(""),
  notice = ref("");
const editing = ref(false),
  saving = ref(false),
  amount = ref(""),
  formError = ref("");
const allowed = computed(
  () => session.actor === "client" && session.can("wallets"),
);
type PendingRepayment = {
  amount: string;
  request_id: string;
  payment_status: string;
  payment_note: string;
};
const paymentStatus = ref("");
const paymentNote = ref("");
const repaymentId = ref<number | null>(null);
const pendingKey = `iot_repayment_${session.user?.id}`;
const pending = ref<PendingRepayment | null>(null);
try {
  const saved = JSON.parse(sessionStorage.getItem(pendingKey) || "null");
  if (
    saved &&
    typeof saved.amount === "string" &&
    ["paid", "unpaid"].includes(saved.payment_status) &&
    typeof saved.request_id === "string" &&
    /^[a-zA-Z0-9_-]{16,64}$/.test(saved.request_id)
  )
    pending.value = saved;
} catch {
  sessionStorage.removeItem(pendingKey);
}
function clearPending() {
  pending.value = null;
  sessionStorage.removeItem(pendingKey);
}
async function load() {
  if (!allowed.value || busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    wallet.value = (await request("/wallet")).data;
  } catch (e) {
    error.value = (e as Error).message;
  } finally {
    busy.value = false;
  }
}
function openRepayment(row?: Row) {
  repaymentId.value = row?.id || null;
  paymentStatus.value =
    row?.payment_status || pending.value?.payment_status || "";
  paymentNote.value = row?.payment_note || pending.value?.payment_note || "";
  amount.value = row ? String(row.amount) : pending.value?.amount || "";
  formError.value = "";
  editing.value = true;
}
async function repay() {
  if (saving.value) return;
  if (
    !/^\d{1,10}(\.\d{1,2})?$/.test(amount.value) ||
    Number(amount.value) <= 0
  ) {
    formError.value = "请输入大于0、最多两位小数的还款金额";
    return;
  }
  if (!pending.value && !repaymentId.value) {
    const requestId = Array.from(
      crypto.getRandomValues(new Uint8Array(24)),
      (n) => n.toString(16).padStart(2, "0"),
    ).join("");
    pending.value = {
      amount: amount.value,
      request_id: requestId,
      payment_status: paymentStatus.value,
      payment_note: paymentNote.value,
    };
    sessionStorage.setItem(pendingKey, JSON.stringify(pending.value));
  }
  saving.value = true;
  formError.value = "";
  try {
    const result = await request(
      repaymentId.value
        ? `/credit/repay/${repaymentId.value}/payment`
        : "/credit/repay",
      {
        method: "POST",
        body: JSON.stringify(
          repaymentId.value
            ? {
                payment_status: paymentStatus.value,
                payment_note: paymentNote.value || null,
              }
            : pending.value,
        ),
      },
    );
    clearPending();
    editing.value = false;
    notice.value = result.data.replayed
      ? "已核对原还款记录，未重复登记。"
      : result.data.payment_status === "paid"
        ? `已登记线下还款 ¥${money(amount.value)}，钱包余额未扣款。`
        : "已登记未支付还款，可在付款后补录确认。";
    await load();
  } catch (e) {
    if (e instanceof ApiError && e.status >= 400 && e.status < 500)
      clearPending();
    formError.value = (e as Error).message;
  } finally {
    saving.value = false;
  }
}
onMounted(load);
</script>

<template>
  <DataPage v-if="session.actor === 'admin'" />
  <section v-else>
    <div class="page-heading">
      <div>
        <span class="eyebrow">MY WALLET</span>
        <h1>账户钱包<span class="heading-dot">.</span></h1>
        <p>
          历史钱包及授信记录仅供核对。订单支持先办理后付款，不受余额和额度限制。
        </p>
      </div>
      <button
        v-if="allowed"
        class="button secondary"
        :disabled="busy || saving"
        @click="load"
      >
        <RefreshCw :size="16" />刷新账户
      </button>
    </div>
    <div v-if="!allowed" class="alert error" role="alert">
      仅一级客户账户可使用独立钱包。
    </div>
    <template v-else>
      <div v-if="error" class="alert error" role="alert">{{ error }}</div>
      <div v-if="notice" class="alert success" role="status">{{ notice }}</div>
      <div v-if="busy && !wallet" class="empty-state" role="status">
        正在读取账户…
      </div>
      <template v-if="wallet">
        <section class="wallet-overview panel">
          <div class="wallet-balance">
            <span class="wallet-symbol"><Wallet :size="25" /></span
            ><span>账户余额</span
            ><strong data-testid="wallet-balance"
              >¥{{ money(wallet.balance) }}</strong
            >
            <p>
              可用于还款的余额 <b>¥{{ money(wallet.available_balance) }}</b>
            </p>
          </div>
          <dl class="wallet-facts">
            <div>
              <dt>冻结资金</dt>
              <dd>¥{{ money(wallet.frozen_amount) }}</dd>
            </div>
            <div>
              <dt>累计充值</dt>
              <dd>¥{{ money(wallet.total_recharged) }}</dd>
            </div>
            <div>
              <dt>账户状态</dt>
              <dd>
                <StatusBadge
                  :value="wallet.status"
                  :label="Number(wallet.status) === 1 ? '正常' : '冻结'"
                />
              </dd>
            </div>
          </dl>
        </section>
        <div class="wallet-grid">
          <section class="panel wallet-credit">
            <header class="panel-heading">
              <div>
                <h2><CreditCard :size="20" />信用额度</h2>
                <p>核对历史信用欠款，人工登记线下还款。</p>
              </div>
            </header>
            <dl class="wallet-credit-values">
              <div>
                <dt>授信总额</dt>
                <dd>¥{{ money(wallet.credit_limit) }}</dd>
              </div>
              <div>
                <dt>已用额度</dt>
                <dd data-testid="credit-used">
                  ¥{{ money(wallet.credit_used) }}
                </dd>
              </div>
              <div>
                <dt>可用信用</dt>
                <dd>¥{{ money(wallet.available_credit) }}</dd>
              </div>
            </dl>
            <button
              class="button primary"
              :disabled="
                saving || (!pending && Number(wallet.credit_used) <= 0)
              "
              @click="openRepayment()"
            >
              {{ pending ? "核对上次还款" : "归还信用额度"
              }}<ArrowUpRight :size="16" />
            </button>
            <p class="wallet-note">
              <ShieldCheck :size="16" />历史信用还款采用人工确认，不从钱包扣款。
            </p>
          </section>
          <section class="panel wallet-shortcuts">
            <header class="panel-heading">
              <div>
                <h2>账户操作</h2>
                <p>常用资金业务，一步到达。</p>
              </div>
            </header>
            <RouterLink to="/client/recharge-orders"
              ><span
                ><b>付款登记</b
                ><small>确认付款情况，支持预付及后付</small></span
              ><ArrowUpRight :size="18" /></RouterLink
            ><RouterLink to="/client/credit-logs"
              ><span
                ><b>信用流水</b><small>查询信用还款和相关资金记录</small></span
              ><ArrowUpRight :size="18" /></RouterLink
            ><RouterLink to="/client/wallet-logs"
              ><span
                ><b>全部资金流水</b><small>核对账户每一笔余额变动</small></span
              ><ArrowUpRight :size="18" /></RouterLink
            ><RouterLink to="/client/credit-records"
              ><span
                ><b>授信记录</b><small>查看历史授信额度与分配说明</small></span
              ><ArrowUpRight :size="18"
            /></RouterLink>
          </section>
        </div>
      </template>
      <section v-if="wallet?.repayments?.length" class="panel">
        <h2>线下还款登记</h2>
        <div class="list-table table-wrap">
          <ColumnTable list-key="Wallet-1">
            <thead>
              <tr>
                <th class="field-finance">金额</th>
                <th class="field-finance">支付状态</th>
                <th class="field-finance">支付备注</th>
                <th class="table-actions-heading">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in wallet.repayments" :key="row.id">
                <td>¥{{ money(row.amount) }}</td>
                <td>
                  <StatusBadge
                    :value="row.payment_status"
                    :label="row.payment_status === 'paid' ? '已支付' : '未支付'"
                  />
                </td>
                <td>{{ row.payment_note || "—" }}</td>
                <td class="table-actions">
                  <button
                    v-if="row.payment_status !== 'paid'"
                    class="text-button"
                    :disabled="saving || !!pending"
                    @click="openRepayment(row)"
                  >
                    确认支付
                  </button>
                </td>
              </tr>
            </tbody>
          </ColumnTable>
        </div>
      </section>
      <Modal
        :open="editing"
        title="归还信用额度"
        :busy="saving"
        @close="editing = false"
      >
        <template #actions="{ formId }">
          <div class="form-actions">
            <button
              type="button"
              class="button secondary"
              :disabled="saving"
              @click="editing = false"
              :form="`${formId}-1`"
            >
              取消</button
            ><button
              class="button primary"
              :disabled="saving"
              :form="`${formId}-1`"
            >
              {{ saving ? "正在登记…" : "确认登记" }}
            </button>
          </div>
        </template>
        <template #default="{ formId }">
          <form @submit.prevent="repay" :id="`${formId}-1`">
            <p class="wallet-repay-hint">
              登记历史信用的线下还款。未支付可先保存，已支付时减少历史欠款，不扣钱包余额。
            </p>
            <div v-if="pending" class="alert" role="status">
              上次请求尚未确认。请重试以核对原请求，不会重复登记。
            </div>
            <div class="wallet-repay-summary">
              <span
                >可用余额 <b>¥{{ money(wallet?.available_balance) }}</b></span
              ><span
                >已用信用 <b>¥{{ money(wallet?.credit_used) }}</b></span
              >
            </div>
            <label class="field"
              >还款金额（元）<input
                v-model="amount"
                type="text"
                maxlength="13"
                inputmode="decimal"
                required
                :disabled="saving || !!pending || !!repaymentId"
                placeholder="请输入本次还款金额"
            /></label>
            <PaymentConfirmation
              v-model:status="paymentStatus"
              v-model:note="paymentNote"
              :amount="amount"
              :disabled="saving || !!pending"
            />
            <div v-if="formError" class="alert error" role="alert">
              {{ formError }}
            </div>
          </form>
        </template>
      </Modal>
    </template>
  </section>
</template>

<style scoped>
.wallet-overview {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 32px;
  padding: 32px;
  background: linear-gradient(115deg, #e8fbf4, #f5fbff 75%);
  border-color: #cdeee2;
  margin-bottom: 24px;
}
.wallet-balance {
  display: grid;
  gap: 10px;
  color: #397564;
}
.wallet-symbol {
  display: grid;
  place-items: center;
  width: 48px;
  height: 48px;
  background: #fff;
  color: #179a77;
  border-radius: 15px;
  margin-bottom: 5px;
}
.wallet-balance > strong {
  font-size: clamp(28px, 4vw, 42px);
  color: #164b3d;
  letter-spacing: -1px;
  overflow-wrap: anywhere;
}
.wallet-balance p {
  margin: 0;
  font-size: 13px;
}
.wallet-facts {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 32px;
}
.wallet-facts dt,
.wallet-credit-values dt {
  color: #7c8a98;
  font-size: 13px;
  margin-bottom: 12px;
}
.wallet-facts dd,
.wallet-credit-values dd {
  margin: 0;
  font-size: 19px;
  font-weight: 400;
  overflow-wrap: anywhere;
}
.wallet-grid {
  display: grid;
  grid-template-columns: 1.2fr 1fr;
  gap: 24px;
}
.wallet-credit,
.wallet-shortcuts {
  padding: 26px;
  min-width: 0;
}
.wallet-credit-values {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
  margin: 28px 0;
}
.wallet-note {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  font-size: 12px;
  color: #82918a;
  margin: 18px 0 0;
}
.wallet-note svg {
  flex-shrink: 0;
}
.wallet-shortcuts a {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  border-bottom: 1px solid #edf2f4;
  padding: 16px 0;
  color: #409c89;
}
.wallet-shortcuts a:last-child {
  border: 0;
  padding-bottom: 0;
}
.wallet-shortcuts a b {
  display: block;
  font-size: 14px;
  color: #34465a;
  margin-bottom: 6px;
}
.wallet-shortcuts a small {
  color: #8896a7;
}
.wallet-repay-hint {
  font-size: 14px;
  line-height: 1.8;
  color: #748197;
}
.wallet-repay-summary {
  display: grid;
  gap: 10px;
  padding: 16px;
  margin: 18px 0;
  background: #f2faf6;
  border-radius: 12px;
  font-size: 13px;
}
.wallet-repay-summary span {
  display: flex;
  justify-content: space-between;
  gap: 12px;
}
@media (max-width: 1100px) {
  .wallet-overview {
    align-items: flex-start;
    flex-direction: column;
    gap: 22px;
  }
  .wallet-facts {
    width: 100%;
  }
  .wallet-grid {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 600px) {
  .wallet-overview,
  .wallet-credit,
  .wallet-shortcuts {
    padding: 22px 18px;
  }
  .wallet-facts {
    gap: 12px;
  }
  .wallet-facts dd,
  .wallet-credit-values dd {
    font-size: 16px;
  }
  .wallet-credit-values {
    gap: 10px;
  }
}
</style>

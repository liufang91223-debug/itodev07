const labels: Record<string, string> = {
  single_gear: "单档位",
  ladder_accumulation: "阶梯累计",
  ladder_fixed_price: "阶梯一口价",
};

export function billingRuleLabel(rule?: string | null) {
  return rule ? (labels[rule] ?? rule) : "—";
}

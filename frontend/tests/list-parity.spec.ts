import { test, expect, type APIRequestContext } from "@playwright/test";
const api = process.env.E2E_API_URL || "http://127.0.0.1:18081";
// These checks mutate only the explicitly selected verification database.
const enabled = (process.env.DB_URL || "").includes("_verify_");
test.skip(!enabled, "需要隔离验证数据库");
async function auth(request: APIRequestContext) {
  const r = await request.post(`${api}/api/v1/admin/auth/login`, {
    data: {
      login_account: process.env.BOOTSTRAP_ACCOUNT,
      password: process.env.BOOTSTRAP_PASSWORD,
    },
  });
  expect(r.ok()).toBeTruthy();
  return (await r.json()).data.token as string;
}
test("新增列表元数据在真实接口保存、筛选和编辑", async ({ page, request }) => {
  const token = await auth(request),
    headers = { Authorization: `Bearer ${token}` },
    marker = `联调${Date.now()}`;
  await page.addInitScript((t) => {
    sessionStorage.setItem("iot_token", t);
    sessionStorage.setItem("iot_area", "admin");
  }, token);
  let announcement: number | undefined, person: number | undefined;
  try {
    await page.goto("/admin/announcements");
    await page.getByRole("button", { name: "新增", exact: true }).click();
    const dialog = page.getByRole("dialog");
    await dialog.getByLabel("公告标题").fill(marker);
    await dialog.getByLabel("公告类型").fill("业务提醒");
    await dialog.getByLabel("优先级").selectOption("紧急");
    await dialog.getByLabel("公告内容").fill("真实接口联调内容");
    await dialog.getByLabel("发布状态").selectOption("草稿");
    await dialog.getByRole("button", { name: "确认保存" }).click();
    await expect(dialog).not.toBeVisible();
    const saved = await (
      await request.get(
        `${api}/api/v1/admin/announcements?keyword=${encodeURIComponent(marker)}&type=${encodeURIComponent("业务提醒")}&priority=${encodeURIComponent("紧急")}`,
        { headers },
      )
    ).json();
    expect(saved.total).toBe(1);
    announcement = saved.items[0].id;
    const row = page.locator("tbody tr").filter({ hasText: marker });
    await expect(row).toContainText("紧急");
    await row.getByRole("button", { name: "编辑", exact: true }).click();
    await dialog.getByLabel("优先级").selectOption("重要");
    await dialog.getByRole("button", { name: "确认保存" }).click();
    await expect(row).toContainText("重要");
    const p = await request.post(`${api}/api/v1/admin/business-persons`, {
      headers,
      data: { name: marker, department: "销售%_部门", status: 1 },
    });
    expect(p.status()).toBe(201);
    person = (await p.json()).data.id;
    await page.goto("/admin/business-persons");
    await page.getByLabel("部门筛选").fill("%_");
    await page.getByRole("button", { name: "应用筛选", exact: true }).click();
    const personRow = page.locator("tbody tr").filter({ hasText: marker });
    await expect(personRow).toContainText("销售%_部门");
    await personRow.getByRole("button", { name: "编辑", exact: true }).click();
    await dialog.getByLabel("部门").fill("客户服务");
    await dialog.getByRole("button", { name: "确认保存" }).click();
    await expect(dialog).not.toBeVisible();
    const persisted = await (
      await request.get(`${api}/api/v1/admin/business-persons/${person}`, {
        headers,
      })
    ).json();
    expect(persisted.data.department).toBe("客户服务");
  } finally {
    if (announcement)
      await request.delete(
        `${api}/api/v1/admin/announcements/${announcement}`,
        { headers },
      );
    if (person)
      await request.delete(`${api}/api/v1/admin/business-persons/${person}`, {
        headers,
      });
  }
});
test("客户套餐导入、独立零售价格和批量事务通过真实接口联调", async ({
  page,
  request,
}) => {
  const token = await auth(request),
    headers = { Authorization: `Bearer ${token}` },
    marker = `套餐联调${Date.now()}`;
  await page.addInitScript((t) => {
    sessionStorage.setItem("iot_token", t);
    sessionStorage.setItem("iot_area", "admin");
  }, token);
  let customer: number | undefined,
    base: number | undefined,
    product: number | undefined;
  try {
    let options = (
      await (
        await request.get(`${api}/api/v1/admin/agents/form-options`, {
          headers,
        })
      ).json()
    ).data;
    if (!options.managers.length) {
      await request.post(`${api}/api/v1/admin/business-persons`, {
        headers,
        data: { name: "联调客户经理", status: 1 },
      });
      options = (
        await (
          await request.get(`${api}/api/v1/admin/agents/form-options`, {
            headers,
          })
        ).json()
      ).data;
    }
    const c = await request.post(`${api}/api/v1/admin/agents`, {
      headers,
      data: {
        name: marker,
        agent_level: 1,
        manager_id: options.managers[0].id,
        account_enabled: true,
        login_account: `parity${Date.now()}`,
        login_password: "Parity!Customer2468",
        status: 1,
      },
    });
    expect(c.status()).toBe(201);
    customer = (await c.json()).data.id;
    const b = await request.post(`${api}/api/v1/admin/base-products`, {
      headers,
      data: {
        name: marker,
        carrier_type: "移动",
        traffic_property: "通用",
        user_business_type: "自然月",
        billing_mode: "prepay",
        billing_rule: "single_gear",
        service_cycle: 1,
        package_capacity: 30,
        capacity_unit: "MB",
        status: "有效",
      },
    });
    expect(b.status()).toBe(201);
    base = (await b.json()).data.id;
    await page.goto("/admin/agent-products");
    await page
      .getByRole("button", { name: "导入通用套餐", exact: true })
      .click();
    const dialog = page.getByRole("dialog");
    await dialog.getByLabel("客户").selectOption(String(customer));
    await dialog.getByLabel("搜索套餐").fill(marker);
    await dialog.getByRole("checkbox", { name: `选择${marker}` }).check();
    await dialog.getByRole("button", { name: /确认导入/ }).click();
    await expect(dialog).not.toBeVisible();
    const listed = await (
      await request.get(
        `${api}/api/v1/admin/agent-products?agent_id=${customer}`,
        { headers },
      )
    ).json();
    expect(listed.total).toBe(1);
    product = listed.items[0].id;
    expect(listed.items[0].retail_price).toBeNull();
    await page.getByLabel("客户名称筛选").fill(marker);
    await page.getByRole("button", { name: "应用筛选", exact: true }).click();
    const row = page.locator("tbody tr").filter({ hasText: marker });
    await row.getByRole("button", { name: "编辑", exact: true }).click();
    await dialog.getByLabel("零售价格").fill("8.76");
    await dialog.getByRole("button", { name: "确认保存" }).click();
    await expect(dialog).not.toBeVisible();
    await expect(row).toContainText("8.76");
    const actual = await (
      await request.get(`${api}/api/v1/admin/agent-products/${product}`, {
        headers,
      })
    ).json();
    expect(Number(actual.data.retail_price)).toBe(8.76);
    expect(actual.data.floor_price).toBeNull();
    const invalid = await request.post(
      `${api}/api/v1/admin/agent-products/batch`,
      { headers, data: { ids: [product, 9999999999], action: "disable" } },
    );
    expect(invalid.ok()).toBeFalsy();
    const after = await (
      await request.get(`${api}/api/v1/admin/agent-products/${product}`, {
        headers,
      })
    ).json();
    expect(after.data.status).toBe("有效");
    await row.getByRole("button", { name: "编辑", exact: true }).click();
    await dialog.getByLabel("零售价格").fill("");
    await dialog.getByRole("button", { name: "确认保存" }).click();
    await expect(dialog).not.toBeVisible();
    const cleared = await (
      await request.get(`${api}/api/v1/admin/agent-products/${product}`, {
        headers,
      })
    ).json();
    expect(cleared.data.retail_price).toBeNull();
    const login = await request.post(
      `${api}/api/v1/admin/agents/${customer}/client-login`,
      { headers },
    );
    expect(login.ok()).toBeTruthy();
    const clientToken = (await login.json()).data.token;
    const me = await (
      await request.get(`${api}/api/v1/client/auth/me`, {
        headers: { Authorization: `Bearer ${clientToken}` },
      })
    ).json();
    expect(me.data.user.id).toBe(customer);
    const logs = await (
      await request.get(
        `${api}/api/v1/admin/audit-events?target_type=agent-products&success=0`,
        { headers },
      )
    ).json();
    expect(
      logs.items.some((r: any) => r.status_code >= 400 && r.duration_ms >= 0),
    ).toBeTruthy();
  } finally {
    if (product)
      await request.delete(`${api}/api/v1/admin/agent-products/${product}`, {
        headers,
      });
    if (base)
      await request.delete(`${api}/api/v1/admin/base-products/${base}`, {
        headers,
      });
    if (customer)
      await request.delete(`${api}/api/v1/admin/agents/${customer}`, {
        headers,
      });
  }
});

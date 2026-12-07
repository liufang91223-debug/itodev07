import { test, expect } from '@playwright/test';

test('客户列表默认筛选、更多查询及客户级别显示', async ({ page }) => {
  const requests: URL[] = [];
  await page.addInitScript(() => {
    sessionStorage.setItem('iot_token', 'customer-list-fixture');
    sessionStorage.setItem('iot_area', 'admin');
  });
  await page.route('**/api/v1/**', async route => {
    const url = new URL(route.request().url());
    if (url.pathname.endsWith('/auth/me')) {
      return route.fulfill({ json: { code: 0, data: { user: { role_code: 'SUPER_ADMIN', agent_level: 1 }, permissions: {} } } });
    }
    if (url.pathname.endsWith('/business-person-options')) {
      return route.fulfill({ json: { code: 0, data: [{ id: 1, name: '张三' }, { id: 2, name: '李四' }] } });
    }
    if (url.pathname.endsWith('/admin/agents')) {
      requests.push(url);
      return route.fulfill({ json: { code: 0, items: [1, 2, 3].map(n => ({ id: n, name: `客户${n}`, agent_level: n, status: 1 })), total: 3 } });
    }
    return route.fulfill({ json: { code: 0, data: [], items: [], total: 0 } });
  });
  await page.goto('/admin/agents');
  const filters = page.locator('.unified-list-filters');
  await expect(filters.locator('input:visible, select:visible')).toHaveCount(4);
  await expect(filters.getByLabel('状态筛选')).toHaveValue('1');
  await expect(filters.getByLabel('客户级别筛选')).toHaveValue('1');
  await expect.poll(() => requests.length).toBeGreaterThan(0);
  expect(requests.at(-1)?.searchParams.get('status')).toBe('1');
  expect(requests.at(-1)?.searchParams.get('agent_level')).toBe('1');
  const rows = page.locator('.list-table tbody tr');
  for (const [i, level] of ['一级客户', '二级客户', '三级客户'].entries()) await expect(rows.nth(i)).toContainText(level);
  await filters.getByLabel('客户名称筛选', { exact: true }).fill('测试客户');
  await filters.getByLabel('销售筛选').selectOption('张三');
  await filters.getByLabel('状态筛选').selectOption('');
  await filters.getByLabel('客户级别筛选').selectOption('2');
  await filters.getByRole('button', { name: '查询', exact: true }).click();
  await expect.poll(() => requests.at(-1)?.searchParams.get('agent_name')).toBe('测试客户');
  expect(requests.at(-1)?.searchParams.get('sales_person')).toBe('张三');
  expect(requests.at(-1)?.searchParams.has('status')).toBe(false);
  expect(requests.at(-1)?.searchParams.get('agent_level')).toBe('2');
  await filters.getByRole('button', { name: '更多查询' }).click();
  const modal = page.getByRole('dialog');
  await expect(modal.getByLabel('手机号筛选')).toBeVisible();
  await expect(modal.getByLabel('客户名称筛选', { exact: true })).toHaveValue('测试客户');
  await expect(modal.getByLabel('销售筛选')).toHaveValue('张三');
  await expect(modal.getByLabel('销售筛选').locator('option')).toHaveText(['全部', '张三', '李四']);
  await modal.getByRole('button', { name: '重置' }).click();
  await expect(modal.getByLabel('状态筛选')).toHaveValue('1');
  await expect(modal.getByLabel('客户级别筛选')).toHaveValue('1');
  await expect.poll(() => requests.at(-1)?.searchParams.get('agent_level')).toBe('1');
  expect(requests.at(-1)?.searchParams.get('status')).toBe('1');
});

import { test, expect, type Page } from '@playwright/test';

const host = {
  id: 'alpha', name: 'Tokyo production', host: '192.0.2.10', port: 2222, username: 'deploy',
  group: '生产环境', authMethod: 'publickey', initialCommand: 'tmux attach', termType: 'xterm-256color',
  encoding: 'utf-8', fingerprint: `SHA256:${'A'.repeat(43)}`, location: null, system: null,
  hasCredential: true, updatedAt: Date.now(),
};

async function dashboardFixture(page: Page) {
  await page.route('**/api/**', async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === '/api/auth/me') {
      return route.fulfill({ json: { account: { username: 'Administrator' }, provider: 'cloudflare' } });
    }
    if (path === '/api/hosts') return route.fulfill({ json: { hosts: [host] } });
    return route.fulfill({ json: {} });
  });
  await page.goto('/');
}

test('主机列表编辑打开正确弹窗并回填资料', async ({ page }) => {
  await dashboardFixture(page);

  await page.getByRole('button', { name: '编辑 Tokyo production' }).click();

  const editor = page.getByRole('dialog', { name: '编辑主机' });
  await expect(editor).toBeVisible();
  await expect(editor.getByLabel('名称')).toHaveValue(host.name);
  await expect(editor.getByLabel('主机地址')).toHaveValue(host.host);
  await expect(editor.getByLabel('SSH 用户名')).toHaveValue(host.username);
  await expect(editor.getByLabel('端口')).toHaveValue(String(host.port));
  await expect(editor.locator('select[name="authMethod"]')).toHaveValue(host.authMethod);
  await expect(editor.locator('textarea[name="privateKey"]')).toHaveValue('');
  await expect(page.locator('dialog[aria-labelledby="forward-key-heading"]')).not.toHaveAttribute('open', '');

  await editor.getByRole('button', { name: '取消' }).click();
  await expect(editor).toBeHidden();
  await page.getByRole('button', { name: '编辑 Tokyo production' }).click();
  await expect(editor).toBeVisible();
});

test('按端口、用户和分组组合检索，支持清空筛选', async ({ page }) => {
  await dashboardFixture(page);
  const search = page.locator('#host-search');
  await expect(page.locator('.host-row')).toHaveCount(1);
  await search.fill('DEPLOY 生产 2222');
  await expect(page.locator('.host-row')).toHaveCount(1);
  await search.fill('192.0.2.10:2200');
  await expect(page.locator('.host-row')).toHaveCount(0);
  await page.getByRole('button', { name: '清空搜索和筛选' }).click();
  await expect(search).toHaveValue('');
  await expect(page.locator('.host-row')).toHaveCount(1);
});

test('更换目标需确认复用凭据，取消后保留草稿', async ({ page }) => {
  await dashboardFixture(page);
  await page.getByRole('button', { name: '编辑 Tokyo production' }).click();
  const editor = page.locator('#host-editor-dialog');
  await editor.getByLabel('主机地址').fill('192.0.2.88');
  const decisions: string[] = [];
  page.on('dialog', async (dialog) => { decisions.push(dialog.message()); await dialog.dismiss(); });
  await editor.locator('#save-cloud-host').click();
  await expect(editor).toBeVisible();
  await editor.getByRole('button', { name: '取消' }).click();
  await expect(editor.getByLabel('主机地址')).toHaveValue('192.0.2.88');
  expect(decisions[0]).toContain('沿用原凭据');
  expect(decisions[1]).toContain('放弃');
});

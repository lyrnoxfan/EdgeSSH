import { SnippetStore, type Snippet } from './snippet-store';
import { SnippetEditor } from './snippet-editor';
import { filterSnippets, snippetText as t } from './snippet-utils';

interface SnippetListOptions {
  compact?: boolean;
  use?(snippet: Snippet): void;
}

export class SnippetList {
  readonly root = document.createElement('div');
  private readonly search: HTMLInputElement;
  private readonly list: HTMLElement;
  private readonly status: HTMLElement;

  constructor(private readonly store: SnippetStore, private readonly editor: SnippetEditor, private readonly options: SnippetListOptions = {}) {
    this.root.className = `snippet-library${options.compact ? ' compact' : ''}`;
    this.root.innerHTML = `<div class="snippet-toolbar">
      <label class="snippet-search"><span aria-hidden="true">⌕</span><input type="search" autocomplete="off" autocapitalize="off" spellcheck="false"></label>
      <button type="button" class="snippet-primary" data-new></button>
      <button type="button" data-refresh>↻</button>
    </div><p class="snippet-status" role="status"></p><div class="snippet-list"></div>`;
    this.search = this.root.querySelector('input')!;
    this.list = this.root.querySelector('.snippet-list')!;
    this.status = this.root.querySelector('.snippet-status')!;
    this.search.addEventListener('input', () => this.render());
    this.search.addEventListener('keydown', (event) => {
      if (event.key !== 'Escape' || event.isComposing || !this.search.value) return;
      event.preventDefault(); event.stopPropagation(); this.clearSearch();
    });
    this.root.querySelector('[data-new]')!.addEventListener('click', () => editor.open());
    this.root.querySelector('[data-refresh]')!.addEventListener('click', () => void store.load(true));
    store.addEventListener('change', () => {
      if (!store.loaded) this.search.value = '';
      this.render();
    });
  }

  refreshLanguage(): void {
    this.search.setAttribute('aria-label', t('搜索代码片段', 'Search snippets'));
    this.search.placeholder = t('搜索名称或命令', 'Search names or commands');
    this.root.querySelector('[data-new]')!.textContent = t('＋ 新建片段', '＋ New snippet');
    const refresh = this.root.querySelector<HTMLButtonElement>('[data-refresh]')!;
    refresh.title = t('刷新代码片段', 'Refresh snippets');
    refresh.setAttribute('aria-label', refresh.title);
    this.render();
  }

  private clearSearch(): void {
    this.search.value = '';
    this.search.focus();
    this.render();
  }

  private action(label: string, title: string, callback: (button: HTMLButtonElement) => void): HTMLButtonElement {
    const button = document.createElement('button'); button.type = 'button';
    button.textContent = label; button.title = title; button.setAttribute('aria-label', title);
    button.addEventListener('click', () => callback(button));
    return button;
  }

  private render(): void {
    const query = this.search.value.trim();
    const items = filterSnippets(this.store.items, query);
    const count = query ? `${items.length} / ${this.store.items.length}` : String(items.length);
    this.status.textContent = this.store.loading ? t('正在加载片段…', 'Loading snippets…') : this.store.error
      || t(`${count} 条片段 · 云端加密保存`, `${count} snippets · Encrypted cloud storage`);
    this.root.querySelector<HTMLButtonElement>('[data-new]')!.disabled = !this.store.loaded;
    this.root.querySelector<HTMLButtonElement>('[data-refresh]')!.disabled = this.store.loading;
    this.list.replaceChildren();
    if (!items.length && this.store.loaded) {
      const empty = document.createElement('div'); empty.className = 'snippet-empty';
      empty.innerHTML = '<span class="snippet-symbol" aria-hidden="true">{ }</span><strong></strong><p></p>';
      empty.querySelector('strong')!.textContent = query ? t('没有匹配的片段', 'No matching snippets') : t('把常用命令留在手边', 'Keep your commands handy');
      empty.querySelector('p')!.textContent = query ? t('试试其他名称或命令。', 'Try another name or command.') : t('新建一个片段，下次连接时直接使用。', 'Create a snippet to use next time you connect.');
      if (query) {
        const clear = t('清空搜索', 'Clear search');
        empty.append(this.action(clear, clear, () => this.clearSearch()));
      }
      this.list.append(empty);
    }
    for (const snippet of items) {
      const row = document.createElement('article'); row.className = 'snippet-card';
      const name = document.createElement('h3'); name.textContent = snippet.name;
      const command = document.createElement('pre'); command.textContent = snippet.command;
      command.title = snippet.command;
      const actions = document.createElement('div'); actions.className = 'snippet-actions';
      if (this.options.use) {
        const use = this.action(t('填入编辑器', 'Fill draft'), t(`使用 ${snippet.name}`, `Use ${snippet.name}`), () => this.options.use!(snippet));
        use.className = 'snippet-use'; actions.append(use);
      }
      actions.append(this.action(t('复制', 'Copy'), t(`复制 ${snippet.name}`, `Copy ${snippet.name}`), async () => {
        try {
          await navigator.clipboard.writeText(snippet.command);
          this.status.textContent = /[\r\n\t]/.test(snippet.command)
            ? t('已复制。粘贴前请检查：换行或制表符可能触发执行或补全。', 'Copied. Review before pasting: line breaks or tabs may run commands or trigger completion.')
            : t('命令已复制。', 'Command copied.');
        } catch { this.status.textContent = t('无法访问剪贴板，请选中命令手动复制。', 'Clipboard unavailable. Select the command to copy it manually.'); }
      }));
      actions.append(this.action(t('编辑', 'Edit'), t(`编辑 ${snippet.name}`, `Edit ${snippet.name}`), () => this.editor.open(snippet)));
      actions.append(this.action(t('创建副本', 'Duplicate'), t(`创建副本 ${snippet.name}`, `Duplicate ${snippet.name}`), () => this.editor.open(snippet, 'copy')));
      const remove = this.action(t('删除', 'Delete'), t(`删除 ${snippet.name}`, `Delete ${snippet.name}`), async (button) => {
        if (!confirm(t(`删除片段「${snippet.name}」？删除后不会自动恢复。`, `Delete “${snippet.name}”? This cannot be undone.`))) return;
        button.disabled = true;
        try { await this.store.remove(snippet.id); }
        catch (error) { this.status.textContent = error instanceof Error ? error.message : t('删除失败，请重试。', 'Could not delete. Please try again.'); button.disabled = false; }
      });
      remove.className = 'snippet-delete'; actions.append(remove);
      row.append(name, command, actions); this.list.append(row);
    }
  }
}

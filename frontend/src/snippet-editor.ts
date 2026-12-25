import { SnippetStore, type Snippet, type SnippetInput } from './snippet-store';
import { snippetCopyName, snippetText as t } from './snippet-utils';

export class SnippetEditor {
  private readonly dialog = document.createElement('dialog');
  private readonly form: HTMLFormElement;
  private editingId?: string;
  private initial?: SnippetInput;
  private readonly submit: HTMLButtonElement;
  private busy = false;
  private returnFocus?: HTMLElement;

  constructor(private readonly store: SnippetStore) {
    this.dialog.className = 'snippet-dialog snippet-surface';
    this.dialog.setAttribute('aria-labelledby', 'snippet-editor-title');
    this.dialog.innerHTML = `<form autocomplete="off">
      <header><span class="snippet-symbol" aria-hidden="true">{ }</span><h2 id="snippet-editor-title"></h2></header>
      <label><span></span><input name="name" maxlength="80" required></label>
      <label><span></span><textarea name="command" rows="7" maxlength="8192" required spellcheck="false" autocapitalize="off" autocorrect="off" placeholder="df -h"></textarea></label>
      <p class="snippet-hint"></p>
      <p class="snippet-editor-error" role="alert" hidden></p>
      <footer><button type="button" data-cancel></button><button type="submit" class="snippet-primary"></button></footer>
    </form>`;
    document.body.append(this.dialog);
    this.form = this.dialog.querySelector('form')!;
    this.submit = this.form.querySelector('[type="submit"]')!;
    this.form.addEventListener('input', () => this.updateSubmit());
    this.form.addEventListener('submit', (event) => { event.preventDefault(); void this.save(); });
    this.dialog.querySelector('[data-cancel]')!.addEventListener('click', () => this.close());
    this.dialog.addEventListener('cancel', (event) => { event.preventDefault(); this.close(); });
    this.dialog.addEventListener('close', () => {
      this.returnFocus?.focus();
      this.returnFocus = undefined;
    });
    store.addEventListener('change', () => {
      if (store.loaded) return;
      this.returnFocus = undefined;
      this.dialog.close(); this.form.reset(); this.initial = undefined; this.editingId = undefined;
    });
  }

  private field(name: string): HTMLInputElement | HTMLTextAreaElement {
    return this.form.elements.namedItem(name) as HTMLInputElement | HTMLTextAreaElement;
  }

  refreshLanguage(): void {
    this.dialog.querySelector('h2')!.textContent = this.editingId ? t('编辑代码片段', 'Edit snippet')
      : this.initial ? t('创建副本', 'Duplicate snippet') : t('新建代码片段', 'New snippet');
    const labels = this.form.querySelectorAll('label > span');
    labels[0].textContent = t('名称', 'Name');
    labels[1].textContent = t('命令', 'Command');
    this.field('name').placeholder = t('例如：查看磁盘空间', 'Example: Check disk space');
    this.form.querySelector('.snippet-hint')!.textContent = t('保留换行和缩进。使用时仅填入草稿，请检查后再发送。', 'Line breaks and indentation are preserved. Review the draft before sending.');
    this.form.querySelector('[data-cancel]')!.textContent = t('取消', 'Cancel');
    this.submit.textContent = t('保存片段', 'Save snippet');
  }

  private updateSubmit(): void {
    this.submit.disabled = this.busy || !this.field('name').value.trim() || !this.field('command').value.trim();
  }

  open(snippet?: Snippet, mode: 'edit' | 'copy' = 'edit'): void {
    this.editingId = mode === 'copy' ? undefined : snippet?.id;
    this.initial = snippet && mode === 'copy'
      ? { name: snippetCopyName(snippet.name, this.store.items, t('副本', 'Copy')), command: snippet.command }
      : snippet;
    this.returnFocus = document.activeElement as HTMLElement;
    this.form.reset();
    this.field('name').value = this.initial?.name ?? '';
    this.field('command').value = this.initial?.command ?? '';
    this.refreshLanguage();
    this.updateSubmit();
    this.dialog.querySelector<HTMLElement>('.snippet-editor-error')!.hidden = true;
    this.dialog.showModal();
    this.field('name').focus();
    if (mode === 'copy') this.field('name').select();
  }

  private close(): void {
    if (this.busy) return;
    const changed = this.field('name').value !== (this.initial?.name ?? '') || this.field('command').value !== (this.initial?.command ?? '');
    if (changed && !confirm(t('放弃尚未保存的片段修改？', 'Discard unsaved snippet changes?'))) return;
    this.dialog.close();
  }

  private async save(): Promise<void> {
    this.updateSubmit();
    if (this.submit.disabled || !this.form.reportValidity()) return;
    this.busy = true;
    const buttons = this.form.querySelectorAll<HTMLButtonElement>('button');
    buttons.forEach((button) => { button.disabled = true; });
    this.field('name').readOnly = this.field('command').readOnly = true;
    const error = this.dialog.querySelector<HTMLElement>('.snippet-editor-error')!;
    error.hidden = true;
    try {
      await this.store.save({ name: this.field('name').value.trim(), command: this.field('command').value }, this.editingId);
      this.dialog.close();
    } catch (cause) {
      error.textContent = cause instanceof Error ? cause.message : t('保存失败，请重试。', 'Could not save. Please try again.');
      error.hidden = false;
    } finally {
      this.busy = false;
      buttons.forEach((button) => { button.disabled = false; });
      this.field('name').readOnly = this.field('command').readOnly = false;
      this.updateSubmit();
    }
  }
}

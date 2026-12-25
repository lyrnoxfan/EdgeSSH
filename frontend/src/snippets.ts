import { SnippetStore, type Snippet } from './snippet-store';
import { SnippetEditor } from './snippet-editor';
import { SnippetList } from './snippet-list';
import { SnippetPanel } from './snippet-panel';
import { snippetText as t } from './snippet-utils';
import './snippets.css';

export class Snippets {
  readonly page = document.createElement('section');
  private readonly store = new SnippetStore();
  private readonly editor = new SnippetEditor(this.store);
  private readonly library = new SnippetList(this.store, this.editor);
  private readonly panel: SnippetPanel;

  constructor(container: HTMLElement, use: (snippet: Snippet) => void, openTerminal: () => void, openLibrary: () => void) {
    this.page.id = 'snippets-page';
    this.page.className = 'snippet-page snippet-surface';
    this.page.hidden = true;
    this.page.setAttribute('aria-labelledby', 'snippets-heading');
    this.page.innerHTML = `<header class="snippet-page-heading"><span class="snippet-symbol" aria-hidden="true">{ }</span>
      <div><p>YOUR COMMAND LIBRARY</p><h1 id="snippets-heading" tabindex="-1"></h1><p></p></div>
      <button type="button" class="snippet-open-terminal"></button></header>`;
    this.page.querySelector('.snippet-open-terminal')!.addEventListener('click', openTerminal);
    this.page.append(this.library.root);
    this.panel = new SnippetPanel(container, this.store, this.editor, use, openLibrary);
    this.refreshLanguage();
  }

  refreshLanguage(): void {
    this.page.querySelector('h1')!.textContent = t('代码片段', 'Snippets');
    this.page.querySelector('h1 + p')!.textContent = t('把常用命令留在手边，不必每次从头输入。', 'Keep frequently used commands handy without retyping them.');
    this.page.querySelector('.snippet-open-terminal')!.textContent = t('打开 SSH 终端 ↗', 'Open SSH terminal ↗');
    this.library.refreshLanguage();
    this.panel.refreshLanguage();
    this.editor.refreshLanguage();
  }

  show(): void {
    this.page.hidden = false; void this.store.load(true);
    this.page.querySelector<HTMLElement>('h1')!.focus();
  }

  hide(): void { this.page.hidden = true; }
  load(): void { void this.store.load(true); }
  clear(): void { this.store.clear(); }
}

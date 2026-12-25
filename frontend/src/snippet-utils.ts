import type { SnippetInput } from '../../src/accounts/snippet-data';

export function snippetText(zh: string, en: string): string {
  return document.documentElement.lang.startsWith('en') ? en : zh;
}

export function filterSnippets<T extends SnippetInput>(items: readonly T[], query: string): readonly T[] {
  const terms = query.toLowerCase().split(/\s+/).filter(Boolean);
  if (!terms.length) return items;
  return items.filter(({ name, command }) => {
    const text = `${name}\n${command}`.toLowerCase();
    return terms.every((term) => text.includes(term));
  });
}

export function snippetCopyName(name: string, items: readonly SnippetInput[], label: string): string {
  const names = new Set(items.map((item) => item.name));
  for (let index = 1; ; index++) {
    const suffix = ` ${label}${index === 1 ? '' : ` ${index}`}`;
    // The API counts UTF-16 code units. Leave room for the suffix without splitting a surrogate pair.
    const prefix = name.slice(0, 80 - suffix.length).replace(/[\uD800-\uDBFF]$/, '').trimEnd();
    if (!names.has(prefix + suffix)) return prefix + suffix;
  }
}

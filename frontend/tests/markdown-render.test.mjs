import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import React from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

const vite = await createServer({
  server: { middlewareMode: true },
  appType: 'custom',
});
after(async () => vite.close());

const { default: MarkdownMessage } = await vite.ssrLoadModule('/src/MarkdownMessage.tsx');
const render = content => renderToStaticMarkup(React.createElement(MarkdownMessage, { content }));

test('renders a boxed financial total in inline dollar math', () => {
  const html = render('**Total Income:** $\\boxed{2500}$');
  assert.match(html, /<strong>Total Income:<\/strong>/);
  assert.match(html, /class="katex/);
  assert.match(html, /2500/);
});

test('renders display math with both fence styles', () => {
  for (const source of [
    '$$\n\\frac{1400}{2500} \\times 100 = 56\\%\n$$',
    '\\[\n\\boxed{1100}\n\\]',
  ]) {
    const html = render(source);
    assert.match(html, /assistant-markdown-math-block/);
    assert.match(html, /katex-display/);
  }
});

test('preserves ordinary currency and literal math inside code blocks', () => {
  const plain = render('Income: $2,500 and Expenses: $1,400');
  assert.doesNotMatch(plain, /class="katex/);
  assert.match(plain, /\$2,500/);

  const fence = String.fromCharCode(96).repeat(3);
  const code = render(fence + 'text\n$\\boxed{2500}$\n' + fence);
  assert.doesNotMatch(code, /class="katex/);
  assert.match(code, /assistant-markdown-code/);
});

test('retains existing tables, links and lists', () => {
  const html = render(
    '| Item | Value |\n| --- | --- |\n| Net | **1100** |\n\n- Groceries\n- Transport\n\n[Details](https://example.com)'
  );
  assert.match(html, /assistant-markdown-table/);
  assert.match(html, /<strong>1100<\/strong>/);
  assert.match(html, /assistant-markdown-list/);
  assert.match(html, /href="https:\/\/example.com"/);
});

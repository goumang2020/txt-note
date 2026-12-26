import { readFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import vm from 'node:vm';
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { JSDOM } from 'jsdom';

const dist = fileURLToPath(new URL('../dist/', import.meta.url));
const src = name => readFileSync(path.join(dist, name), 'utf8');
const date = new Date('2026-12-26T00:00:00.000Z');
const url = 'https://example.test/guide/chapter?version=1';
const filler = 'Markdown 保留正文与链接，方便离线阅读和建立知识库。 '.repeat(18);
const fixture = '<!doctype html><html lang="zh"><head><title>知识库札记</title></head><body>' +
  '<nav>UNRELATED_NAV</nav><main><article><h1>知识库札记</h1><p>' + filler +
  '</p><h2>第一步</h2><p>说明 <strong>加粗</strong>、<em>斜体</em>、' +
  '<a href="../guide(second)">参见文档</a> 和 <a href="javascript:alert(1)">不安全链接</a>。</p>' +
  '<p><img alt="配图" src="../images/graph.png" onerror="alert(1)"/></p>' +
  '<pre><code class="language-js">console.log(1);</code></pre>' +
  '<table><thead><tr><th>名称</th><th>值</th></tr></thead><tbody><tr><td>A</td><td>1</td></tr></tbody></table>' +
  '<form><input value="SECRET_TEXT"><textarea>SECRET_TEXTAREA</textarea></form>' +
  '<script>SECRET_SCRIPT</script><p hidden>SECRET_HIDDEN</p>' +
  '<p>' + filler + '</p></article></main><footer>UNRELATED_FOOTER</footer></body></html>';
const scripts = ['vendor/Readability.js', 'vendor/turndown.js', 'vendor/turndown-plugin-gfm.js', 'clip.js'];

function makeWindow(html = fixture, location = url) {
  const dom = new JSDOM(html, { url: location, runScripts: 'outside-only' });
  dom.window.TextEncoder = TextEncoder;
  return dom.window;
}
function load(window, files = scripts) {
  for (const file of files) window.eval(src(file));
}
function convert(html, location = url) {
  const window = makeWindow(html, location);
  load(window);
  return window.txtNoteClipPage(window.document, location, date);
}

test('article becomes Markdown with source and preserved formatting, safe absolute links and image', () => {
  const window = makeWindow();
  const original = window.document.body.innerHTML;
  load(window);
  const result = window.txtNoteClipPage(window.document, url, date);
  assert.equal(result.title, '知识库札记');
  assert.match(result.markdown, /^# 知识库札记\n\nSource: <https:\/\/example\.test\/guide\/chapter\?version=1>\n\nClipped: 2026-12-26T00:00:00\.000Z/);
  assert.equal((result.markdown.match(/^# 知识库札记$/gm) || []).length, 1);
  assert.match(result.markdown, /## 第一步/);
  assert.match(result.markdown, /\*\*加粗\*\*/);
  assert.match(result.markdown, /\*斜体\*/);
  assert.match(result.markdown, /\[参见文档\]\(<https:\/\/example\.test\/guide\(second\)>\)/);
  assert.match(result.markdown, /!\[配图\]\(<https:\/\/example\.test\/images\/graph\.png>\)/);
  assert.match(result.markdown, /```js\nconsole\.log\(1\);\n```/);
  assert.match(result.markdown, /\| 名称 \| 值 \|/);
  assert.doesNotMatch(result.markdown, /javascript:|onerror|SECRET_|UNRELATED_|<script/);
  assert.equal(window.document.body.innerHTML, original);
});

test('short document falls back gracefully and tables without a header are converted, never raw HTML', () => {
  const result = convert('<title>A [short] document</title><main><p>Short text.</p><p><a href="/one">one</a></p><table><tr><td>one</td><td onclick="oops()">two|three</td></tr></table></main>');
  assert.match(result.markdown, /# A \\\[short\\\] document/);
  assert.match(result.markdown, /Short text\./);
  assert.match(result.markdown, /\[one\]\(<https:\/\/example\.test\/one>\)/);
  assert.match(result.markdown, /\| one \| two\\\|three \|/);
  assert.doesNotMatch(result.markdown, /<table|onclick/);
});

test('empty page, credentials and non-web pages fail without a clipping result', () => {
  assert.throws(() => convert('<title>blank</title><body><form><textarea>secret</textarea></form></body>'), /No readable/);
  assert.throws(() => convert(fixture, 'file:///tmp/document.html'), /HTTP or HTTPS/);
  assert.throws(() => convert(fixture, 'https://name:password@example.test/'), /HTTP or HTTPS/);
});

test('toolbar entry point calls injection in isolated world and downloads UTF-8 .md', async () => {
  const window = makeWindow();
  const record = { scripts: [], downloads: [], badges: [], titles: [] };
  let listener;
  const chrome = {
    action: {
      onClicked: {addListener(callback) { listener = callback; }},
      async setBadgeText(value) {record.badges.push(value.text);},
      async setBadgeBackgroundColor() {},
      async setTitle(value) {record.titles.push(value.title);}
    },
    scripting: {
      async executeScript(options) {
        assert.equal(options.world, 'ISOLATED');
        assert.equal(options.target.tabId, 17);
        if (options.files) {record.scripts.push(...options.files); load(window, options.files); return [{}];}
        return [{result: window.eval('(' + options.func.toString() + ')()')}];
      }
    },
    downloads: {async download(value) {record.downloads.push(value); return 1;}}
  };
  vm.runInNewContext(src('background.js'), {chrome, TextEncoder, btoa});
  await listener({id: 17, url});
  assert.deepEqual(record.scripts, scripts);
  assert.deepEqual(record.badges, ['...', 'OK']);
  assert.equal(record.downloads.length, 1);
  const downloaded = record.downloads[0];
  assert.equal(downloaded.filename, '知识库札记.md');
  assert.equal(downloaded.conflictAction, 'uniquify');
  assert.match(downloaded.url, /^data:text\/markdown;charset=utf-8;base64,/);
  assert.match(Buffer.from(downloaded.url.split(',')[1], 'base64').toString('utf8'), /^# 知识库札记/);
});

test('toolbar reports restricted tabs and extraction failures without creating empty files', async () => {
  let listener;
  const badges = [];
  let attempts = 0, downloads = 0;
  const chrome = {
    action: {
      onClicked: {addListener(callback) { listener = callback; }},
      async setBadgeText(value) {badges.push(value.text);},
      async setBadgeBackgroundColor() {},
      async setTitle() {}
    },
    scripting: {async executeScript() {attempts++; throw new Error('permission denied');}},
    downloads: {async download() {downloads++;}}
  };
  vm.runInNewContext(src('background.js'), {chrome, TextEncoder, btoa});
  await listener({id: 3, url: 'chrome://settings/'});
  assert.equal(attempts, 0);
  await listener({id: 3, url});
  assert.equal(attempts, 1);
  assert.equal(downloads, 0);
  assert.deepEqual(badges, ['...', '!', '...', '!']);
});

test('manifest loads only local code on click and distributes upstream notices', () => {
  const manifest = JSON.parse(src('manifest.json'));
  assert.deepEqual(manifest.permissions.sort(), ['activeTab', 'downloads', 'scripting']);
  assert.ok(!manifest.host_permissions);
  assert.ok(!manifest.content_scripts);
  assert.ok(!manifest.externally_connectable);
  assert.match(src('vendor/readability-LICENSE.md'), /Apache License/);
  assert.match(src('vendor/turndown-LICENSE'), /MIT License/);
  assert.match(src('vendor/turndown-plugin-gfm-LICENSE'), /MIT License/);
});

test('raw HTML in page text is neutralized and unsafe schemes are not emitted as Markdown links', () => {
  const result = convert('<title>Safe [title]</title><main><p>Keep &lt;script&gt; and literal &lt;img src=x onerror=y&gt;</p>' +
    '<p><a href="txtnote:evil">internal looking text</a> <a href="data:text/html,evil">data</a></p>' +
    '<table><tr><td>&lt;img src=x onerror=y&gt;</td><td>[[untrusted]]</td></tr></table></main>');
  assert.match(result.markdown, /&lt;script&gt;/);
  assert.doesNotMatch(result.markdown, /<img|<script|txtnote:evil|data:text\/html/);
  assert.match(result.markdown, /\\\[\\\[untrusted\\\]\\\]/);
});

test('filename normalization handles traversal, Windows devices and long Unicode titles', () => {
  const context = vm.createContext({chrome: {action: {onClicked: {addListener() {}}}}, TextEncoder, btoa});
  vm.runInContext(src('background.js'), context);
  assert.equal(vm.runInContext("safeFilename('CON')", context), '_CON.md');
  assert.doesNotMatch(vm.runInContext("safeFilename('../a/../b: test')", context), /[\\/:]/);
  const filename = vm.runInContext("safeFilename('笔记😀'.repeat(200))", context);
  assert.ok(Buffer.byteLength(filename, 'utf8') <= 153);
  assert.ok(!filename.includes('\ufffd'));
  assert.ok(filename.endsWith('.md'));
});

test('navigation between clicking toolbar and extraction produces no file', async () => {
  let listener;
  let downloads = 0, badge = '';
  const chrome = {
    action: {
      onClicked: {addListener(callback) { listener = callback; }},
      async setBadgeText(value) {badge = value.text;},
      async setBadgeBackgroundColor() {},
      async setTitle() {}
    },
    scripting: {async executeScript(options) {
      return options.files ? [{}] : [{result: {title: 'Changed', markdown: '# Changed', sourceUrl: 'https://example.test/elsewhere'}}];
    }},
    downloads: {async download() {downloads++;}}
  };
  vm.runInNewContext(src('background.js'), {chrome, TextEncoder, btoa});
  await listener({id: 17, url});
  assert.equal(downloads, 0);
  assert.equal(badge, '!');
});

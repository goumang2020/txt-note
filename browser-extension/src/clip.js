/* Injected only on a user's toolbar click, into the extension's isolated world. */
(() => {
  'use strict';

  const MAX_ELEMENTS = 40000;
  const MAX_BYTES = 2 * 1024 * 1024;
  const ACTIVE_ELEMENTS = 'script,style,noscript,iframe,frame,object,embed,form,textarea,select,button,svg,canvas,video,audio,[contenteditable="true"],[hidden]';

  function webUrl(value, base) {
    try {
      const url = new URL(value, base);
      if (url.protocol !== 'http:' && url.protocol !== 'https:') return null;
      if (url.username || url.password) return null;
      return url.href;
    } catch {
      return null;
    }
  }

  function sanitize(root, base, stripAttributes) {
    root.querySelectorAll(ACTIVE_ELEMENTS).forEach(element => element.remove());
    // Preserve static task-list checkboxes, never text/password input fields.
    root.querySelectorAll('input').forEach(element => {
      if (!(element.type === 'checkbox' && element.disabled)) element.remove();
    });
    root.querySelectorAll('a[href]').forEach(element => {
      const raw = element.getAttribute('href');
      const url = raw?.trim() ? webUrl(raw, base) : null;
      if (url) element.setAttribute('href', url);
      else element.removeAttribute('href');
    });
    root.querySelectorAll('img').forEach(element => {
      const url = [element.getAttribute('src'), element.getAttribute('data-src'), element.getAttribute('data-original')]
        .filter(value => value?.trim()).map(value => webUrl(value, base)).find(Boolean);
      if (url) element.setAttribute('src', url);
      else element.replaceWith(element.ownerDocument.createTextNode(element.getAttribute('alt') || ''));
      element.removeAttribute('srcset');
    });
    if (stripAttributes) {
      root.querySelectorAll('nav,footer,aside,[role="navigation"]').forEach(element => element.remove());
      const allowed = {
        A: ['href', 'title'], IMG: ['src', 'alt', 'title'], CODE: ['class'],
        INPUT: ['type', 'checked', 'disabled'], TD: ['colspan', 'rowspan'], TH: ['colspan', 'rowspan'], OL: ['start']
      };
      root.querySelectorAll('*').forEach(element => {
        for (const attribute of [...element.attributes]) {
          if (!(allowed[element.tagName] || []).includes(attribute.name)) element.removeAttribute(attribute.name);
        }
        if (element.tagName === 'CODE') {
          const language = element.className.match(/(?:^|\s)language-([\w+-]+)(?:\s|$)/);
          if (language) element.className = 'language-' + language[1];
          else element.removeAttribute('class');
        }
      });
    }
  }

  // Avoid raw HTML from GFM's fallback for tables without a header.
  // For irregular tables, preserve cells as ordinary Markdown rows instead
  // of copying the webpage's HTML or any event handler into the note.
  function addHeaderlessTableRule(converter) {
    converter.addRule('headerlessTable', {
      filter(node) {
        if (node.nodeName !== 'TABLE') return false;
        const first = node.rows[0];
        return !first || ![...first.cells].every(cell => cell.tagName === 'TH');
      },
      replacement(_content, table) {
        const rows = [...table.rows];
        if (!rows.length) return '\n\n';
        const columns = Math.max(...rows.map(row => row.cells.length));
        if (!columns) return '\n\n';
        const makeRow = cells => '| ' + cells.join(' | ') + ' |';
        const escapeCell = text => escapeTitle(normalizeTitle(text)).replace(/\|/g, '\\|');
        return '\n\n' + [
          makeRow(Array.from({length: columns}, (_, i) => String(i + 1))),
          makeRow(Array(columns).fill('---')),
          ...rows.map(row => makeRow(Array.from({length: columns}, (_, i) => escapeCell(row.cells[i]?.textContent || ''))))
        ].join('\n') + '\n\n';
      }
    });
  }

  function normalizeTitle(value) {
    return String(value || '').replace(/\s+/g, ' ').trim();
  }

  // Escape Markdown metacharacters in article titles; title is plain text.
  function escapeTitle(value) {
    return value.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      .replace(/[\\`*_\[\]#]/g, '\\$&');
  }

  function clipPage(doc = document, pageUrl = location.href, date = new Date()) {
    const source = webUrl(pageUrl, pageUrl);
    if (!source) throw new Error('Open an HTTP or HTTPS webpage first.');
    if (!doc.body) throw new Error('This page does not contain a readable document.');
    if (doc.querySelectorAll('*').length > MAX_ELEMENTS) throw new Error('This page is too large to clip at once.');
    const base = doc.baseURI || source;

    // Readability mutates its input. Operate only on a detached copy so the
    // page remains untouched, and normalize URLs before Readability cleans it.
    const cloned = doc.cloneNode(true);
    sanitize(cloned, base, false);
    let article = null;
    try {
      article = new Readability(cloned, { maxElemsToParse: MAX_ELEMENTS, keepClasses: true }).parse();
    } catch {
      // Some very small or malformed pages cannot be processed by Readability.
      // Recover the main-content fragment without retaining unrelated forms.
    }

    const section = doc.createElement('template');
    if (article?.content && article.textContent?.trim()) {
      section.innerHTML = article.content;
    } else {
      const backup = (doc.querySelector('main, article, [role="main"]') || doc.body).cloneNode(true);
      section.content.append(backup);
    }
    sanitize(section.content, base, true);
    const title = normalizeTitle(article?.title || doc.title || section.content.querySelector('h1')?.textContent)
      || new URL(source).hostname;
    const headline = section.content.querySelector('h1,h2');
    if (headline && normalizeTitle(headline.textContent) === title) headline.remove();

    const turndown = new TurndownService({
      headingStyle: 'atx', codeBlockStyle: 'fenced', bulletListMarker: '-', emDelimiter: '*', strongDelimiter: '**'
    });
    const escapeMarkdown = turndown.escape.bind(turndown);
    turndown.escape = text => escapeMarkdown(text).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
    turndown.use(turndownPluginGfm.gfm);
    addHeaderlessTableRule(turndown);
    // Override the default link renderer: keep parentheses and spaces in URLs safe.
    turndown.addRule('safeWebLink', {
      filter: node => node.nodeName === 'A' && !!node.getAttribute('href'),
      replacement: (content, node) => '[' + (content || escapeTitle(node.getAttribute('href'))) + '](<' + node.getAttribute('href') + '>)'
    });
    turndown.addRule('safeWebImage', {
      filter: node => node.nodeName === 'IMG' && !!node.getAttribute('src'),
      replacement: (_content, node) => '![' + escapeTitle(normalizeTitle(node.getAttribute('alt'))) + '](<' + node.getAttribute('src') + '>)'
    });
    const body = turndown.turndown(section.content).trim();
    if (!body) throw new Error('No readable article text was found.');
    const markdown = '# ' + escapeTitle(title) + '\n\nSource: <' + source + '>\n\nClipped: ' +
      date.toISOString() + '\n\n---\n\n' + body + '\n';
    if (new TextEncoder().encode(markdown).length > MAX_BYTES) throw new Error('The Markdown is larger than 2 MiB.');
    return { title, markdown, sourceUrl: source };
  }

  // Isolated extension world only. The script deliberately exposes no message
  // handler or page API, and uses no network requests.
  globalThis.txtNoteClipPage = clipPage;
})();

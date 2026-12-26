'use strict';

const MAX_BYTES = 2 * 1024 * 1024;

function safeFilename(value) {
  let stem = String(value || 'Web clip').replace(/[<>:"/\\|?*\x00-\x1f\x7f]/g, ' ')
    .replace(/\s+/g, ' ').trim().replace(/^\.+|[. ]+$/g, '');
  let short = '';
  for (const character of stem) {
    if (new TextEncoder().encode(short + character).length > 150) break;
    short += character;
  }
  short = short.replace(/[. ]+$/g, '') || 'Web clip';
  if (/^(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\.|$)/i.test(short)) short = '_' + short;
  return short + '.md';
}

function markdownDataUrl(markdown) {
  const bytes = new TextEncoder().encode(markdown);
  if (!bytes.length || bytes.length > MAX_BYTES) throw new Error('Empty or oversized Markdown.');
  let binary = '';
  // Avoid passing a huge array to Function.apply.
  for (let i = 0; i < bytes.length; i += 8192) binary += String.fromCharCode(...bytes.subarray(i, i + 8192));
  return 'data:text/markdown;charset=utf-8;base64,' + btoa(binary);
}

async function status(tabId, text, color, title) {
  try {
    await chrome.action.setBadgeBackgroundColor({tabId, color});
    await chrome.action.setBadgeText({tabId, text});
    await chrome.action.setTitle({tabId, title});
  } catch { /* The source tab may have been closed. */ }
}

async function clipTab(tab) {
  if (tab.id == null) return;
  const tabId = tab.id;
  await status(tabId, '...', '#716958', 'txtNote: clipping the current page…');
  try {
    if (!/^https?:\/\//i.test(tab.url || '')) throw new Error('Only HTTP and HTTPS webpages can be clipped.');
    await chrome.scripting.executeScript({
      target: {tabId}, world: 'ISOLATED',
      files: ['vendor/Readability.js', 'vendor/turndown.js', 'vendor/turndown-plugin-gfm.js', 'clip.js']
    });
    const [injected] = await chrome.scripting.executeScript({
      target: {tabId}, world: 'ISOLATED',
      func: () => globalThis.txtNoteClipPage()
    });
    const result = injected?.result;
    if (result?.sourceUrl !== tab.url) throw new Error('The page changed while clipping. Click again.');
    if (typeof result?.markdown !== 'string' || !result.markdown.trim()) throw new Error('No Markdown returned.');
    await chrome.downloads.download({
      url: markdownDataUrl(result.markdown), filename: safeFilename(result.title),
      conflictAction: 'uniquify', saveAs: false
    });
    await status(tabId, 'OK', '#3C7661', 'txtNote: Markdown download started. Import the .md file in txtNote.');
  } catch (error) {
    await status(tabId, '!', '#B54B3C', 'txtNote: ' + String(error?.message || 'Could not clip this page.').slice(0, 140));
  }
}

chrome.action.onClicked.addListener(clipTab);

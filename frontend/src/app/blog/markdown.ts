import { Marked } from 'marked';

const md = new Marked({ gfm: true, breaks: false, async: false });

/**
 * Markdown to HTML for [innerHTML]. Angular sanitizes whatever is bound to innerHTML (it strips scripts, event
 * handlers and javascript: URLs), and only the admin can write posts, so the output is not sanitized again here.
 */
export function renderMarkdown(source: string): string {
  return md.parse(source) as string;
}

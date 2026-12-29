"use strict";
// Shows the repository's own documentation. A small reader for the Markdown it uses; everything becomes text nodes, never HTML.
const weftDocs = (make) => {
  const SOURCE = "https://github.com/KhubaibKhan4/weft/blob/main/";
  const FILES = [["tutorial", "Tutorial"], ["guide", "Guide"], ["components", "All components"], ["protocol", "Document format"], ["dashboard", "Dashboard"], ["app-services", "App services"]];
  const slug = (s) => s.toLowerCase().replace(/[^\p{L}\p{N}\s_-]/gu, "").trim().replace(/\s/g, "-"), loaded = new Map();
  const load = (name) => { if (!loaded.has(name)) loaded.set(name, fetch("docs/" + name).then((r) => { if (!r.ok) throw new Error("This page does not exist."); return r.text(); }).catch((e) => { loaded.delete(name); throw e; })); return loaded.get(name); };

  function address(to, file) {
    if (/^https?:\/\//.test(to)) return to; const [path, part] = to.split("#");
    if (!path) return `#/docs/${file}/${part}`; const own = /^([a-z-]+)\.md$/.exec(path)?.[1];
    if (own && FILES.some(([f]) => f === own)) return `#/docs/${own}${part ? "/" + part : ""}`; if (/^[a-z][a-z0-9+.-]*:/i.test(to)) return null;
    return SOURCE + (path.startsWith("../") ? path.slice(3) : "docs/" + path) + (part ? "#" + part : "");
  }
  function inline(text, file) {
    const out = [], rule = /`([^`]+)`|\*\*(.+?)\*\*|!\[([^\]]*)\]\([^)]*\)|\[((?:[^\]`]|`[^`]*`)+)\]\(([^)\s]+)\)|<(https?:[^>]+)>/g; let last = 0;
    for (const m of text.matchAll(rule)) {
      out.push(text.slice(last, m.index)); last = m.index + m[0].length;
      if (m[1] !== undefined) out.push(make("code", { textContent: m[1].replaceAll("\\|", "|") })); else if (m[2] !== undefined) out.push(make("strong", {}, ...inline(m[2], file))); else if (m[3] !== undefined) out.push(m[3]);
      else { const href = address(m[5] ?? m[6], file), kids = m[4] ? inline(m[4], file) : [m[6]]; out.push(...(href ? [make("a", { href }, ...kids)] : kids)); }
    }
    return [...out, text.slice(last)].filter((t) => t !== "");
  }
  function read(lines, file) {
    const out = []; let i = 0; const starts = (l) => /^(#{1,6} |```|\s*[-*] |\s*\d+\. |\||> |---+$)/.test(l);
    while (i < lines.length) {
      const line = lines[i];
      if (!line.trim() || /^---+$/.test(line)) { i++; continue; }
      const fence = /^\s*```(\w*)/.exec(line);
      if (fence) { const code = []; i++; while (i < lines.length && !/^\s*```\s*$/.test(lines[i])) code.push(lines[i++]); i++; const text = code.join("\n"); out.push(make("div", { className: "code" }, make("button", { type: "button", textContent: "Copy", onclick: async (e) => { try { await navigator.clipboard.writeText(text); e.target.textContent = "Copied"; } catch { e.target.textContent = "Select it to copy"; } } }), make("pre", {}, make("code", { textContent: text })))); continue; }
      const head = /^(#{1,6}) (.*)/.exec(line);
      if (head) { const e = make("h" + Math.min(4, head[1].length), {}, ...inline(head[2], file)); e.id = "doc-" + slug(head[2].replace(/`/g, "")); out.push(e); i++; continue; }
      if (line.startsWith("|")) {
        const cells = (l) => l.trim().replace(/^\||\|$/g, "").split(/(?<!\\)\|/).map((c) => c.trim()), rows = []; while (i < lines.length && lines[i].startsWith("|")) rows.push(cells(lines[i++]));
        const [first, , ...rest] = rows; out.push(make("div", { className: "scroll" }, make("table", {}, make("thead", {}, make("tr", {}, ...first.map((c) => make("th", { scope: "col" }, ...inline(c, file))))), make("tbody", {}, ...rest.map((r) => make("tr", {}, ...r.map((c) => make("td", {}, ...inline(c, file))))))))); continue;
      }
      const item = /^(\s*)([-*]|\d+\.) (.*)/.exec(line);
      if (item) {
        const list = make(/\d/.test(item[2]) ? "ol" : "ul"), depth = item[1].length;
        while (i < lines.length) {
          const next = /^(\s*)([-*]|\d+\.) (.*)/.exec(lines[i]); if (!next || next[1].length !== depth) break;
          const inner = depth + next[2].length + 1, body = [next[3]]; i++;
          while (i < lines.length && (lines[i].trim() ? /^\s*/.exec(lines[i])[0].length > depth || !starts(lines[i]) && lines[i - 1].trim() : /^\s+\S/.test(lines[i + 1] ?? "") && /^\s*/.exec(lines[i + 1])[0].length > depth)) body.push(lines[i++].replace(new RegExp(`^\\s{0,${inner}}`), ""));
          const kids = read(body, file); list.append(make("li", {}, ...(kids[0]?.tagName === "P" ? [...kids[0].childNodes, ...kids.slice(1)] : kids))); while (i < lines.length && !lines[i].trim() && /^(\s*)([-*]|\d+\.) /.exec(lines[i + 1] ?? "")?.[1].length === depth) i++;
        }
        out.push(list); continue;
      }
      if (line.startsWith(">")) { const quote = []; while (i < lines.length && lines[i].startsWith(">")) quote.push(lines[i++].replace(/^> ?/, "").replace(/^\[!\w+\]$/, "")); out.push(make("blockquote", {}, ...read(quote, file))); continue; }
      const words = [line.trim()]; i++; while (i < lines.length && lines[i].trim() && !starts(lines[i])) words.push(lines[i++].trim()); out.push(make("p", {}, ...inline(words.join(" "), file)));
    }
    return out;
  }
  /** Splits at "## ", except inside code. */
  function split(text) {
    const parts = [{ title: "", lines: [] }]; let code = false;
    for (const l of text.split("\n")) { if (/^\s*```/.test(l)) code = !code; if (!code && l.startsWith("## ")) parts.push({ title: l.slice(3).replace(/`/g, ""), lines: [] }); parts.at(-1).lines.push(l); }
    return parts.map((p) => ({ ...p, slug: slug(p.title), inside: p.lines.filter((l) => /^###+ /.test(l)).map((l) => slug(l.replace(/^#+ /, "").replace(/`/g, ""))) }));
  }
  /** Every page, in reading order. The guide is long, so each of its parts is a page. */
  async function pages() {
    const all = await Promise.all(FILES.map(async ([file, title]) => {
      const text = await load(file); if (file !== "guide") return [{ file, title, group: file === "tutorial" ? "Start" : file === "guide" ? "Guide" : "Reference", href: `#/docs/${file}`, text, lines: text.split("\n"), parts: split(text).slice(1) }];
      return split(text).slice(1).map((p) => ({ file, title: p.title, group: "Guide", part: p.slug, inside: p.inside, href: `#/docs/guide/${p.slug}`, text: p.lines.join("\n"), lines: p.lines.map((l) => l.replace(/^#(#+ )/, "$1")), parts: [] }));
    }));
    return all.flat();
  }
  const find = (all, file, part) => (file === "guide" ? all.find((p) => p.file === file && (p.part === part || p.inside.includes(part))) ?? all.find((p) => p.file === file) : all.find((p) => p.file === file));
  const search = (all, words) => { const w = words.toLowerCase().split(/\s+/).filter(Boolean); return all.map((p) => { const title = p.title.toLowerCase(), text = p.text.toLowerCase(); return [p, w.every((x) => text.includes(x) || title.includes(x)) ? w.reduce((n, x) => n + (title.includes(x) ? 50 : 0) + Math.min(9, text.split(x).length - 1), 0) : 0]; }).filter(([, n]) => n).sort((a, b) => b[1] - a[1]).map(([p]) => p); };
  function article(all, page) {
    const i = all.indexOf(page), near = (p, label) => p && make("a", { href: p.href, className: "near" }, make("span", { textContent: label }), make("b", { textContent: p.title }));
    return make("article", { className: "doc" }, ...read(page.lines, page.file), make("nav", { className: "nears", ariaLabel: "More pages" }, ...[near(all[i - 1], "Before"), near(all[i + 1], "Next")].filter(Boolean)), make("p", {}, make("a", { href: `${SOURCE}docs/${page.file}.md`, textContent: "See this page on GitHub" })));
  }
  const changelog = async () => read((await fetch("docs/changelog").then((r) => r.text())).split("\n").slice(1).map((l) => l.replaceAll("](docs/", "](").replaceAll("](starter/", "](../starter/")), "guide");
  /** The table of components, as data. */
  async function components() {
    return (await load("components")).split("\n").filter((l) => l.startsWith("| `")).map((l) => { const [name, about, props, events, slots = ""] = l.slice(1).split(/(?<!\\)\|/).map((c) => c.trim()); return { name: name.replaceAll("`", ""), about: about.replaceAll("`", "").replaceAll("\\|", "|"), props: props.replaceAll("`", "").split(/\s+/).filter(Boolean), events: events.replaceAll("`", "").split(/\s+/).filter(Boolean), slots: slots.replaceAll("`", "").split(/\s+/).filter(Boolean) }; });
  }
  return { pages, find, search, article, changelog, components };
};

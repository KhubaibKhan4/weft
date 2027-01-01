"use strict";
// Dashboard views that share telemetry or publish app configuration.
function appStudio({ $, make, ask, actionButton: button, card, hint, csv, when, percent, at, run, notice, confirm,
  openDialog, line, words, choose, state, remember, eventRow, results }) {
  const heading = textContent => make("h3", { textContent });
  const row = (...kids) => make("div", { className: "row" }, ...kids);
  const block = (...kids) => make("div", { className: "panels" }, ...kids);
  const strong = textContent => make("strong", { textContent });
  const label = textContent => make("span", { textContent });
  const badge = (textContent, style = "") => make("span", { className: "tag " + style, textContent });
  const link = (name, title) => make("a", { href: "#" + at(name), textContent: title });
  const count = value => value == null ? "—" : value.toLocaleString();
  const money = value => (value / 100).toLocaleString("en-US", { style: "currency", currency: "USD" });
  const ratio = (a, b) => b ? percent(a / b * 100) : "—";
  const crashFree = g => ratio(g.sessions - g.crashed, g.sessions);
  const stat = (name, n, detail) => make("div", { className: "stat" }, label(name), strong(n), label(detail));
  const stats = (...items) => make("div", { className: "stats" }, ...items);
  const svg = (tag, attrs, ...kids) => {
    const el = document.createElementNS("http://www.w3.org/2000/svg", tag);
    for (const [k, v] of Object.entries(attrs)) el.setAttribute(k, v);
    el.append(...kids);
    return el;
  };
  // The chart is drawn again with every report. It moves from the last values to the new ones, and keeps the point someone looks at.
  const still = matchMedia("(prefers-reduced-motion: reduce)");
  let drawn = null, looking = null, moving = 0;
  function timeline(data) {
    const values = data.timeline, last = values.length - 1, max = Math.max(...values, 1), from = drawn?.length === values.length ? drawn : values.map(() => 0);
    const time = (i, more = {}) => new Date(data.from + (data.at - data.from) * i / last).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", ...more });
    const x = i => i * 900 / last, y = v => 152 - 145 * v / max;
    const area = svg("path", { fill: "url(#volumeFill)" }), line = svg("path", { fill: "none", stroke: "var(--accent)", "stroke-width": 2.5, "vector-effect": "non-scaling-stroke", "stroke-linejoin": "round" });
    const graph = svg("svg", { viewBox: "0 0 900 160", preserveAspectRatio: "none", "aria-hidden": "true" },
      svg("defs", {}, svg("linearGradient", { id: "volumeFill", x2: 0, y2: 1 },
        svg("stop", { offset: "0%", "stop-color": "#11be97", "stop-opacity": .34 }),
        svg("stop", { offset: "100%", "stop-color": "#11be97", "stop-opacity": .02 }))),
      ...[7, 55, 103, 152].map(y => svg("path", { d: "M0 " + y + "h900", stroke: "var(--line)", "stroke-dasharray": "4 5" })), area, line);
    const cross = make("i", { className: "volume-cross", hidden: true }), dot = make("i", { className: "volume-dot", hidden: true }), tip = make("div", { className: "volume-tip", hidden: true });
    const plot = make("div", { className: "volume", tabIndex: 0 }, graph, cross, dot, tip);
    plot.setAttribute("role", "group"); plot.setAttribute("aria-label", "Event volume over time. Peak " + max + " events per interval. Use the left and right arrow keys to read each interval."); tip.setAttribute("role", "status");
    const shape = v => { const path = "M" + v.map((n, i) => x(i) + "," + y(n)).join(" L"); line.setAttribute("d", path); area.setAttribute("d", path + " L900 152 H0Z"); };
    function look(i) {
      looking = i; cross.hidden = dot.hidden = tip.hidden = i === null; if (i === null) return;
      const left = 100 * i / last; cross.style.left = dot.style.left = left + "%"; dot.style.top = 100 * y(values[i]) / 160 + "%";
      tip.style.left = left + "%"; tip.style.transform = "translateX(" + -left + "%)"; tip.replaceChildren(strong(count(values[i])), label((values[i] === 1 ? "event" : "events") + " · " + time(i, { second: "2-digit" })));
    }
    plot.onpointermove = e => { const box = plot.getBoundingClientRect(); look(Math.max(0, Math.min(last, Math.round((e.clientX - box.left) / box.width * last)))); };
    plot.onpointerleave = () => look(null); // A refresh takes the chart away, which also takes the focus. Only leaving it closes the value.
    plot.onblur = () => setTimeout(() => { if (plot.isConnected && document.activeElement !== plot) look(null); });
    plot.onkeydown = e => { const next = { ArrowLeft: (looking ?? last + 1) - 1, ArrowRight: (looking ?? last - 1) + 1, Home: 0, End: last }[e.key]; if (e.key === "Escape") look(null); if (next === undefined) return; e.preventDefault(); look(Math.max(0, Math.min(last, next))); };
    const focused = document.activeElement?.classList.contains("volume"); if (focused) queueMicrotask(() => plot.focus({ preventScroll: true }));
    cancelAnimationFrame(moving); drawn = values;
    if (still.matches || values.every((v, i) => v === from[i])) shape(values);
    else { shape(from); const began = performance.now(), go = now => { const t = Math.max(0, Math.min(1, (now - began) / 500)), k = 1 - (1 - t) ** 3; shape(values.map((v, i) => from[i] + (v - from[i]) * k)); if (t < 1) moving = requestAnimationFrame(go); }; moving = requestAnimationFrame(go); }
    look(looking !== null && looking <= last ? looking : null);
    const axis = make("div", { className: "axis" }, ...[0,.25,.5,.75,1].map(n => label(time(n * last))));
    return card("Event volume", hint("Peak " + count(Math.max(...values)) + " events per " + ((data.at - data.from) / 30000) + " seconds"), plot, axis);
  }
  const dimensions = { source:"Acquisition source", campaign:"Campaign", country:"Country", screen:"Screen", event:"Event",
    platform:"Platform", device:"Device model", os:"Operating system", network:"Network", build:"App build", revision:"Screen revision" };
  const filters = { platform:"platform", build:"build", screen:"screen-filter", source:"source", country:"country",campaign:"campaign",device:"device",os:"os",network:"network",revision:"revision" };
  const short = { platform:"All platforms", build:"All builds", screen:"All screens", source:"All sources", country:"All countries",campaign:"All campaigns",device:"All devices",os:"All OS versions",network:"All networks",revision:"All revisions" };
  let data, timer, epoch = 0, paused = false, stream, pending = false;
  function watchChanges() {
    const listen = active() && !paused && state().prefs.frequency === 2 && "EventSource" in window;
    if (!listen) { stream?.close(); stream = null; return; }
    if (stream) return;
    stream = new EventSource("api/insights/live");
    stream.onmessage = () => { if (!pending && !paused && active()) refresh(); };
  }
  function fillOptions(name, values) {
    const box = $(filters[name]), previous = box.value;
    const next = [...new Set([...values, ...(previous ? [previous] : [])])];
    const key = JSON.stringify(next);
    if (box.dataset.options === key) return;
    box.dataset.options = key;
    box.replaceChildren(new Option(short[name], ""), ...next.map(v => new Option(v, v)));
    box.value = previous;
  }
  for (const name of Object.keys(filters)) fillOptions(name, []);
  function breakdown(key, health = false) {
    const groups = data.groups[key];
    const total = Math.max(1, ...groups.map(g => g.count));
    return card(dimensions[key], ...(!groups.length ? [hint("No data")] : groups.slice(0, 7).map(g => {
      const name = filters[key] ? button(g.name, () => {
        $(filters[key]).value = g.name; refresh(); $("list").scrollTo(0,0);
      }, "link") : strong(g.name);
      return make("div", { className: "breakdown" }, row(name, label(health ? crashFree(g) + " crash-free" :
        count(g.count) + " · " + ratio(g.count, data.events))),
        make("progress", { max: health ? g.sessions : total, value: health ? g.sessions - g.crashed : g.count, ariaLabel: g.name }),
        make("small", { textContent: count(g.sessions) + " sessions · " + (health ? g.crashed + " with crashes" : money(g.revenue)) }));
    })));
  }
  function issueMatches() {
    const term = $("issue-search").value.toLowerCase(), status = $("issue-status").value;
    return (data?.issues ?? []).filter(i => (!status || status === i.status) &&
      [i.key, i.priority, i.owner, i.device, i.os, i.build, i.screen, i.platform].some(v => v?.toLowerCase().includes(term)));
  }
  function compareBuilds() {
    const groups = [...data.groups.build].sort((a,b) => b.name.localeCompare(a.name,undefined,{ numeric:true }));
    const base = $("base-build"), next = $("next-build"), out = $("build-delta");
    $("compare-options").hidden = groups.length < 2;
    if (groups.length < 2) return out.replaceChildren(hint("Select a window with at least two builds and clear the build filter."));
    const names = groups.map(g => g.name);
    for (const [select,index] of [[base,1],[next,0]]) {
      if (select.dataset.names === JSON.stringify(names)) continue;
      const value = names.includes(select.value) ? select.value : names[index];
      select.replaceChildren(...names.map(n => new Option(n,n,false,n === value)));
      select.dataset.names = JSON.stringify(names);
    }
    if (base.value === next.value) return out.replaceChildren(hint("Choose two different builds."));
    const a = groups[base.selectedIndex], b = groups[next.selectedIndex];
    function metric(title, read, unit = "") {
      const x = read(a), y = read(b);
      const format = v => v == null ? "—" : count(+v.toFixed(2)) + unit;
      const diff = x == null || y == null ? null : +(y-x).toFixed(2);
      return stat(title,format(y),"From " + format(x) + (diff == null ? "" :
        " · " + (diff > 0 ? "+" : "") + count(diff) + (unit === "%" ? " pp" : unit)));
    }
    out.replaceChildren(stats(metric("Sessions",g => g.sessions),
      metric("Crash-free",g => 100*(1-g.crashed/g.sessions),"%"),
      metric("Purchase rate",g => 100*g.buyers/g.sessions,"%"),
      metric("P95 duration",g => g.p95," ms"),metric("Errors",g => g.errors),metric("Bug reports",g => g.bugs)),
      hint("Rates use unique sessions. Changes in rates are percentage points (pp). Counts depend on traffic volume."));
  }
  $("base-build").onchange = $("next-build").onchange = compareBuilds;

  function issueActions(i) {
    const actions = row(badge(i.priority,i.priority === "P1" ? "bad" : ""),label(i.owner || "Unassigned"));
    if (state().user.edit || state().user.release) {
      function action(title, patch) {
        actions.append(button(title,run(async () => {
          await ask("POST","issues",{key:i.key,status:i.status,last:i.last,version:i.version,...patch});
          await refresh();
        })));
      }
      for (const status of ["Open","Investigating","Resolved"].filter(s => s !== i.status))
        action(status === "Open" ? "Reopen" : status === "Resolved" ? "Resolve" : "Investigate",{status});
      if (i.owner) action("Unassign",{assignment:"clear"});
      else action("Assign to me",{assignment:"claim"});
      for (const priority of ["P1","P2","P3"].filter(p => p !== i.priority)) action("Set " + priority,{priority});
    }
    return actions;
  }
  function issues() {
    const visible = new Set(data.issues.map(i => i.key));
    const archived = data.tracked.filter(i => !visible.has(i.key) &&
      (!$("issue-status").value || $("issue-status").value === i.status) &&
      [i.key,i.owner,i.priority].some(v => v.toLowerCase().includes($("issue-search").value.toLowerCase())));
    $("backlog").replaceChildren(...(archived.length ? [card("Tracked outside this report",
      ...archived.map(i => make("div",{className:"incident"},row(strong(i.key),badge(i.status)),hint("Last tracked " + when(i.last)),issueActions(i))))] : []));

    const list = issueMatches();
    const expanded = new Set([...$("issue-list").querySelectorAll("details[open]")].map(el => el.dataset.key));
    const focused = $("issue-list").contains(document.activeElement) ? document.activeElement.closest(".incident") : null;
    const focusedKey = focused?.querySelector("details")?.dataset.key, focusedText = document.activeElement?.textContent;
    $("issue-list").replaceChildren(card("Issue groups", hint("Grouped by event type and code. Device details refer to the latest matching report."),
      ...(list.length ? list.map(i => {
        const actions = issueActions(i);
        const trail = make("details",{open:expanded.has(i.key)}, make("summary",{textContent:"Latest report details"}),
          hint("First seen in this window " + when(i.first) + " · " + i.network),
          ...(i.frames.length ? [strong("Stack trace"), make("pre", { textContent: i.frames.join("\n") })] : []),
          ...(i.trail.length ? i.trail.map(t => row(strong(t.event),label(t.screen),label(t.secondsAgo + "s before report"))) :
            [hint("No earlier events in this filtered session.")]));
        trail.dataset.key = i.key;
        return make("div", { className: "incident" },
          row(badge(i.key.split("/")[0], i.key.startsWith("crash/") ? "bad" : "plan"), strong(i.key.split("/")[1]), badge(i.status, i.status === "Resolved" ? "live" : "rollout")),
          hint(i.count + " reports · " + i.sessions + " sessions · Last seen " + when(i.last)),
          row(state().inventory.some(s => s.id === i.screen) ? link(i.screen,i.screen) : label(i.screen),
            label([i.device,i.os,"Build " + i.build,"Revision " + i.revision].join(" · "))), trail, actions);
      }) : [hint("No matching reports.")])));
    if (focusedKey) {
      const item = [...$("issue-list").querySelectorAll("details")].find(el => el.dataset.key === focusedKey);
      [...(item?.parentNode.querySelectorAll("button,summary") ?? [])].find(el => el.textContent === focusedText)?.focus({preventScroll:true});
    }
  }
  $("issue-search").oninput = $("issue-status").onchange = issues;
  const steps = ["screen_view","tap","purchase"];
  $("funnel-inputs").onchange = () => {
    steps.forEach((_,i) => steps[i] = $("step"+i).value);
    refresh();
  };
  function drawFunnel(d) {
    const choices = [...new Set([...d.options.event,...steps])].sort();
    for (const [index,step] of steps.entries()) {
      const select = $("step"+index), key = JSON.stringify(choices);
      if (key !== select.dataset.options) {
        select.dataset.options = key;
        select.replaceChildren(...choices.map(v => new Option(v,v)));
        select.value = step;
      }
    }
    $("funnel-bars").replaceChildren(...d.funnel.map((item,i) => {
      const first = d.funnel[0].sessions, total = item.sessions;
      return make("div",{className:"breakdown"},row(strong((i+1) + " · " + item.name),label(count(total) + " sessions · " + ratio(total,first))),
        make("progress",{max:Math.max(1,first),value:total,ariaLabel:item.name}),
        i ? make("small",{textContent:count(d.funnel[i-1].sessions-total) + " lost from previous step"}) : null);
    }));
  }
  function render() {
    const d = data, health = state().view === "quality";

    const latency = n => n == null ? "—" : n + " ms";
    const coverage = d.discarded || d.first > d.from + 60000 ? hint("Rolling sample · up to 20,000 events from the last 24 hours. Earliest matching window data " + (d.first ? when(d.first) : "unavailable") + ".") : null;
    const kpis = health ? stats(stat("Crash-free sessions", crashFree(d), d.crashed + " affected"),stat("Crash reports",count(d.crashes),"Fatal events"),
      stat("P95 duration",latency(d.p95),"Timed events"),stat("Median duration",latency(d.p50),"Timed events")) :
      stats(stat($("range").value === "custom" ? "Final minute" : "Active now",count(d.active),"Sessions in the last minute"),stat("Sessions",count(d.sessions),count(d.events) + " events"),
        stat("Installs",count(d.installs),"Sessions with install"),stat("Revenue",money(d.revenue),ratio(d.buyers,d.sessions) + " purchase rate"));
    const blocks = [kpis];
    if (!health) drawFunnel(d);
    if (coverage) blocks.push(coverage);
    if (!d.events) blocks.push(card("Waiting for events", hint("Connect the app client or broaden your filters. No events were received for this selection.")));
    else if (health) blocks.push(block(breakdown("build",true),breakdown("revision",true),breakdown("device",true)));
    else {
      blocks.push(card("Screen performance · top 20 by events", ...d.performance.map(s =>
        make("div", { className: "hit" }, strong(s.screen), label(count(s.events) + " events · " + count(s.timed) + " timed"), label("P95 " + latency(s.p95))))));
      const feed = card("Latest events", ...d.recent.slice(0,5).map(e =>
        make("div", { className:"hit" }, strong(e.event), label(e.screen + " · " + e.platform), make("time", { textContent:new Date(e.at).toLocaleTimeString() }))));
      blocks.push(make("div", { className:"trend" }, timeline(d), feed),
        heading("Acquisition & engagement"),
        stats(stat("Revenue / session", d.sessions ? money(d.revenue / d.sessions) : "—","All matching sessions"),
          stat("Purchases",count(d.purchases),count(d.buyers) + " buying sessions"),
          stat("Events / session",d.sessions ? (d.events/d.sessions).toFixed(2) : "—","Average depth"),
          stat("Single event",ratio(d.singleEvent,d.sessions),"Share of sessions")),
        block(...["source","campaign","country","screen","event","platform"].map(k => breakdown(k))),
        heading("Devices & versions"), block(...["device","os","network","build","revision"].map(k => breakdown(k))));
    }
    const detail = !health && d.events ? blocks.splice(blocks.findIndex(b => b.className === "trend") + 1) : [];
    $("pulse").replaceChildren(...blocks);
    $("audience").replaceChildren(...detail);
    if (health) { compareBuilds(); issues(); }
  }
  function active() { return !document.hidden && !$("list").hidden && ["analytics","quality"].includes(state().view); }
  async function refresh() {
    const request = ++epoch;
    watchChanges();
    clearTimeout(timer);
    pending = false;
    if (!active()) return;
    const custom = $("range").value === "custom";
    $("interval").hidden = !custom;
    const q = new URLSearchParams();
    if (custom) {
      const from = Date.parse($("since").value), to = Date.parse($("until").value);
      if (!(from < to && from >= Date.now() - 86400000 && to <= Date.now())) {
        $("stream-state").textContent = "Choose an interval within the last 24 hours. Previous results shown.";
        return;
      }
      q.set("from", from); q.set("to", to);
    } else q.set("minutes", $("range").value);
    for (const [key, field] of Object.entries(filters)) q.set(key,$(field).value);
    for (const step of steps) q.append("step",step);
    try {
      pending = true;
      const response = await ask("GET","insights?" + q);
      if (request !== epoch || !active()) return;
      data = response;
      for (const [key, vals] of Object.entries(data.options)) if (filters[key]) fillOptions(key,vals);
      $("stream-state").textContent = (custom ? "Interval ending" : paused ? "Paused" : "Live") + (state().workspace.simulated ? " · Simulated traffic" : "") + " · " + new Date(data.at).toLocaleTimeString();
      const applied = Object.values(filters).filter(field => $(field).value).length;
      $("filter-toggle").textContent = applied ? "Filters · " + applied : "Filters";
      render();
    } catch (e) {
      if (request === epoch) $("stream-state").textContent = "Data unavailable · " + e.message;
    } finally {
      if (request === epoch) pending = false;
      if (request === epoch && !paused && active()) timer = setTimeout(refresh, state().prefs.frequency * 1000);
    }
  }
  $("filter-toggle").onclick = () => {
    const expanded = $("segments").classList.toggle("expanded");
    $("filter-toggle").setAttribute("aria-expanded",expanded);
  };
  $("segments").onchange = () => {
    if ($("range").value === "custom" && !$("since").value) {
      for (const [id, offset] of [["since", 3600000], ["until", 0]]) {
        const date = new Date(Date.now() - offset);
        $(id).value = new Date(+date - date.getTimezoneOffset() * 60000).toISOString().slice(0,16);
      }
    }
    refresh();
  };
  $("interval").onchange = refresh;
  $("clear-segments").onclick = () => { for (const key of Object.values(filters)) $(key).value = ""; refresh(); };
  $("pause-stream").onclick = () => {
    paused = !paused; $("pause-stream").textContent = paused ? "Resume" : "Pause";
    watchChanges();
    if (!paused) refresh(); else { clearTimeout(timer); epoch++; $("stream-state").textContent = $("stream-state").textContent.replace("Live","Paused"); }
  };
  document.addEventListener("visibilitychange", () => { if (!paused) refresh(); });
  $("report-export").onclick = () => {
    if (!data) return;
    if (state().view === "quality") csv("weft-issues", [["Issue","Status","Owner","Priority","Reports","Sessions","Screen","Last device","OS","Build","Revision","Last time UTC"],
      ...issueMatches().map(i => [i.key,i.status,i.owner,i.priority,i.count,i.sessions,i.screen,i.device,i.os,i.build,i.revision,new Date(i.last).toISOString()])]);
    else csv("weft-analytics", [["Dimension","Name","Events","Sessions","Crashed sessions","Revenue cents"],
      ...Object.entries(data.groups).flatMap(([key,groups]) => groups.map(g => [key,g.name,g.count,g.sessions,g.crashed,g.revenue]))]);
  };
  // All published settings share one version. Every edit uses the version the person reviewed.
  let history = [], deliveryRequest = 0;
  const deliveryViews = ["config","updates","messages"];
  const mode = () => ({ updates:"update", messages:"message" }[state().view] ?? "flag");
  const field = (value, extra = {}) => words(value, "", { required:true, ...extra });
  const numeric = (value,min,max) => field(value,{type:"number",min,max,step:1});
  const platforms = ["All","Android","iOS","Desktop","Web"];
  async function publish(version, entries) {
    const response = await ask("POST","delivery",{ version, entries });
    deliveryRequest++;
    history = response.versions;
    if (deliveryViews.includes(state().view)) deliveryView();
  }
  function editEntry(original) {
    const current = history[0], type = original?.kind ?? mode(), update = type === "update", message = type === "message";
    const key = field(original?.key ?? "", { maxLength:64, readOnly:!!original, placeholder:"e.g. rewards.enabled" });
    const kind = choose([["flag","Boolean"],["number","Number"],["text","Text"]],type);
    const platform = choose((update ? ["Android","iOS"] : platforms).map(p => [p,p]),original?.platform);
    platform.disabled = !!original && update;
    const value = make("textarea",{ rows:3,required:true,maxLength:500,value:original?.value ?? (update ? "Update to get the latest improvements." : "") });
    const enabled = choose([["true","True"],["false","False"]],original?.value);
    const share = numeric(original?.percent ?? 100,0,100);
    const title = field(original?.title ?? "", {required:false,maxLength:80,placeholder:"Automatic title"});
    const caption = field(original?.button ?? "", {required:false,maxLength:32,placeholder:"Update now"});
    const latest = numeric(original?.latest ?? 1,1,2147483647), minimum = numeric(original?.minimum ?? 0,0,2147483647);
    const url = field(original?.url ?? "",{type:"url",placeholder:"https://…"});
    const preview = hint("");
    const textField = line(update || message ? "App message" : "Value",value), boolField = line("Value",enabled);
    function updateForm() {
      const flag = !update && !message && kind.value === "flag";
      textField.hidden = flag; value.disabled = flag; boolField.hidden = !flag;
      preview.textContent = update ?
        "Required below build " + minimum.value + " · Optional from " + minimum.value + " to " + (Number(latest.value) - 1) + " · Current from " + latest.value :
        "This change reaches " + share.value + "% of the selected audience when apps refresh. Keep secrets out of app-visible values.";
      if (update && Number(minimum.value) === Number(latest.value)) preview.textContent = "All earlier builds in this audience must update.";
    }
    kind.onchange = share.oninput = latest.oninput = minimum.oninput = updateForm; updateForm();
    const fields = [line("Platform",platform),line("Audience (%)",share,"Stable assignment per key and app subject. Zero pauses delivery.")];
    if (!update) fields.unshift(line("Unique key",key));
    if (!update && !message) fields.push(line("Type",kind),boolField);
    if (update) fields.push(line("Latest build",latest),line("Minimum supported build",minimum,"Use 0 for an optional update only."),
      line("Dialog title",title), line("Store button",caption), line("Store URL",url,"Use play.google.com or apps.apple.com."));
    fields.push(textField,preview);
    openDialog(update ? "In-app update" : message ? "In-app announcement" : "Remote parameter", "Publish", async () => {
      const item = { key:update ? "update." + platform.value : key.value.trim(), kind:update || message ? type : kind.value,
        value:value.disabled ? enabled.value : value.value.trim(), platform:platform.value, percent:Number(share.value) };
      if (update) Object.assign(item,{ title:title.value.trim(),button:caption.value.trim(),minimum:Number(minimum.value),latest:Number(latest.value),url:url.value.trim() });
      if (!original && current.entries.some(e => e.key === item.key)) throw Error("That key or platform already exists. Edit the existing entry.");
      if (update && item.minimum > 0 && item.percent > 0 &&
        !await confirm("Require an update?", "Eligible " + item.platform + " builds below " + item.minimum + " will block app content. Verify the store listing is available.", "Publish",true))
        throw Error("No changes published.");
      await publish(current.version,original ? current.entries.map(e => e.key === original.key ? item : e) : [...current.entries,item]);
    },...fields);
  }
  function deliveryView() {
    const {view,user,workspace} = state();
    const current = history[0], type = mode();
    const subset = current.entries.filter(e => type === "flag" ? ["flag","number","text"].includes(e.kind) : e.kind === type);
    const title = { flag:"Parameters", update:"Build policies", message:"In-app announcements" }[type];
    const instruction = { flag:"Target a typed value by platform and audience. Unassigned clients use their local defaults.",
      update:"Set minimum and recommended builds. Apps using WeftAppGate show required or dismissible updates.",
      message:"Announcements appear inside connected apps after a configuration refresh." }[type];
    const elements = [];
    if (view === "messages") elements.push(inboxCard(),card("Release channels",
      row(badge("Slack · " + (workspace.slack ? "Configured" : "Off"),workspace.slack ? "live" : ""),
        badge("Email · " + (workspace.email ? "Configured" : "Off"),workspace.email ? "live" : "")),
      hint("Server integrations send release events. Configure credentials on your server.")));
    const header = row(badge("v" + current.version,"live"), user.release ?
      button({flag:"+ Parameter",update:"+ Update policy",message:"+ Announcement"}[type],() => editEntry(), "primary") : hint("Release permission required to publish."),
      button("Refresh", loadDelivery));
    elements.push(card(title,header,hint(instruction),...(subset.length ? subset.map(item => {
      const actions = row();
      if (user.release) actions.append(button("Edit", () => editEntry(item)), button("Remove",run(async () => {
        if (await confirm("Remove " + item.key + "?", "This takes effect on the next app refresh.", "Remove",true))
          await publish(current.version,current.entries.filter(e => e.key !== item.key));
      }),"danger"));
      const detail = item.kind === "update" ? row(badge("Required below " + item.minimum,"plan"),badge("Latest " + item.latest,"live"),label(item.url)) : null;
      return make("div",{className:"setting-entry"}, row(strong(item.key),badge(item.platform),badge(item.percent + "%","rollout"),badge(item.kind)),
        make("p",{textContent:item.value}), detail, actions);
    }) : [make("div",{className:"none"},strong("Nothing here yet"),hint("What you add here reaches your app the next time it asks for its settings."))])) );
    if (type === "update" && subset.length) {
      const p = choose(subset.map(e => [e.platform,e.platform]),subset[0].platform), build = numeric(1,0,2147483647), outcome = hint("");
      const check = () => {
        const item = subset.find(e => e.platform === p.value);
        const result = build.value < item.minimum ? "Required update" : build.value < item.latest ? "Optional update" : "Up to date";
        outcome.textContent = !build.checkValidity() ? "Enter a build number." : !item.percent ? "Delivery paused" : result + " · For the included " + item.percent + "% audience";
      };
      p.ariaLabel = "Preview platform"; build.ariaLabel = "Installed build"; p.onchange = build.oninput = check; check();
      elements.push(card("Preview eligibility",row(p,line("Installed build",build)),outcome));
    }
    const versions = history.slice(1);
    if (versions.length) elements.push(card("Configuration history",hint("Restoring a version replaces all parameters, announcements and update policies together."),
      ...versions.map(v => row(strong("v" + v.version),label(v.version ? when(v.at) + " · " + v.by : "Initial configuration"),
        label(v.entries.length + " entries"),button("Inspect",() => inspect(v,current))))));
    $(view).replaceChildren(...elements);
  }
  function inspect(version,current) {
    const details = make("pre",{className:"json-view",textContent:JSON.stringify(version.entries,null,2)});
    const allowed = state().user.release;
    openDialog("Configuration v" + version.version,allowed ? "Restore all" : "Done",async () => {
      if (!allowed) return;
      if (!await confirm("Restore all settings?", "This replaces all current app settings, including any required update policy.", "Restore",true))
        throw Error("No settings changed.");
      await publish(current.version,version.entries);
    },details);
  }
  async function loadDelivery() {
    const request = ++deliveryRequest, {view} = state();
    try {
      const result = await ask("GET","delivery");
      if (request !== deliveryRequest || state().view !== view) return;
      history = result.versions; deliveryView();
    } catch (e) {
      if (request === deliveryRequest) $(view).replaceChildren(card("Settings unavailable",hint(e.message),button("Retry",loadDelivery)));
    }
  }
  function inboxCard() {
    const {workspace,prefs} = state();
    const events = workspace.events.filter(e => e.action !== "Saved draft");
    const mark = button("Mark all read",() => {
      prefs.read = workspace.events[0]?.at ?? 0; remember(); preferences(); deliveryView();
    });
    return card("Team inbox",mark,...(events.length ? events.slice(0,8).map(e => {
      const el = eventRow(e); el.classList.toggle("unread",e.at > prefs.read); return el;
    }) : [hint("No release or team notifications yet.")]));
  }
  function preferences() {
    const {prefs,workspace} = state();
    $("frequency").value = prefs.frequency;
    $("compact").checked = prefs.compact; $("alerts").checked = prefs.alerts;
    $("results").classList.toggle("compact",prefs.compact);
    const unread = workspace.events.filter(e => e.at > prefs.read && e.action !== "Saved draft").length;
    $("inbox").hidden = !prefs.alerts;
    $("inbox").textContent = "Inbox" + (unread ? " · " + unread : "");
    $("inbox").classList.toggle("unread",!!unread);
    if (window.parent !== window) window.parent.postMessage({ weft: "unread", count: prefs.alerts ? unread : 0 }, location.origin);
  }
  $("inbox").onclick = () => {
    document.querySelector('[data-view="messages"]').click();
    if (state().id) location.hash = "#/";
  };
  for (const key of ["frequency","compact","alerts"]) $(key).onchange = () => {
    state().prefs[key] = key === "frequency" ? Number($(key).value) : $(key).checked;
    remember(); preferences();
  };
  $("clear-recent").onclick = () => { state().prefs.recent = []; remember(); $("clear-recent").textContent = "Cleared"; };
  async function prepareExperiment(screen) {
    const snapshot = await ask("GET","screens" + at(screen.id));
    if (!snapshot.draft || snapshot.rollout || snapshot.plan) throw Error("This draft is no longer eligible. Refresh the library.");
    if (!snapshot.goals.length) throw Error("Configure at least one server goal before launching a test.");
    const metric = choose(snapshot.goals.map(g => [g,g.replaceAll("_"," ")]),snapshot.goals[0]);
    const share = numeric(50,1,99), summary = hint("");
    const split = make("progress",{max:100,value:50,ariaLabel:"Candidate audience"});
    share.oninput = () => {
      split.value = Number(share.value);
      summary.textContent = share.checkValidity() ? (100 - Number(share.value)) + "% control · " + share.value + "% draft" : "Use an integer between 1 and 99.";
    };
    share.oninput();
    const presets = row(...[10,25,50,75].map(n => button(n + "%",() => { share.value = n; share.oninput(); })));
    openDialog("Test " + screen.id, "Review launch", async () => {
      if (!await confirm("Launch this test?",summary.textContent + ". Goal: " + metric.value + ". Traffic stays fixed until you end the test.", "Start test"))
        throw Error("The test has not started.");
      await ask("POST","screens" + at(screen.id) + "/release",{
        goal:metric.value, percent:Number(share.value), draft:snapshot.draft.version, version:snapshot.version
      });
      location.hash = "#" + at(screen.id);
    },hint("Live revision " + snapshot.published + " vs. draft by " + snapshot.draft.by + " saved " + when(snapshot.draft.at)),
      line("Conversion goal",metric),line("Candidate audience (%)",share),presets,split,summary,
      hint("Use the editor to compare versions before launch. The server checks for changes before publishing."));
  }
  function experiments() {
    const {inventory,user} = state(), tests = inventory.filter(s => s.rollout?.test);
    const eligible = inventory.filter(s => s.published != null && !s.plan && !s.rollout);
    const ready = eligible.filter(s => s.draft);
    const cards = tests.map(s => {
      const t = s.rollout.test, a = t.oldReached/t.oldPeople, b = t.reached/t.people;
      const lift = a && Number.isFinite(b) ? percent((b/a - 1)*100) : "—";
      const comparison = make("div",{className:"test-bars"}, ...[["Control",t.oldReached,t.oldPeople],["Candidate",t.reached,t.people]].map(([title,hits,total]) =>
        make("div",{className:"breakdown"},row(strong(title),label(count(hits) + " / " + count(total))),
          make("progress",{max:100,value:total ? hits/total*100 : 0,ariaLabel:title + " conversion"}))));
      return card(s.id, row(badge("Running","live"),badge(t.goal,"rollout"),badge(percent(s.rollout.percent) + " candidate")),
        stats(stat("Control",ratio(t.oldReached,t.oldPeople),count(t.oldPeople) + " people"),
          stat("Candidate",ratio(t.reached,t.people),count(t.people) + " people"),
          stat("Relative lift",lift,"vs. control"),stat("Problems",count(s.rollout.failing),"Candidate users")),
        comparison,...results(t),link(s.id,user.release ? "Review, roll out or stop →" : "Review results →"));
    });
    const prompt = card("Start an experiment",hint("Choose a published screen, prepare a draft, then select a conversion goal and fixed traffic split in the editor."),
      row(...(ready.length ? ready : eligible).map(s => link(s.id,s.id + (s.draft ? " · Draft ready" : "")))));
    if (user.release) for (const screen of ready) prompt.append(row(button("Set up test · " + screen.id,run(() => prepareExperiment(screen)),"primary")));
    $("experiments").replaceChildren(...cards,...(!tests.length ? [hint("No active experiments.")] : []),prompt);
  }
  function navigate() {
    const {view} = state();
    $("telemetry").hidden = !["analytics","quality"].includes(view);
    if (deliveryViews.includes(view)) loadDelivery();
    if (view === "experiments") experiments();
    if (!paused || !data) refresh();
    else if (active()) render();
  }
  // The page can come before the answer that says what this person may do.
  const permissions = () => { if (history.length && deliveryViews.includes(state().view)) deliveryView(); };
  return { navigate, preferences, experiments, watchChanges, permissions };
}

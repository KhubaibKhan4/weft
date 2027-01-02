"use strict";
// All edits travel through the builder's existing history and draft channel.
function weftStudio({make,source,flush,status,forget,update,past,position,travel,selected,select}) {
  const $ = id=>document.getElementById(id);
  const device = $("device"), stage = $("stage"), host = document.documentElement;
  const platform = ()=>({phone:"ios",android:"android",tablet:"android",desktop:"desktop"})[device.dataset.device];
  const control = (label,fn,cls="")=>make("button",{type:"button",textContent:label,onclick:fn,className:cls});
  const choose = (pairs,value)=>{
    const list = make("select",{},...pairs.map(x=>Array.isArray(x)?new Option(x[1],x[0]):new Option(x,x)));
    if (value !== undefined) list.value=value;
    return list;
  };
  const field = (name,input)=>make("label",{},make("span",{},name),input);
  const input = (value="",placeholder="")=>make("input",{value,placeholder});
  const row = (...items)=>make("div",{className:"studio-row"},...items);
  const modal = make("dialog",{className:"studio-modal"});
  document.body.append(modal);
  let frame, ready=false, timer, scale=1;
  function send() {
    if (frame && ready) frame.contentWindow.postMessage({weft:"replace",text:source.value},location.origin);
  }
  function overview() {
    const box=make("div",{className:"studio-overview"});
    function draw() {
      if (!box.isConnected) return;
      const doc=JSON.parse(source.value);
      const children=doc.root.children??[];
      const heading=make("strong",{},doc.root.type);
      const tree=make("div",{className:"studio-tree"});
      children.slice(0,12).forEach((n,i)=>{
        const title=String(n.props?.text??n.props?.title??n.id??n.type);
        tree.append(control(title,()=>select("root/"+i)));
      });
      const count=k=>Object.keys(doc[k]??{}).length;
      const stat=(name,n)=>make("div",{},make("strong",{},String(n)),make("span",{},name));
      const stats=row(stat("Variables",count("state")),stat("Requests",count("sources")),stat("On load",count("onLoad")));
      box.replaceChildren(make("small",{},"SCREEN"),heading,stats,control("Edit root layout",()=>select("root")),
        make("small",{},"QUICK ACTIONS"),control("Bind a data field",()=>open("Bind")),
        control("Build an interaction",()=>open("Logic")),make("small",{},"TOP LAYERS"),tree);
    }
    box.draw=()=>{try {draw();} catch {box.textContent="Fix the JSON to inspect this screen.";}};
    queueMicrotask(box.draw);
    return box;
  }
  function sync() { document.querySelector(".studio-overview")?.draw(); if (frame) { clearTimeout(timer); timer=setTimeout(send,100); } }
  function stopCompare() {
    stage.querySelectorAll(".platform-label").forEach(el=>el.remove());
    frame?.remove(); frame=null; ready=false;
    host.removeAttribute("data-dual"); compare.setAttribute("aria-pressed","false");
  }
  const compare = control("Compare",()=>{
    if (frame) return stopCompare();
    document.querySelector("button[data-device=phone]").click();
    frame=make("iframe",{title:"Android comparison",src:"index.html?embed=1&compare=1&android=1"});
    stage.append(frame,make("span",{className:"platform-label ios-label"},"iOS"),make("span",{className:"platform-label android-label"},"Android"));
    host.setAttribute("data-dual",""); compare.setAttribute("aria-pressed","true");
    zoom(1);
  });
  addEventListener("message",e=>{
    if (!frame || e.origin!==location.origin || e.source!==frame.contentWindow || e.data?.weft!=="ready") return;
    ready=true;
    frame.contentWindow.postMessage({weft:"open",edit:false,text:source.value,platform:"android",dark:device.classList.contains("dark")},location.origin);
  });
  new MutationObserver(()=>{if (ready) frame.contentWindow.postMessage({weft:"dark",on:device.classList.contains("dark")},location.origin);})
    .observe(device,{attributes:true,attributeFilter:["class"]});
  if (host.hasAttribute("data-compare") && location.search.includes("android=1")) device.dataset.device="android";
  const home=control("100%",()=>zoom(1));
  function zoom(next) {
    scale=Math.max(.5,Math.min(1.5,next)); home.textContent=Math.round(scale*100)+"%";
    device.style.transform="scale("+scale+")";
    if (frame) frame.style.transform=device.style.transform;
  }
  const zoomBar = row(control("−",()=>zoom(scale-.1)),home,control("+",()=>zoom(scale+.1)));
  zoomBar.id="studio-zoom"; zoomBar.children[0].ariaLabel="Zoom out"; zoomBar.children[2].ariaLabel="Zoom in";
  stage.append(zoomBar);
  const rotate=control("Rotate",()=>{
    const landscape=host.toggleAttribute("data-landscape");
    rotate.setAttribute("aria-pressed",landscape);
    zoom(1);
  });
  const fold=control("Foldable",()=>{
    if (frame) stopCompare();
    const next=!host.hasAttribute("data-fold");
    document.querySelector('button[data-device="tablet"]').click();
    host.toggleAttribute("data-fold",next);
    fold.setAttribute("aria-pressed",next);
  });
  document.querySelector(".right .bar").append(rotate,fold,compare);
  const rail=make("div",{id:"studio-rail"});
  document.querySelector(".left .bar").after(rail);
  const names=["Design","Data","Logic","History","Variants"];
  const buttons=names.map(name=>control(name,()=>name==="Design"?toggleCode(false):open(name)));
  const code=control("JSON",()=>toggleCode(!host.hasAttribute("data-code")));
  function toggleCode(on) {
    host.toggleAttribute("data-code",on);
    code.setAttribute("aria-pressed",on);
    buttons[0].setAttribute("aria-pressed",!on);
    if (on) source.focus();
  }
  rail.append(...buttons,code);
  toggleCode(false);
  const commands=control("⌘ K",()=>open("Commands"));
  commands.title="Command palette (Ctrl or Command + K)";
  rail.append(commands);
  addEventListener("keydown",e=>{
    if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase()==="k" && !modal.open && !$("parts").hidden) {
      e.preventDefault(); open("Commands");
    }
  });
  function open(tab) {
    flush();
    const before=source.value;
    let doc;
    try { doc=JSON.parse(before); if (!doc.root) throw Error(); }
    catch { status("Fix the screen JSON first."); return; }
    const nodes=[];
    function walk(n,path) {
      nodes.push({n,path});
      n.children?.forEach((c,i)=>walk(c,path+"/"+i));
      for (const [k,v] of Object.entries(n.slots??{})) walk(v,path+"/@"+k);
    }
    walk(doc.root,"root");
    const targets=nodes.map(({n,path})=>[path,(n.props?.text || n.props?.label || n.id || n.type)+" · "+path]);
    const target=choose(targets,selected() || "root");
    const current=()=>nodes.find(x=>x.path===target.value)?.n;
    const alert=make("p",{role:"alert"}), content=make("div",{className:"studio-content"});
    const close=()=>modal.close();
    const done=control("Apply changes",()=>{},"primary");
    const hint=s=>make("p",{className:"studio-hint"},s);
    function apply(fn) {
      done.onclick=()=>{
        try {
          if (source.readOnly || source.value!==before) throw Error("The draft changed. Reopen this panel.");
          const next=structuredClone(doc);
          fn(next);
          forget(); update(JSON.stringify(next,null,2)); close();
        } catch(e) { alert.textContent=e.message; }
      };
    }
    function nodeAt(next,path) {
      return path.split("/").slice(1).reduce((n,step)=>step.startsWith("@")?n.slots[step.slice(1)]:n.children[Number(step)],next.root);
    }
    const keyOf=key=>{
      if (!/^[a-zA-Z][a-zA-Z0-9_]*$/.test(key) || key in Object.prototype) throw Error("Enter a simple name beginning with a letter.");
      return key;
    };
    modal.replaceChildren(row(make("h2",{},tab),control("Close",close)),content,alert,done);
    if (tab==="History" || tab==="Commands") {
      done.hidden=true;
      if (tab==="History") {
        content.append(hint("Session changes. Select a revision to restore it. Use Redo to move forward."));
        past.forEach((text,i)=>{
          const b=control("Revision "+(i+1)+" · "+text.length+" characters"+(i===position()?" · Current":""),()=>{travel(i-position());close();});
          b.disabled=i===position() || source.readOnly;
          content.append(b);
        });
      } else {
        const search=input("","Find a tool, screen layer or component");
        const list=make("div",{className:"studio-content"});
        const actions=[
          ...["Data","Logic","Layout","History","Variants"].map(v=>[v,()=>open(v)]),
          ["Compare iOS and Android",()=>compare.click()],["Show JSON",()=>toggleCode(true)],
          ...targets.map(([path,label])=>["Layer · "+label,()=>select(path)]),
          ...Array.from(document.querySelectorAll("#part-list [data-part]"),b=>["Add · "+b.textContent,()=>b.click()])
        ];
        search.oninput=()=>list.replaceChildren(...actions.filter(([name])=>name.toLowerCase().includes(search.value.toLowerCase())).slice(0,32)
          .map(([name,fn])=>control(name,()=>{close();fn();})));
        search.onkeydown=e=>{ if (e.key==="Enter") list.firstChild?.click(); };
        search.oninput();content.append(search,list);
      }
    }
    if (tab==="Data" || tab==="Bind") {
      const action=choose(["State","Computed","Bind property","Request","Live feed","Collection","Field checks"],tab==="Bind"?"Bind property":"State");
      const body=make("div",{className:"studio-content"});
      const entries=()=>[...Object.keys(doc.state??{}),...Object.keys(doc.computed??{}),...Object.keys(doc.sources??{})];
      content.append(field("Operation",action),body);
      action.onchange=()=>{
        body.replaceChildren();
        const key=input("","e.g. cartTotal");
        if (action.value==="Live feed") {
          const feeds=doc.meta?.feeds??{};
          const pick=choose([["","New subscription"],...Object.keys(feeds)]);
          const channel=input("","Host channel, e.g. prices");
          const sample=make("textarea",{rows:3,value:'{"value":42}'});
          const remove=make("input",{type:"checkbox"});
          pick.onchange=()=>{
            key.value=pick.value; key.disabled=!!pick.value; remove.checked=false;
            channel.value=feeds[pick.value]??"";
            sample.value=JSON.stringify(doc.state?.[pick.value]??{},null,2);
          };
          body.append(field("Subscriptions",pick),field("Destination state",key),field("Channel",channel),
            field("Initial sample JSON",sample),field("Stop subscription and retain state",remove),
            hint("Register this channel with StudioTransport in the app. SSE and WebSocket credentials stay in the host. Bind a layer to the destination field."));
          apply(next=>{
            const name=keyOf(key.value);
            const streams=(next.meta??={}).feeds??={};
            if (remove.checked && pick.value) {delete streams[name];return;}
            if (!pick.value && (entries().includes(name) || Object.keys(streams).length>=16)) throw Error("Use a new name. Up to 16 feeds per screen.");
            if (name.length>64 || channel.value.length>64) throw Error("Names must fit within 64 characters.");
            streams[name]=keyOf(channel.value);
            (next.state??={})[name]=JSON.parse(sample.value);
          });
          return;
        }
        if (action.value==="Field checks") {
          const rule=choose(["required","email","url","number"]);
          const message=input("","Enter a valid value");
          body.append(field("Input layer",target),field("Rule",rule),field("Message",message),
            hint("Choose a field with a state binding. Run validation before navigating or submitting."));
          apply(next=>{
            const n=nodeAt(next,target.value);
            if (!n.props?.bind) throw Error("Choose a bound input.");
            const rules=n.props.rules??=[];
            n.props.rules=[...rules.filter(r=>r.rule!==rule.value),{rule:rule.value,...(message.value?{message:message.value}:{})}];
          });
          return;
        }
        if (action.value==="Collection") {
          const rows=make("textarea",{rows:6,value:'[{"id":"1","name":"Canvas tote","price":48}]'});
          const label=input("name"),detail=input("price");
          const existing=choose([["","New local collection"],...Object.keys(doc.state??{}).filter(k=>Array.isArray(doc.state[k]))]);
          const show=make("input",{type:"checkbox",checked:true});
          existing.onchange=()=>{
            key.value=existing.value;key.disabled=!!key.value;show.checked=!key.value;
            rows.value=JSON.stringify(doc.state?.[key.value]??[],null,2);
          };
          body.append(field("Collection",existing),field("State name",key),field("Records · JSON array",rows),
            row(field("Title field",label),field("Detail field",detail)),field("Insert a repeating list",show));
          apply(next=>{
            const name=keyOf(key.value), data=JSON.parse(rows.value);
            if (!existing.value && entries().includes(name)) throw Error("Choose a new name.");
            if (!Array.isArray(data) || !data.every(r=>r && typeof r==="object" && !Array.isArray(r))) throw Error("Use an array of records.");
            (next.state??={})[name]=data;
            if (!show.checked) return;
            if (!["column","lazyColumn"].includes(next.root.type)) throw Error("Start with a column or turn off list insertion.");
            const a=keyOf(label.value), b=keyOf(detail.value);
            if (!data.every(r=>Object.hasOwn(r,a)&&Object.hasOwn(r,b))) throw Error("Each record needs both fields.");
            (next.root.children??=[]).push({type:"listItem",repeat:{items:name,as:"record"},
              props:{title:"{{record."+a+"}}",subtitle:"{{record."+b+"}}"}});
          });
          return;
        }
        if (action.value==="Bind property") {
          const prop=input("text"), path=input("","products[0].title");
          const chips=row(...[...new Set(entries())].map(k=>control(k,()=>{path.value=k;})));
          body.append(field("Layer",target),field("Property",prop),chips,field("State or response path",path));
          apply(next=>{
            if (!/^[A-Za-z]\w*(?:\.\w+|\[\d+\])*$/.test(path.value)) throw Error("Use a path such as profile.name");
            const n=nodeAt(next,target.value);
            (n.props??={})[keyOf(prop.value)]="{{"+path.value+"}}";
          });
          return;
        }
        const section={State:"state",Computed:"computed",Request:"sources"}[action.value];
        const existing=choose([["","Create new"],...Object.keys(doc[section]??{})]);
        body.append(field("Existing entries",existing),field("Name",key));
        const value=make("textarea",{rows:4}), persist=make("input",{type:"checkbox"});
        const endpoint=input("","/products"), cache=input("0"), refresh=input("0");
        if (section==="sources") {
          body.append(field("GET address",endpoint),row(field("Cache seconds",cache),field("Refresh seconds",refresh)),
            field("Mock response · optional JSON for relative paths",value),
            hint("Only use fictional data. Mocks ship with the document and run in the preview."),
            hint("For writes, credentials, test responses and mappings use Flows → Add data block. Only cache public data."));
        } else {
          body.append(field(section==="state"?"Initial value · JSON":"Expression",value));
          if (section==="state") body.append(field("Persist on this device",persist));
        }
        existing.onchange=()=>{
          key.value=existing.value;key.disabled=!!key.value;
          const old=doc[section]?.[key.value];
          value.value=section==="state"?JSON.stringify(old??""):old??"";
          if (section==="sources") value.value=JSON.stringify(doc.meta?.replies?.["GET "+old?.url]??null,null,2).replace(/^null$/,"");
          endpoint.value=old?.url??""; cache.value=(old?.cacheMs??0)/1000; refresh.value=(old?.refreshMs??0)/1000;
          persist.checked=doc.persist?.includes(key.value)??false;
        };
        existing.onchange();
        apply(next=>{
          const name=keyOf(key.value);
          if (!existing.value && entries().includes(name)) throw Error("Choose an unused name.");
          const map=next[section]??={};
          if (section==="sources") {
            if (map[name]?.method && map[name].method!=="GET") throw Error("Edit writes in Flows.");
            if (!/^(?:\/(?!\/)|https:\/\/[^/])/.test(endpoint.value) || /[\\\s@#]/.test(endpoint.value)) throw Error("Use an HTTPS address or a relative path.");
            const spec=map[name]??={};
            const replies=(next.meta??={}).replies??={};
            if (value.value.trim()) {
              if (!endpoint.value.startsWith("/")) throw Error("Mocks use relative URLs.");
              replies["GET "+endpoint.value]=JSON.parse(value.value);
            } else if (spec.url===endpoint.value) delete replies["GET "+endpoint.value];
            spec.url=endpoint.value;
            for (const [k,v] of [["cacheMs",cache],["refreshMs",refresh]]) {
              if (!/^\d+$/.test(v.value) || Number(v.value)>86400 || (k==="refreshMs" && +v.value>0 && +v.value<10)) throw Error("Use whole seconds up to 86400. Refresh starts at 10 seconds. Zero disables.");
              if (+v.value) spec[k]=+v.value*1000; else delete spec[k];
            }
          } else if (section==="state") {
            map[name]=JSON.parse(value.value);
            next.persist=(next.persist??[]).filter(k=>k!==name);
            if (persist.checked) next.persist.push(name);
          } else {
            if (!value.value.trim()) throw Error("Enter an expression.");
            map[name]=value.value;
          }
        });
      };
      action.onchange();
    }
    if (tab==="Logic") {
      const triggers=[["open","Screen opens"],...targets.filter(([p])=>["button","iconButton","fab"].includes(nodeAt(doc,p).type))];
      const trigger=choose(triggers), steps=make("div",{className:"studio-content"});
      const old=make("p",{className:"studio-hint"});
      trigger.onchange=()=>{
        const actions=trigger.value==="open"?doc.onLoad:nodeAt(doc,trigger.value).on?.click;
        old.textContent="Append after "+(actions?.length??0)+" existing actions. Conditions use screen expressions.";
      };
      trigger.onchange();
      const readers=Object.entries(doc.sources??{}).filter(([,s])=>(s.method??"GET")==="GET").map(([k])=>k);
      const workflowName=input("","Optional saved sequence name");
      const workflows=doc.meta?.studioSequences??{};
      const preset=choose([["","New sequence"],...Object.keys(workflows)]);
      preset.onchange=()=>{steps.hidden=!!preset.value; addButton.hidden=!!preset.value; workflowName.disabled=!!preset.value;};
      const add=()=>{
        const type=choose(["Set variable","Navigate","Delay","Load request","Parallel reads","For each","Toast","Load next page"]);
        const a=input(),b=input(),condition=input("","Optional condition, e.g. ready == true");
        const help=hint("");
        const part=make("div",{className:"logic-step"});
        const move=d=>{
          if (d===-1 && part.previousSibling) steps.insertBefore(part,part.previousSibling);
          if (d===1 && part.nextSibling) steps.insertBefore(part.nextSibling,part);
        };
        part.append(row(type,control("↑",()=>move(-1)),control("↓",()=>move(1)),control("Remove",()=>part.remove())),help,a,b,condition);
        type.onchange=()=>{
          const tips=[
            ["Existing state name","JSON value or expression in double braces"],
            ["Screen ID"],["Milliseconds (0 to 600000)"],["Source name"],["Comma-separated source names"],
            ["Array state name","Message, e.g. Added {{item.name}}"],["Message"],["/items?cursor={{next}}","Destination variable"]
          ][type.selectedIndex];
          a.placeholder=tips[0];b.placeholder=tips[1]??"";b.hidden=tips.length===1;
          a.value=b.value=""; help.textContent=[3,4].includes(type.selectedIndex)?"Available reads · "+(readers.join(", ")||"Add a GET request under Data"):"";
        };
        type.onchange();
        part.action=()=>{
          const key=a.value.trim();
          if (!key) throw Error("Complete each action before applying.");
          function load(name) {
            if (!readers.includes(name)) throw Error("Choose a GET source on this screen.");
            return {do:"load",args:{source:name}};
          }
          let action;
          switch (type.selectedIndex) {
            case 0:
              if (!Object.hasOwn(doc.state??{},key)) throw Error("Create this variable under Data first.");
              action={do:"set",args:{path:keyOf(key),value:b.value.startsWith("{{")?b.value:JSON.parse(b.value)}}; break;
            case 1: action={do:"navigate",args:{route:key}}; break;
            case 2:
              if (!/^\d+$/.test(key) || +key>600000) throw Error("Invalid delay.");
              action={do:"delay",args:{ms:+key}}; break;
            case 3: action=load(key); break;
            case 4: action={do:"parallel",args:{actions:[...new Set(key.split(",").map(v=>v.trim()))].map(load)}}; break;
            case 5:
              if (!b.value) throw Error("Enter a message for each item.");
              action={do:"forEach",args:{items:"{{"+keyOf(key)+"}}",do:[{do:"toast",args:{text:b.value}}]}}; break;
            case 6: action={do:"toast",args:{text:key}}; break;
            case 7:
              if (!key.startsWith("/") || key.startsWith("//") || /[\\\s#]/.test(key)) throw Error("Use a relative URL with {{next}} or {{page}}.");
              action={do:"loadPage",args:{url:key,into:keyOf(b.value.trim())}}; break;
          }
          if (condition.value.trim()) action.if=condition.value.trim();
          return action;
        };
        steps.append(part);
      };
      add();
      const addButton=control("+ Add action",add);
      content.append(field("When",trigger),old,field("Reuse on this screen",preset),steps,addButton,
        field("Save for reuse",workflowName));
      apply(next=>{
        const list=trigger.value==="open"?(next.onLoad??=[]):((nodeAt(next,trigger.value).on??={}).click??=[]);
        if (preset.value) {list.push(...structuredClone(workflows[preset.value]));return;}
        if (!steps.children.length) throw Error("Add an action.");
        const sequence=Array.from(steps.children,s=>s.action());
        list.push(...sequence);
        if (workflowName.value.trim()) {
          const name=keyOf(workflowName.value.trim());
          if (Object.hasOwn(workflows,name)) throw Error("Use a new sequence name.");
          ((next.meta??={}).studioSequences??={})[name]=sequence;
        }
      });
    }
    if (tab==="Variants") {
      const state=choose(["default","loading","empty","disabled","error"]);
      const name=input("viewState");
      const initial=choose(["default","loading","empty","disabled","error"]);
      const matches=make("input",{type:"checkbox"});
      content.append(field("Layer",target),field("Variant variable",name),field("Show this layer for",state),
        field("Initial screen variant",initial),field("Clear the visibility rule",matches),
        hint("Assign the same variable to different layers. Use Logic → Set variable to switch variants. Applying replaces the layer visibility rule."));
      apply(next=>{
        const n=nodeAt(next,target.value);
        if(n===next.root) throw Error("Choose a child layer.");
        if (matches.checked) {delete n.if;return;}
        const key=keyOf(name.value);
        if (Object.hasOwn(next.sources??{},key) || Object.hasOwn(next.computed??{},key) ||
          (Object.hasOwn(next.state??{},key) && typeof next.state[key]!=="string")) throw Error("Choose an unused name or a string variable.");
        (next.state??={})[key]=initial.value;
        n.if=key+" == '"+state.value+"'";
      });
    }
    if (tab==="Layout") {
      const scope=choose(["All sizes","compact","medium","expanded","ios","android","desktop","web"]);
      const property=choose(["padding","radius","height","width","spacing","fillWidth","color","style"]);
      const value=input("","e.g. 16");
      const checks=targets.map(([path,name])=>{
        const box=make("input",{type:"checkbox",value:path,checked:path===target.value});
        content.append(field(name,box));
        return box;
      });
      content.prepend(field("Override",scope),row(field("Property",property),field("Value",value)),hint("Select one or more layers. Leave the value blank to remove the override."));
      apply(next=>{
        if (!checks.some(c=>c.checked)) throw Error("Select a layer.");
        const prop=property.value;
        let v=value.value.trim();
        if (v && prop==="fillWidth") {
          if (!["true","false"].includes(v)) throw Error("Enter true or false.");
          v=v==="true";
        } else if (v && !["style","color"].includes(prop)) {
          if (!/^\d+$/.test(v) || +v>4096) throw Error("Use a size between 0 and 4096.");
          v=+v;
        }
        for (const c of checks.filter(c=>c.checked)) {
          const n=nodeAt(next,c.value);
          const dest=scope.selectedIndex===0?n:((n.adaptive??={})[scope.value]??={});
          const group=dest[["spacing","style","color"].includes(prop)?"props":"modifier"]??={};
          if (v==="") delete group[prop]; else group[prop]=v;
        }
      });
    }
    modal.showModal();
  }
  rail.insertBefore(control("Layout",()=>open("Layout")),buttons[1]);
  return {platform,sync,overview,unscale:v=>v/scale,device:()=>{if (frame) stopCompare();host.removeAttribute("data-fold");fold.setAttribute("aria-pressed","false");zoom(1);}};
}

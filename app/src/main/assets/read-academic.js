// 只在教务系统同源页面读取指定查询的字段。仅点击指定的查询菜单与查询按钮。
function readAcademic(cfg) {
  const origin = "https://jwxt.sztu.edu.cn";
  if (location.origin !== origin) return {step:"wait",reason:"origin"};
  const grade = cfg.kind === "grades";
  const path = grade ? ["学籍成绩", "我的成绩", "课程成绩查询"] : ["考试报名", "我的考试", "考试安排查询"];
  const txt = n => (n && (n.innerText || n.textContent) || "").replace(/\s+/g, " ").trim();
  const norm = s => s.replace(/[\s：:]/g, "");
  const label = n => norm(n.tagName === "INPUT" ? n.value : txt(n));
  const termId = raw => (raw.match(/20\d\d-20\d\d-[123]/) || [""])[0];
  const docs = [];
  let signIn = false;
  // 教务有时以 HTTP 200 返回 text/plain JSON，中文字段还可能按 GBK 解码。
  function needsLogin(doc) {
    if (doc.querySelector('input[type=password],form[action*="LoginToXk"]')) return true;
    const head = (doc.body?.innerText || doc.body?.textContent || "").trim().slice(0,1024);
    if (head.startsWith("{")) {
      try {
        const response = JSON.parse(head);
        return Number(response.flag1) === 2 && /请先登[录陆]|璇峰厛鐧诲綍|重新登录|登录超时|未登录/.test(response.msgContent);
      } catch (_) { /* 其它登录提示走文本识别 */ }
    }
    return /请先登录|请先登陆|登录已过期|登录超时|会话已过期|会话超时|请重新登[录陆]|未登[录陆]|请再次登[录陆]/.test(norm(head));
  }
  function collect(w) {
    try {
      if (w.location.origin !== origin || docs.length >= 16 || docs.includes(w.document)) return;
      const doc = w.document;
      if (doc.body && needsLogin(doc)) { signIn = true; return; }
      if (doc.body && w.location.pathname.startsWith("/jsxsd/")) docs.push(doc);
      for (let i=0; i<w.frames.length && i<16; i++) collect(w.frames[i]);
    } catch (_) { /* 不读跨域 iframe */ }
  }
  collect(window);
  if (signIn) return {step:"login"};
  if (!docs.length) return {step:"wait",reason:"outside"};
  const fields = grade ? {
    code:["课程编号","课程代码"], title:["课程名称"], term:["开课学期","学年学期"],
    score:["成绩","课程成绩"], grade:["总评成绩","成绩等级"], credits:["学分"], hours:["总学时","学时"],
    points:["绩点"], mark:["成绩标识"], retakeTerm:["补重学期"], assessment:["考核方式"],
    examType:["考试性质"], property:["课程属性"], nature:["课程性质"], category:["通选课类别"]
  } : {
    title:["课程名称"], code:["课程编号","课程代码"], teacher:["授课教师","任课教师"],
    session:["考试场次","场次"], when:["考试时间","考试日期"], room:["考场","考试地点","考场名称"],
    seat:["座位号","座号"], ticket:["准考证号"], note:["备注"], campus:["校区"], examCampus:["考试校区"]
  };
  function report(doc) {
    for (const table of doc.querySelectorAll("table")) {
      const rows=Array.from(table.rows);
      for (let i=0;i<Math.min(5,rows.length);i++) {
        const headers=Array.from(rows[i].cells, c=>norm(txt(c)));
        const indexes={};
        for (const [k,aliases] of Object.entries(fields)) indexes[k]=headers.findIndex(h=>aliases.includes(h));
        if (indexes.title<0 || (grade ? indexes.score<0 || indexes.credits<0 || indexes.term<0 :
             indexes.when<0 || indexes.room<0 || indexes.session<0)) continue;
        const data=[];
        let skipped=false;
        for (const row of rows.slice(i+1)) {
          const cells=Array.from(row.cells, c=>txt(c).slice(0,256));
          if(cells.length<2 || cells[indexes.title]==="课程名称") continue;
          if(!cells[indexes.title] || cells.length<=Math.max(indexes.title,grade ? indexes.score : indexes.when)) {
            if(cells.some(Boolean)) skipped=true;
            continue;
          }
          const item={};
          for(const [k,n] of Object.entries(indexes)) item[k]=cells[n] || "";
          if (!grade) {
            const when=item.when.replace(/：/g,":");
            const date=when.match(/(20\d\d)[年.\/-](\d{1,2})[月.\/-](\d{1,2})/);
            const times=when.match(/\d{1,2}:\d\d/g) || [];
            item.date=date ? [date[1],date[2].padStart(2,"0"),date[3].padStart(2,"0")].join("-") : "";
            item.start=(times[0]||"").padStart(times.length?5:0,"0");
            item.end=(times[1]||"").padStart(times.length>1?5:0,"0");
            item.type=item.session.replace(/\d+.*$/,"").trim();
          } else {
            item.term=termId(item.term)||item.term;
          }
          data.push(item);
          if (data.length>=600) {skipped=true;break;}
        }
        return {data, skipped};
      }
    }
    return null;
  }
  function summary(text) {
    const value=k=>(text.match(new RegExp(k+"([0-9]+(?:\\.[0-9]+)?)"))||[])[1]||"";
    const rank=text.match(/专业绩点排名[／/]专业总人数(\d+)[／/](\d+)/);
    const count=value("所修门数");
    if (!count && !value("平均学分绩点") && !rank) return undefined;
    return { count:count ? Number(count) : "", totalCredits:value("所修总学分"),
      credits:value("已获得学分"),gpa:value("平均学分绩点"),average:value("平均学分绩"),
      rank:rank?.[1]||"",students:rank?.[2]||"" };
  }
  // 成绩页的筛选栏和结果表可能属于不同的同源 frame。
  // 只匹配当前查询对应的表单；课程名称、分数等单元格不参与按钮定位。
  function findQuery(doc) {
    const clean = s => norm(s || "").replace(/[\ue000-\uf8ff\u200b-\u200f\ufeff🔍🔎]/gu,"");
    const available = el=>!el.disabled && !el.closest("nav,[role=navigation],thead,tbody tr[data-index]") &&
      el.getClientRects().length && doc.defaultView.getComputedStyle(el).visibility !== "hidden";
    const actionable = "button,a,input[type=button],input[type=submit],input[type=image],[role=button],[onclick]";
    const nodes = Array.from(doc.querySelectorAll(actionable+",.btn,[class*='btn'],div,span,label,strong"));
    const candidates = nodes.filter(el=>{
      if(el.childElementCount>6 || !available(el)) return false;
      const own = Array.from(el.childNodes).filter(n=>n.nodeType===3).map(n=>n.textContent).join("");
      const vals = [el.title,el.getAttribute("aria-label"),el.getAttribute("alt"),own,
        el.tagName==="INPUT" ? el.value : txt(el)];
      return vals.some(v=>clean(v)==="查询");
    });
    // 由内向外查找。非标准按钮点承载文字的节点，事件照常冒泡到监听器。
    return candidates.find(el=>el.matches(actionable)) || candidates[candidates.length-1];
  }
  const forms=[];
  for (const doc of docs.slice().reverse()) {
    const text=norm(txt(doc.body));
    const reportData=report(doc);
    const controls=Array.from(doc.querySelectorAll("select"));
    const select=controls.find(s=>Array.from(s.options).some(o=>termId(o.text)));
    const isForm=grade ? (text.includes("开课学期") || (select && text.includes("显示方式"))) &&
      (text.includes("课程性质") || text.includes("课程名称") || text.includes("显示方式")) :
      text.includes("学年学期") && text.includes("学期类别");
    if(!reportData && !isForm) continue;
    forms.push({doc,text,reportData,select,query:!cfg.queried && !cfg.manual && !cfg.passive && findQuery(doc)});
  }
  const preferred=forms.find(f=>f.query && f.select) || forms.find(f=>f.query) || forms.find(f=>f.select) || forms[0];
  if (preferred) {
    const select=preferred.select || forms.find(f=>f.select)?.select;
    const options=Array.from(select?.options||[]);
    const terms=options.map(o=>termId(o.text)).filter(Boolean);
    const current=termId(select?.selectedOptions[0]?.text || "");
    const desired=cfg.manual ? current : cfg.term;
    const mismatch=!!select && (grade ? !desired && current && options.some(o=>txt(o).includes("全部学期")) :
      false) || !!(desired && select && current!==desired);
    if (!mismatch) for(const {doc,text,reportData} of forms) {
      if(!reportData) continue;
      const {data,skipped}=reportData;
      const stats=grade ? summary(text) || (preferred.doc!==doc && summary(preferred.text) || undefined) : undefined;
      const count=Number((text.match(/共(\d+)(?:条|门|项)/)||[])[1])||0;
      // 成绩页刚打开就有一张写着「暂无数据」的空表。只有真正发起过查询
      // 且等待异步回填后，才允许认定为零行。切换学期也不可沿用旧学期数据。
      if (!cfg.manual && !cfg.queried && (!data.length || cfg.selected)) continue;
      if (!data.length && !cfg.manual && !cfg.acceptEmpty) continue;
      if (!data.length && (skipped || count>0 || Number(stats?.count)>0)) return {step:"wait",reason:"results"};
      const inferredTerm=current || termId((text.match(/(?:学年学期|开课学期)(20\d\d-20\d\d-[123])/)||[])[1]||"");
      if(!grade && !inferredTerm && desired && !cfg.manual && !cfg.queried) continue;
      const activeTerm=inferredTerm || (!grade ? desired : "") || "";
      if (!grade) for (const e of data) e.term=activeTerm;
      const termsOut=[...new Set([activeTerm,...terms,...data.map(r=>r.term)].filter(Boolean))].sort().reverse();
      const next=[...doc.querySelectorAll("a,button")].some(n=>label(n)==="下一页" && !n.disabled &&
         !/disabled/.test(n.className+" "+n.parentElement?.className) && (n.href||n.onclick));
      return {step:"done", payload:{[cfg.kind]:data,terms:termsOut,activeTerm,summary:stats,
        incomplete:skipped || next || count>data.length || (grade && Number(stats?.count)>data.length)}};
    }
    if(cfg.manual || cfg.passive) return {step:"wait",reason:"manual"};
    const {query}=preferred;
    if(cfg.queried) return {step:"wait",reason:"results"};
    if(mismatch) {
      const option=options.find(o=>desired ? termId(o.text)===desired : txt(o).includes("全部学期"));
      if(!option) return {step:"term"};
      select.selectedIndex=option.index;
      select.dispatchEvent(new select.ownerDocument.defaultView.Event("change",{bubbles:true}));
      return {step:"selected"};
    }
    if(query && !cfg.queried) {query.click();return {step:"queried"};}
    return {step:"wait",reason:!select ? "no_filter" : preferred.text.includes("查询") ? "form" : "no_button"};
  }
  if(cfg.manual || cfg.passive) return {step:"wait",reason:"manual"};
  // 菜单可能是异步加载或折叠的。一级、二级、目标各点击至多一次。
  const nodes = docs.map(doc=>Array.from(doc.querySelectorAll(
    "a,button,li,[role=menuitem],[onclick],span,div,p,dt,dd,h3,h4,strong,b,em,i,font,[title],[aria-label]"
  )).map(el => {
    const own = Array.from(el.childNodes).filter(c => c.nodeType===3).map(c=>c.textContent).join("");
    const labels = [norm(el.title||""),norm(el.getAttribute("aria-label")||""),norm(own)];
    if (el.childElementCount < 6) labels.push(label(el));
    return {el, level:path.findIndex(p => labels.includes(p))};
  }).filter(pair=>pair.level>=0));
  for(let level=2;level>=0;level--) {
    if(level<=cfg.level) break;
    for(const group of nodes) {
      const candidates=group.filter(pair=>pair.level===level).map(pair=>pair.el);
      const visible=candidates.filter(n=>n.getClientRects().length);
      const el=visible.find(n=>n.matches("a,button,[onclick],[role=menuitem]"))
        || visible[visible.length-1] || (level===2 && cfg.level>=1 ? candidates[0] : null);
      if(!el) continue;
      const link=el.closest("a");
      if(link && link.protocol==="https:" && link.origin!==origin) continue;
      el.click();
      return {step:"menu",level};
    }
  }
  const main = norm(txt(document.body));
  const reason = nodes.some(list=>list.length) ? "menu" :
    path.some(name=>main.includes(name)) ? "labels" :
    main.startsWith("{") ? "json" : !main ? "blank" :
    docs.length>1 ? "frames" : main.length<130 ? "notice" : "content";
  return {step:"wait",reason};
}

// 数据总览页面的浏览器端渲染。整个函数会被 toString() 内联进页面，
// 因此不能引用模块作用域里的任何东西（只依赖 document / Date / Intl）。
// 所有学校内容（课程名、作业题面、邮件）一律走 textContent，不拼 HTML。
export function renderDashboard(root, model) {
  const el = (tag, text, className) => {
    const node = document.createElement(tag);
    if (text !== null && text !== undefined) node.textContent = String(text);
    if (className) node.className = className;
    return node;
  };
  const add = (parent, ...nodes) => {
    for (const node of nodes) if (node !== null && node !== undefined) parent.append(node);
    return parent;
  };
  const time = (epoch) => (epoch === null || epoch === undefined ? "尚无记录"
    : new Date(epoch * 1000).toLocaleString("zh-CN", { timeZone: "Asia/Shanghai", hour12: false }));
  const scopeLabels = { schedule: "课表", exams: "考试", assignments: "作业", grades: "成绩", mail: "邮箱" };
  const scopeNames = (scopes) => (scopes ?? []).map((s) => scopeLabels[s] ?? s);
  const stateLabels = { success: "已同步", skipped: "已跳过", failed: "失败", partial: "部分完成", needs_user_action: "需在电脑处理" };
  const calendarLabels = { cached: "校历已缓存", inferred: "校历未缓存，按当前教学周推算" };
  const tag = (text, kind) => el("span", text, kind ? "tag tag-" + kind : "tag");
  const notesList = (notes) => {
    if (!notes || !notes.length) return null;
    const list = el("ul", null, "notes");
    for (const note of notes) list.append(el("li", note));
    return list;
  };
  const stateBox = (section) => {
    const box = el("p", null, "state state-" + section.state);
    box.append(el("strong", section.message ?? ""));
    if (section.state === "disabled") {
      box.append(el("span", "在 App 的「Agent 和 ChatGPT 插件」→ 允许上云的数据里勾选后，这里才会显示。"));
    } else if (section.state === "not_synced" && (section.authorizedDevices ?? []).length) {
      box.append(el("span", "已授权设备：" + section.authorizedDevices.join("、") + "。"));
    }
    return box;
  };

  const provenanceBox = (p) => {
    const box = el("div", null, "prov");
    const dl = el("dl");
    const row = (key, value) => { dl.append(el("dt", key), el("dd", value)); };
    row("来源设备", p.deviceName || "未知设备");
    row("更新时间", p.updatedAt
      ? `学校同步 ${p.updatedAt.text}（${p.updatedAt.age}）· ${p.updatedAt.source}` + (p.updatedAt.stale ? ` · 已超过 ${p.staleAfterHours} 小时` : "")
      : "尚无学校同步记录，只有快照时间");
    if (p.snapshot) {
      row("快照", `${p.snapshot.deviceName} · 生成 ${time(p.snapshot.generatedAt)} · 接收 ${time(p.snapshot.receivedAt)}`);
    }
    box.append(dl);
    if ((p.sources ?? []).length) {
      const list = el("ul", null, "src-list");
      for (const source of p.sources) {
        const item = el("li", null, source.failed ? "src src-failed" : source.stale ? "src src-stale" : "src");
        item.append(el("span", source.label));
        item.append(el("span", source.reported
          ? (stateLabels[source.status] ?? source.status ?? "未知状态") + (source.reason ? `（${source.reason}）` : "")
          : "快照未上报这个来源"));
        item.append(el("span", source.syncedAt ? `${source.syncedAt}（${source.age}）` : "尚无同步时间"));
        list.append(item);
      }
      box.append(list);
    }
    return box;
  };

  const scheduleBlock = (block, model) => {
    const box = el("div", null, "block");
    box.append(el("h3", `${block.label} · ${block.from} 至 ${block.to}`));
    const days = block.days ?? [];
    // 整段时间都没有安排时不逐日列空卡片，只给一句说明（今天在范围内时一并点出）。
    if (!days.some((day) => (day.items ?? []).length)) {
      const today = days.find((day) => day.date === model.today);
      box.append(el("p", `这段时间没有课程或实验。` + (today ? `（今天 ${today.date} 也没有）` : ""), "muted"));
      return box;
    }
    const dayList = el("ul", null, "days");
    for (const day of days) {
      const item = el("li", null, day.date === model.today ? "day day-today" : "day");
      const head = el("div", null, "day-head");
      head.append(el("span", `${day.date}（${day.weekday}）`));
      if (day.week !== undefined && day.week !== null) head.append(el("span", `第 ${day.week} 周`, "muted"));
      if (day.date === model.today) head.append(tag("今天", "today"));
      item.append(head);
      if (!(day.items ?? []).length) {
        item.append(el("div", "无安排", "muted"));
      } else {
        const eventList = el("ul", null, "day-items");
        for (const event of day.items) {
          const row = el("li");
          row.append(el("span", event.time, "time"));
          row.append(tag(event.kindLabel, event.kind === "lab" ? "lab" : "class"));
          row.append(el("span", event.title, "title"));
          const extra = [event.location, event.teacher].filter(Boolean).join(" · ");
          if (extra) row.append(el("span", extra, "muted"));
          eventList.append(row);
        }
        item.append(eventList);
      }
      dayList.append(item);
    }
    box.append(dayList);
    return box;
  };

  const examItem = (exam) => {
    const item = el("li", null, "item");
    const head = el("div", null, "item-head");
    head.append(el("span", exam.course, "item-title"));
    if (exam.type) head.append(tag(exam.type));
    if (exam.status) head.append(tag(exam.status, "status"));
    item.append(head);
    const meta = [];
    if (exam.date) meta.push(`${exam.date}（${exam.weekday}）${exam.time ?? ""}`.trim());
    if (exam.location) meta.push(exam.location);
    if (exam.daysLeft !== undefined && exam.daysLeft !== null) meta.push(exam.daysLeft === 0 ? "今天" : `还有 ${exam.daysLeft} 天`);
    if (meta.length) item.append(el("div", meta.join(" · "), "item-meta"));
    if (exam.raw && !exam.date) item.append(el("div", `学校原文：${exam.raw}`, "item-extra"));
    return item;
  };

  const assignmentItem = (work) => {
    const item = el("li", null, "item");
    const head = el("div", null, "item-head");
    head.append(tag(work.sourceLabel ?? work.source, "source"));
    head.append(el("span", work.title, "item-title"));
    head.append(tag(work.statusLabel, work.status === "submitted" ? "ok" : work.status === "overdue" ? "bad" : "warn"));
    item.append(head);
    const meta = [work.course, work.type].filter(Boolean).join(" · ");
    const due = [work.due ? `截止 ${work.due}` : null, work.remaining].filter(Boolean).join(" · ");
    item.append(el("div", [meta, due].filter(Boolean).join(" · "), "item-meta"));
    const extra = [];
    if (work.open) extra.push(`开放 ${work.open}`);
    if (work.discountFrom) extra.push(`开始折扣 ${work.discountFrom}`);
    if (work.discount) extra.push(`折扣 ${work.discount}`);
    if (work.allowLate === true) extra.push("允许补交");
    if (work.judgeStatus) extra.push(`判题 ${work.judgeStatus}`);
    if (work.score) extra.push(`成绩 ${work.score}`);
    if (work.submittedCount !== undefined && work.totalCount !== undefined) extra.push(`已交 ${work.submittedCount}/${work.totalCount}`);
    if (work.enrollment === "not_booked") extra.push("没有预约这门物理实验");
    if (work.enrollment === "unverified") extra.push("无法确认是否需要做");
    if (work.matchedBooking) extra.push(`预约：${work.matchedBooking}`);
    if (extra.length) item.append(el("div", extra.join(" · "), "item-extra"));
    const detail = [];
    if (work.content) detail.push(el("p", work.content, "content"));
    if ((work.attachments ?? []).length) {
      const files = el("ul", null, "files");
      for (const file of work.attachments) {
        files.append(el("li", file.sizeBytes ? `${file.name}（${Math.max(1, Math.round(file.sizeBytes / 1024))} KB）` : file.name));
      }
      detail.push(el("div", "老师附件：", "muted"), files);
    }
    if (typeof work.url === "string" && /^https?:\/\//i.test(work.url)) {
      const link = el("a", work.url);
      link.setAttribute("href", work.url);
      link.setAttribute("rel", "noopener noreferrer");
      link.setAttribute("target", "_blank");
      detail.push(el("div", null, "muted"), link);
    }
    if (detail.length) {
      const fold = el("details");
      fold.append(el("summary", "题面、附件与链接"));
      for (const node of detail) fold.append(node);
      item.append(fold);
    }
    return item;
  };

  const gradeItem = (grade) => {
    const item = el("li", null, "item");
    const head = el("div", null, "item-head");
    head.append(el("span", grade.course, "item-title"));
    head.append(tag(grade.score ?? "未出分", "score"));
    item.append(head);
    const meta = [];
    if (grade.credits) meta.push(`${grade.credits} 学分`);
    if (grade.year || grade.semester) meta.push([grade.year, grade.semester].filter(Boolean).join(" "));
    if (grade.teacher) meta.push(grade.teacher);
    if (meta.length) item.append(el("div", meta.join(" · "), "item-meta"));
    return item;
  };

  const mailItem = (mail) => {
    const item = el("li", null, "item");
    const head = el("div", null, "item-head");
    head.append(el("span", mail.subject || "（无主题）", "item-title"));
    if (mail.unread) head.append(tag("未读", "warn"));
    if (mail.hasAttachments) head.append(tag("有附件"));
    item.append(head);
    const meta = [mail.from, mail.received].filter(Boolean).join(" · ");
    if (meta) item.append(el("div", meta, "item-meta"));
    if (mail.preview) item.append(el("div", mail.preview, "item-extra"));
    return item;
  };

  const summaryLine = (section) => {
    const s = section.summary ?? {};
    const parts = [];
    if (section.id === "schedule") {
      parts.push(`课程 ${s.classes ?? 0} 节`, `实验 ${s.labs ?? 0} 次`);
      const coverage = section.coverage;
      if (coverage?.available) {
        parts.push(`课表覆盖 ${coverage.from} 至 ${coverage.to}`);
        parts.push(calendarLabels[coverage.academicCalendar] ?? "");
      }
    } else if (section.id === "exams") {
      parts.push(`共 ${s.total ?? 0} 场`, `今天及以后 ${s.upcoming ?? 0} 场`);
    } else if (section.id === "assignments") {
      parts.push(`共 ${s.total ?? 0} 项`, `未截止未交 ${s.pending ?? 0}`, `已截止未交 ${s.overdue ?? 0}`, `已提交 ${s.submitted ?? 0}`);
    } else if (section.id === "grades") {
      parts.push(`共 ${s.total ?? 0} 门`);
    } else if (section.id === "mail") {
      parts.push(`缓存 ${s.cached ?? 0} 封`, `未读 ${s.unread ?? 0} 封`);
    }
    const line = el("p", parts.filter(Boolean).join(" · "), "summary");
    if (section.id === "assignments" && (s.bySource ?? []).length) {
      const chips = el("div", null, "chips");
      for (const info of s.bySource) {
        const chip = el("span", null, "chip");
        chip.append(el("span", info.label));
        chip.append(el("span", `共 ${info.total} · 未截止未交 ${info.pending} · 已截止未交 ${info.overdue} · 已提交 ${info.submitted}`));
        if (!info.enabled) chip.append(tag("未启用", "bad"));
        chips.append(chip);
      }
      return add(el("div"), line, chips);
    }
    return line;
  };

  const sectionContent = (section, model) => {
    const box = el("div", null, "content");
    if (section.id === "schedule") {
      for (const block of section.blocks ?? []) box.append(scheduleBlock(block, model));
      if (!(section.blocks ?? []).length) box.append(el("p", "这段时间没有课程或实验。", "muted"));
      return box;
    }
    const items = section.items ?? [];
    if (!items.length) {
      box.append(el("p", section.id === "mail" ? "收件箱缓存里没有邮件。" : "这部分暂无数据。", "muted"));
      return box;
    }
    const list = el("ul", null, "items");
    for (const item of items) {
      list.append(section.id === "exams" ? examItem(item)
        : section.id === "assignments" ? assignmentItem(item)
        : section.id === "grades" ? gradeItem(item)
        : mailItem(item));
    }
    box.append(list);
    return box;
  };

  const sectionCard = (section, model) => {
    const card = el("section", null, "card dash-section");
    card.setAttribute("id", "dash-" + section.id);
    card.append(el("h2", section.title));
    if (section.description) card.append(el("p", section.description, "muted"));
    if (section.provenance) card.append(provenanceBox(section.provenance));
    if (section.state !== "ready") {
      card.append(stateBox(section));
      return card;
    }
    card.append(summaryLine(section));
    card.append(sectionContent(section, model));
    add(card, notesList(section.notes));
    return card;
  };

  const snapshotCard = (model) => {
    const card = el("section", null, "card dash-top");
    card.append(el("h2", "快照"));
    if (!model.snapshot) {
      card.append(stateBox({ state: "no_snapshot", message: "还没有设备上传过快照。请在 App 的「Agent 和 ChatGPT 插件」里配对本站并刷新一次。" }));
      return card;
    }
    const dl = el("dl");
    const row = (key, value) => { dl.append(el("dt", key), el("dd", value)); };
    const snap = model.snapshot;
    row("最新快照", `序号 ${snap.sequence} · 生成 ${time(snap.generatedAt)} · 上传 ${time(snap.uploadedAt)} · 接收 ${time(snap.receivedAt)}`);
    row("已上云", scopeNames(snap.scopes).join("、") || "无");
    const missing = Object.keys(scopeLabels).filter((s) => !(snap.scopes ?? []).includes(s));
    row("未上云", missing.length ? scopeNames(missing).join("、") + "（未在 App 里开启）" : "无");
    if ((snap.parts ?? []).length) {
      row("各设备快照", snap.parts.map((p) => `${p.deviceName} · 序号 ${p.sequence} · 接收 ${time(p.receivedAt)}`).join("；"));
    }
    card.append(dl);
    return card;
  };

  root.replaceChildren();
  if (!model) {
    root.append(el("p", "暂时无法读取数据，请稍后重试。", "state state-error"));
    return;
  }
  root.append(snapshotCard(model));
  for (const section of model.sections ?? []) root.append(sectionCard(section, model));
}

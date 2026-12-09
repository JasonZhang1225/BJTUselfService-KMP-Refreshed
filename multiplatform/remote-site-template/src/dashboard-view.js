// 数据总览页面的浏览器端渲染。整个函数会被 toString() 内联进页面，
// 因此不能引用模块作用域里的任何东西（只依赖 document / Date / Intl / window）。
// 所有学校内容（课程名、作业题面、邮件）一律走 textContent，不拼 HTML。
//
// 首次调用建立整页与筛选控件；之后每 30 秒的数据刷新只替换各分区的
// .dash-dynamic 内容，筛选控件、已展开的 <details> 和滚动位置由页面脚本保持。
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
  const str = (value) => (value === null || value === undefined ? "" : String(value));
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
    if (!p) return null;
    const box = el("div", null, "prov");
    const dl = el("dl");
    const row = (key, value) => { dl.append(el("dt", key), el("dd", value)); };
    row("来源设备", p.deviceName || "未知设备");
    row("更新时间", p.updatedAt
      ? `学校同步 ${p.updatedAt.text}（${p.updatedAt.age}）· ${p.updatedAt.source}` + (p.updatedAt.stale ? ` · 已超过 ${p.staleAfterHours} 小时` : "")
      : "尚无学校同步记录，只有快照时间");
    if (p.snapshot) {
      const extra = (p.parts ?? []).length > 1 ? ` · 共 ${(p.parts ?? []).length} 台设备` : "";
      row("快照", `${p.snapshot.deviceName} · 生成 ${time(p.snapshot.generatedAt)} · 接收 ${time(p.snapshot.receivedAt)}${extra}`);
    }
    box.append(dl);
    if ((p.sources ?? []).length) {
      const list = el("ul", null, "src-list");
      for (const source of p.sources) {
        const item = el("li", null, source.failed ? "src src-failed" : source.stale ? "src src-stale" : "src");
        item.append(el("span", source.label));
        item.append(el("span", source.reported
          ? (stateLabels[source.status] ?? source.status ?? "未知状态") + (source.reason ? `（${source.reason}）` : "") +
            (source.deviceName ? ` · ${source.deviceName}` : "")
          : "快照未上报这个来源"));
        item.append(el("span", source.syncedAt ? `${source.syncedAt}（${source.age}）` : "尚无同步时间"));
        list.append(item);
      }
      box.append(list);
    }
    return box;
  };

  const snapshotContent = (current) => {
    const nodes = [];
    if (!current.snapshot) {
      const hasManual = (current.manualAssignments ?? []).length > 0;
      nodes.push(stateBox({ state: "no_snapshot",
        message: hasManual ? "还没有设备上传快照；下方手动作业来自本站。" : "还没有设备上传过快照。请在 App 的「Agent 和 ChatGPT 插件」里配对本站并刷新一次。" }));
      return nodes;
    }
    const dl = el("dl");
    const row = (key, value) => { dl.append(el("dt", key), el("dd", value)); };
    const snap = current.snapshot;
    row("最新快照", `序号 ${snap.sequence} · 生成 ${time(snap.generatedAt)} · 上传 ${time(snap.uploadedAt)} · 接收 ${time(snap.receivedAt)}`);
    row("模板版本", current.templateVersion ?? "未知");
    row("已上云", scopeNames(snap.scopes).join("、") || "无");
    const missing = Object.keys(scopeLabels).filter((s) => !(snap.scopes ?? []).includes(s));
    row("未上云", missing.length ? scopeNames(missing).join("、") + "（未在 App 里开启）" : "无");
    if ((current.manualAssignments ?? []).length) row("手动作业", `${(current.manualAssignments ?? []).length} 项（本站）`);
    if ((snap.parts ?? []).length) {
      row("各设备快照", snap.parts.map((p) => `${p.deviceName} · 序号 ${p.sequence} · 接收 ${time(p.receivedAt)}`).join("；"));
    }
    nodes.push(dl);
    return nodes;
  };

  const ddlContent = (current) => {
    const nodes = [];
    const ddl = current.ddl ?? { items: [], total: 0 };
    if (ddl.error) {
      nodes.push(stateBox({ state: "error", message: ddl.error.message ?? "无法计算未来 7 天 DDL。" }));
      return nodes;
    }
    if (!current.snapshot && !(current.manualAssignments ?? []).length) {
      nodes.push(el("p", "还没有快照；配对并刷新一次后，这里会显示未来 7 天的截止。", "muted"));
      return nodes;
    }
    if (!(ddl.items ?? []).length) {
      nodes.push(el("p", "未来 7 天没有未交作业。", "muted"));
    } else {
      nodes.push(el("p", `未来 7 天还有 ${ddl.items.length} 项未交。`, "summary"));
      const list = el("ul", null, "ddl-list");
      for (const item of ddl.items) {
        const row = el("li", null, "ddl-item");
        row.setAttribute("data-ddl-id", str(item.id));
        row.append(tag(item.sourceLabel ?? item.source, item.source === "manual" ? "source" : "source"));
        row.append(el("span", item.title, "item-title"));
        const meta = [item.course, item.due ? `截止 ${item.due}` : null, item.remaining].filter(Boolean).join(" · ");
        row.append(el("span", meta, "item-meta"));
        list.append(row);
      }
      nodes.push(list);
    }
    const notes = notesList(ddl.notes ?? []);
    if (notes) nodes.push(notes);
    return nodes;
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
      parts.push(`共 ${s.total ?? 0} 项`, `未截止未交 ${s.pending ?? 0}`, `已截止未交 ${s.overdue ?? 0}`,
        `已忽略 ${s.ignored ?? 0}`, `已提交 ${s.submitted ?? 0}`);
    } else if (section.id === "grades") {
      parts.push(`共 ${s.total ?? 0} 门`);
    } else if (section.id === "mail") {
      parts.push(`缓存 ${s.cached ?? 0} 封`, `未读 ${s.unread ?? 0} 封`);
    }
    const line = el("p", parts.filter(Boolean).join(" · "), "summary");
    if (section.id === "assignments") {
      const visible = el("span", "当前显示 —", "muted");
      visible.setAttribute("id", "assign-visible-count");
      line.append(" · ", visible);
      if (section.manualSummary) {
        line.append(" · ", el("span", `手动作业 ${section.manualSummary.total}（完成 ${section.manualSummary.completed}）`, "muted"));
      }
    }
    if (section.id === "assignments" && (s.bySource ?? []).length) {
      const chips = el("div", null, "chips");
      for (const info of s.bySource) {
        const chip = el("span", null, "chip");
        chip.append(el("span", info.label));
        chip.append(el("span", `共 ${info.total} · 未截止未交 ${info.pending} · 已截止未交 ${info.overdue} · 已忽略 ${info.ignored ?? 0} · 已提交 ${info.submitted}`));
        if (!info.enabled) chip.append(tag("未启用", "bad"));
        chips.append(chip);
      }
      return add(el("div"), line, chips);
    }
    return line;
  };

  const scheduleBlock = (block, current) => {
    const box = el("div", null, "block");
    box.append(el("h3", `${block.label} · ${block.from} 至 ${block.to}`));
    const days = block.days ?? [];
    // 整段时间都没有安排时不逐日列空卡片，只给一句说明（今天在范围内时一并点出）。
    if (!days.some((day) => (day.items ?? []).length)) {
      const today = days.find((day) => day.date === current.today);
      box.append(el("p", `这段时间没有课程或实验。` + (today ? `（今天 ${today.date} 也没有）` : ""), "muted"));
      return box;
    }
    const dayList = el("ul", null, "days");
    for (const day of days) {
      const item = el("li", null, day.date === current.today ? "day day-today" : "day");
      const head = el("div", null, "day-head");
      head.append(el("span", `${day.date}（${day.weekday}）`));
      if (day.week !== undefined && day.week !== null) head.append(el("span", `第 ${day.week} 周`, "muted"));
      if (day.date === current.today) head.append(tag("今天", "today"));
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

  const assignmentItem = (work, current, state) => {
    const item = el("li", null, "item assign-item");
    item.setAttribute("data-assignment-item", "1");
    item.setAttribute("data-status", str(work.status));
    item.setAttribute("data-source", str(work.source));
    item.setAttribute("data-search", `${work.title ?? ""} ${work.course ?? ""} ${work.sourceLabel ?? ""} ${work.project ?? ""}`.toLowerCase());
    item.setAttribute("data-unbooked", work.enrollment === "not_booked" ? "1" : "0");
    item.setAttribute("data-due-epoch", work.dueEpoch === null || work.dueEpoch === undefined ? "" : String(work.dueEpoch));
    const head = el("div", null, "item-head");
    head.append(tag(work.sourceLabel ?? work.source, "source"));
    head.append(el("span", work.title, "item-title"));
    head.append(tag(work.statusLabel, work.status === "submitted" || work.status === "ignored" ? "ok"
      : work.status === "overdue" ? "bad" : "warn"));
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

    if (work.manualId) {
      item.setAttribute("data-manual-id", str(work.manualId));
      const actions = el("div", null, "item-actions");
      const toggle = el("button", work.completed ? "取消完成" : "标记完成", "secondary small");
      toggle.setAttribute("type", "button");
      toggle.setAttribute("data-manual-action", "toggle");
      toggle.setAttribute("data-manual-id", str(work.manualId));
      const edit = el("button", "编辑", "secondary small");
      edit.setAttribute("type", "button");
      edit.setAttribute("data-manual-action", "edit");
      edit.setAttribute("data-manual-id", str(work.manualId));
      const remove = el("button", "删除", "danger small");
      remove.setAttribute("type", "button");
      remove.setAttribute("data-manual-action", "delete");
      remove.setAttribute("data-manual-id", str(work.manualId));
      add(actions, toggle, edit, remove);
      item.append(actions);
    }

    const detail = [];
    if (work.project) detail.push(el("p", work.project, "content"));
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
      fold.setAttribute("data-detail-key", str(work.id));
      if (state.openDetails.has(str(work.id))) fold.open = true;
      fold.append(el("summary", "题面、附件与链接"));
      for (const node of detail) fold.append(node);
      item.append(fold);
    }
    return item;
  };

  const groupNodes = (section, current, state) => {
    const items = section.items ?? [];
    const pending = items.filter((item) => item.status === "pending")
      .sort((a, b) => ((a.dueEpoch ?? Infinity) - (b.dueEpoch ?? Infinity)) || String(a.title).localeCompare(String(b.title)));
    const overdue = items.filter((item) => item.status === "overdue")
      .sort((a, b) => ((b.dueEpoch ?? 0) - (a.dueEpoch ?? 0)) || String(a.title).localeCompare(String(b.title)));
    const ignored = items.filter((item) => item.status === "ignored")
      .sort((a, b) => ((b.dueEpoch ?? 0) - (a.dueEpoch ?? 0)) || String(a.title).localeCompare(String(b.title)));
    const submitted = items.filter((item) => item.status === "submitted")
      .sort((a, b) => ((b.dueEpoch ?? 0) - (a.dueEpoch ?? 0)) || String(a.title).localeCompare(String(b.title)));
    const nodes = [];
    const listFor = (list) => {
      const box = el("ul", null, "items");
      for (const item of list) box.append(assignmentItem(item, current, state));
      return box;
    };
    if (pending.length) {
      const group = el("div", null, "assign-group");
      group.setAttribute("data-group", "pending");
      group.append(el("h3", `临近截止（${pending.length}）`));
      group.append(listFor(pending));
      nodes.push(group);
    }
    if (overdue.length) {
      const group = el("div", null, "assign-group");
      group.setAttribute("data-group", "overdue");
      group.append(el("h3", `已截止未交（${overdue.length}）`));
      group.append(listFor(overdue));
      nodes.push(group);
    }
    if (ignored.length) {
      const group = el("details", null, "assign-group assign-ignored");
      group.setAttribute("data-group", "ignored");
      group.setAttribute("data-detail-key", "__ignored__");
      if (state.openDetails.has("__ignored__")) group.open = true;
      group.append(el("summary", `已忽略（${ignored.length}）`));
      group.append(listFor(ignored));
      nodes.push(group);
    }
    if (submitted.length) {
      const group = el("details", null, "assign-group assign-submitted");
      group.setAttribute("data-group", "submitted");
      group.setAttribute("data-detail-key", "__submitted__");
      if (state.openDetails.has("__submitted__")) group.open = true;
      group.append(el("summary", `已提交历史（${submitted.length}）`));
      group.append(listFor(submitted));
      nodes.push(group);
    }
    return nodes;
  };

  const sectionContent = (section, current, state) => {
    if (section.id === "assignments") {
      const nodes = [summaryLine(section)];
      const groups = groupNodes(section, current, state);
      if (!groups.length) nodes.push(el("p", "没有作业。", "muted"));
      for (const node of groups) nodes.push(node);
      const empty = el("p", "没有匹配的作业。", "muted assign-empty");
      empty.hidden = true;
      empty.setAttribute("id", "assign-empty");
      nodes.push(empty);
      return nodes;
    }
    if (section.id === "schedule") {
      const box = el("div", null, "content");
      for (const block of section.blocks ?? []) box.append(scheduleBlock(block, current));
      if (!(section.blocks ?? []).length) box.append(el("p", "这段时间没有课程或实验。", "muted"));
      return [box];
    }
    const items = section.items ?? [];
    if (!items.length) {
      return [el("p", section.id === "mail" ? "收件箱缓存里没有邮件。" : "这部分暂无数据。", "muted")];
    }
    const list = el("ul", null, "items");
    for (const item of items) {
      list.append(section.id === "exams" ? examItem(item)
        : section.id === "assignments" ? assignmentItem(item, current, state)
        : section.id === "grades" ? gradeItem(item)
        : mailItem(item));
    }
    return [list];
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

  const sectionDynamic = (section, current, state) => {
    const nodes = [];
    if (section.state !== "ready") {
      nodes.push(stateBox(section));
      return nodes;
    }
    const prov = provenanceBox(section.provenance);
    if (prov) nodes.push(prov);
    for (const node of sectionContent(section, current, state)) nodes.push(node);
    const notes = notesList(section.notes);
    if (notes) nodes.push(notes);
    return nodes;
  };

  const manualForm = () => {
    const form = el("form", null, "manual-form");
    form.setAttribute("id", "manual-form");
    form.hidden = true;
    const hidden = el("input");
    hidden.setAttribute("type", "hidden");
    hidden.setAttribute("name", "id");
    form.append(hidden);
    const field = (label, control) => {
      const wrap = el("label", null, "field");
      wrap.append(el("span", label));
      wrap.append(control);
      return wrap;
    };
    const title = el("input");
    title.setAttribute("name", "title");
    title.setAttribute("maxlength", "240");
    title.setAttribute("required", "");
    title.setAttribute("autocomplete", "off");
    const course = el("input");
    course.setAttribute("name", "courseName");
    course.setAttribute("maxlength", "240");
    course.setAttribute("list", "assign-course-names");
    course.setAttribute("placeholder", "可留空");
    course.setAttribute("autocomplete", "off");
    const due = el("input");
    due.setAttribute("name", "due");
    due.setAttribute("type", "datetime-local");
    due.setAttribute("required", "");
    const project = el("textarea");
    project.setAttribute("name", "project");
    project.setAttribute("maxlength", "500");
    project.setAttribute("rows", "2");
    project.setAttribute("placeholder", "作业内容/备注（选填）");
    const completedLabel = el("label", null, "check");
    const completed = el("input");
    completed.setAttribute("type", "checkbox");
    completed.setAttribute("name", "completed");
    completedLabel.append(completed, el("span", "已完成"));
    const actions = el("div", null, "actions");
    const save = el("button", "保存手动作业");
    save.setAttribute("type", "submit");
    const cancel = el("button", "取消", "secondary");
    cancel.setAttribute("type", "button");
    cancel.setAttribute("data-action", "cancel-manual");
    add(actions, save, cancel);
    add(form, field("标题", title), field("课程", course), field("截止", due), field("内容", project), completedLabel, actions);
    return form;
  };

  const assignmentControls = (section) => {
    const box = el("div", null, "assign-controls");
    const field = (label, control) => {
      const wrap = el("label", null, "field");
      wrap.append(el("span", label));
      wrap.append(control);
      return wrap;
    };
    const status = el("select");
    status.setAttribute("id", "assign-status");
    for (const [value, label, selected] of [
      ["unsubmitted", "未交", true], ["all", "全部", false], ["ignored", "已忽略", false], ["submitted", "已交", false],
    ]) {
      const option = el("option", label);
      option.setAttribute("value", value);
      if (selected) option.setAttribute("selected", "");
      status.append(option);
    }
    const source = el("select");
    source.setAttribute("id", "assign-source");
    const all = el("option", "全部来源");
    all.setAttribute("value", "all");
    source.append(all);
    const seen = new Set();
    for (const info of section.summary?.bySource ?? []) {
      if (seen.has(info.source)) continue;
      seen.add(info.source);
      const option = el("option", info.enabled === false ? `${info.label}（未启用）` : info.label);
      option.setAttribute("value", info.source);
      source.append(option);
    }
    if ((section.manualItems ?? []).length && !seen.has("manual")) {
      const option = el("option", "手动作业");
      option.setAttribute("value", "manual");
      source.append(option);
    }
    const search = el("input");
    search.setAttribute("id", "assign-search");
    search.setAttribute("type", "search");
    search.setAttribute("placeholder", "搜索标题/课程");
    search.setAttribute("autocomplete", "off");
    const unbookedWrap = el("label", null, "check");
    const unbooked = el("input");
    unbooked.setAttribute("id", "assign-show-unbooked");
    unbooked.setAttribute("type", "checkbox");
    unbookedWrap.append(unbooked, el("span", "显示未预约实验"));
    const addButton = el("button", "新增手动作业", "secondary");
    addButton.setAttribute("type", "button");
    addButton.setAttribute("id", "assign-add");
    add(box, field("状态", status), field("来源", source), field("搜索", search), unbookedWrap, addButton);
    return box;
  };

  const courseNames = (section) => {
    const names = new Set();
    for (const item of section.items ?? []) if (item.course) names.add(item.course);
    for (const item of section.manualItems ?? []) if (item.courseName) names.add(item.courseName);
    return [...names].sort((a, b) => a.localeCompare(b));
  };

  const sectionCard = (section, current, state) => {
    const card = el("section", null, "card dash-section");
    card.setAttribute("id", "dash-" + section.id);
    card.append(el("h2", section.title));
    if (section.description) card.append(el("p", section.description, "muted"));
    if (section.id === "assignments" && section.state === "ready") {
      card.append(assignmentControls(section));
      const datalist = el("datalist");
      datalist.setAttribute("id", "assign-course-names");
      for (const name of courseNames(section)) {
        const option = el("option");
        option.setAttribute("value", name);
        datalist.append(option);
      }
      card.append(datalist);
      card.append(manualForm());
    }
    const dynamic = el("div", null, "dash-dynamic");
    for (const node of sectionDynamic(section, current, state)) dynamic.append(node);
    card.append(dynamic);
    return { card, dynamic, signature: JSON.stringify(section),
      hasControls: section.id === "assignments" && section.state === "ready" };
  };

  const snapshotCard = (current) => {
    const card = el("section", null, "card dash-top");
    card.append(el("h2", "快照"));
    const dynamic = el("div", null, "dash-dynamic");
    for (const node of snapshotContent(current)) dynamic.append(node);
    card.append(dynamic);
    return { card, dynamic, signature: JSON.stringify({
      snapshot: current.snapshot, templateVersion: current.templateVersion,
      manual: (current.manualAssignments ?? []).length, devices: current.devices,
    }) };
  };

  const ddlCard = (current) => {
    const card = el("section", null, "card dash-ddl");
    card.append(el("h2", "未来 7 天 DDL"));
    card.append(el("p", "学校未交作业与未完成手动作业，按截止时间排序。", "muted"));
    const dynamic = el("div", null, "dash-dynamic");
    for (const node of ddlContent(current)) dynamic.append(node);
    card.append(dynamic);
    return { card, dynamic, signature: JSON.stringify(current.ddl ?? {}) };
  };

  // 首次加载 / 永远失败时的空视图。
  if (!model) {
    root.replaceChildren(el("p", "暂时无法读取数据，请稍后重试。", "state state-error"));
    root._dashState = { ready: false, model: null, sections: {}, openDetails: new Set() };
    return;
  }
  if (!root._dashState || !root._dashState.ready) {
    root._dashState = { ready: true, model, sections: {}, openDetails: new Set() };
    const state = root._dashState;
    root.setAttribute("data-template-version", str(model.templateVersion));
    root.replaceChildren();
    const snap = snapshotCard(model); state.sections.snapshot = snap; root.append(snap.card);
    const ddl = ddlCard(model); state.sections.ddl = ddl; root.append(ddl.card);
    for (const section of model.sections ?? []) {
      const built = sectionCard(section, model, state);
      state.sections[section.id] = built;
      root.append(built.card);
    }
    state.model = model;
    return;
  }

  // 后续刷新：只更新变化的分区内容；筛选控件、展开状态和滚动位置由页面脚本保持。
  const state = root._dashState;
  const scrollY = typeof window !== "undefined" ? window.scrollY : null;
  const update = (entry, nodes, signature) => {
    if (!entry) return;
    const sig = JSON.stringify(signature);
    if (entry.signature === sig) return;
    entry.dynamic.replaceChildren();
    for (const node of nodes) entry.dynamic.append(node);
    entry.signature = sig;
  };
  root.setAttribute("data-template-version", str(model.templateVersion));
  update(state.sections.snapshot, snapshotContent(model), {
    snapshot: model.snapshot, templateVersion: model.templateVersion,
    manual: (model.manualAssignments ?? []).length, devices: model.devices,
  });
  update(state.sections.ddl, ddlContent(model), model.ddl ?? {});
  const seen = new Set();
  for (const section of model.sections ?? []) {
    seen.add(section.id);
    const entry = state.sections[section.id];
    const needsControls = section.id === "assignments" && section.state === "ready";
    if (entry && needsControls && !entry.hasControls) {
      // 范围从“未同步/未开启”变为可用时补上筛选与手动作业入口。
      const built = sectionCard(section, model, state);
      if (typeof entry.card.replaceWith === "function") entry.card.replaceWith(built.card);
      state.sections[section.id] = built;
    } else if (entry) update(entry, sectionDynamic(section, model, state), section);
    else {
      const built = sectionCard(section, model, state);
      state.sections[section.id] = built;
      root.append(built.card);
    }
  }
  for (const [id, entry] of Object.entries(state.sections)) {
    if (id === "snapshot" || id === "ddl" || seen.has(id)) continue;
    entry.card.remove?.();
    delete state.sections[id];
  }
  state.model = model;
  if (scrollY !== null && typeof window !== "undefined" && typeof window.scrollTo === "function") {
    const restore = () => window.scrollTo(0, scrollY);
    if (typeof requestAnimationFrame === "function") requestAnimationFrame(restore); else setTimeout(restore, 0);
  }
}

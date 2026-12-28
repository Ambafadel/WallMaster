"use strict";

const $ = (id) => document.getElementById(id);
let state = null;
let toastTimer = null;

function toast(message, isError) {
  const el = $("toast");
  el.textContent = message;
  el.classList.toggle("error", Boolean(isError));
  el.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { el.hidden = true; }, 4200);
}

function fmtDate(iso) {
  if (!iso) return "–";
  const d = new Date(iso);
  return isNaN(d) ? iso : d.toLocaleString("ar", { dateStyle: "medium", timeStyle: "short" });
}

function selectedTargets() {
  const out = [];
  if ($("targetHome").checked) out.push("home");
  if ($("targetLock").checked) out.push("lock");
  return out;
}

async function api(path, options) {
  const res = await fetch(path, options);
  let data = {};
  try { data = await res.json(); } catch (_) { /* empty body */ }
  if (!res.ok) throw new Error(data.error || ("HTTP " + res.status));
  return data;
}

function render(status) {
  state = status;
  const s = status.settings || {};

  const badge = $("modeBadge");
  if (status.dry_run) {
    badge.textContent = "وضع المعاينة التجريبي (Dry-Run) — لا يُغيّر النظام فعليًا";
    badge.classList.add("warn");
  } else {
    badge.textContent = "الوضع الحقيقي — التطبيق يُطبَّق على النظام";
    badge.classList.remove("warn");
  }

  // Reflect settings into the form (only when not actively editing folder).
  if (document.activeElement !== $("folderInput")) $("folderInput").value = s.folder || "";
  if (document.activeElement !== $("homeFolderInput")) $("homeFolderInput").value = s.home_folder || "";
  if (document.activeElement !== $("lockFolderInput")) $("lockFolderInput").value = s.lock_folder || "";
  if (document.querySelector('option[value="' + s.interval_minutes + '"]')) {
    $("intervalSelect").value = String(s.interval_minutes);
  }
  $("targetHome").checked = (s.targets === "home" || s.targets === "both");
  $("targetLock").checked = (s.targets === "lock" || s.targets === "both");
  $("shuffleCheck").checked = Boolean(s.shuffle);
  $("recursiveCheck").checked = Boolean(s.recursive);
  $("fitSelect").value = s.fit || "fill";

  $("statCount").textContent = status.image_count;
  $("statLast").textContent = status.last_image ? status.last_image.split("/").pop() : "–";
  $("statLastAt").textContent = fmtDate(status.last_applied_at);
  $("statNext").textContent = fmtDate(status.next_due_at);
  $("statBackend").textContent = status.backend || "–";

  const err = $("folderError");
  if (status.folder_error) {
    err.hidden = false;
    err.textContent = "⚠ " + status.folder_error;
  } else {
    err.hidden = true;
  }

  const allImages = [...new Set([
    ...(status.images || []),
    ...(status.home_images || []),
    ...(status.lock_images || []),
  ])];
  $("galleryCount").textContent = allImages.length + " صورة";
  $("emptyMsg").hidden = allImages.length > 0;
  const gallery = $("gallery");
  gallery.innerHTML = "";
  allImages.forEach((key) => {
    const name = key.split("/").pop();
    const isCurrent = key === status.last_image;
    const card = document.createElement("div");
    card.className = "card" + (isCurrent ? " current" : "");

    const img = document.createElement("img");
    img.src = "/api/images/" + encodeURIComponent(key);
    img.alt = name;
    img.loading = "lazy";

    const meta = document.createElement("div");
    meta.className = "meta";
    const nameEl = document.createElement("span");
    nameEl.className = "name";
    nameEl.textContent = name;
    nameEl.title = key;
    meta.appendChild(nameEl);

    if (isCurrent) {
      const tag = document.createElement("span");
      tag.className = "nowTag";
      tag.textContent = "الحالية ✓";
      meta.appendChild(tag);
    } else {
      const btn = document.createElement("button");
      btn.className = "btn small";
      btn.textContent = "تطبيق";
      btn.onclick = () => setImage(key);
      meta.appendChild(btn);
    }
    card.appendChild(img);
    card.appendChild(meta);
    gallery.appendChild(card);
  });

  const history = $("history");
  history.innerHTML = "";
  (status.history || []).slice().reverse().forEach((r) => {
    const li = document.createElement("li");
    const right = document.createElement("span");
    right.textContent = (r.image || "").split("/").pop() + " — " + fmtDate(r.applied_at);
    const left = document.createElement("span");
    Object.keys(r.results || {}).forEach((t) => {
      const span = document.createElement("span");
      const ok = r.results[t];
      span.className = ok ? "ok" : "bad";
      span.textContent = (t === "home" ? "رئيسية" : "قفل") + ": " + (ok ? "تمت" : "فشلت") + "  ";
      left.appendChild(span);
    });
    li.appendChild(right);
    li.appendChild(left);
    history.appendChild(li);
  });
  if (!(status.history || []).length) {
    const li = document.createElement("li");
    li.textContent = "لا توجد تطبيقات بعد — جرّب «تطبيق خلفية تالية الآن».";
    history.appendChild(li);
  }
}

async function refresh() {
  try {
    render(await api("/api/status"));
  } catch (e) {
    toast("تعذّر الاتصال بالخادم: " + e.message, true);
  }
}

async function postJson(path, payload) {
  return api(path, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload),
  });
}

function outcomeMessage(data, fallback) {
  const o = data.outcome || {};
  if (o.error) return o.error;
  const names = { home: "الشاشة الرئيسية", lock: "شاشة القفل" };
  const parts = Object.keys(o.results || {}).map((t) =>
    (names[t] || t) + ": " + (o.results[t].ok ? "تمت ✓" : "فشلت ✗ " + (o.results[t].message || "")));
  return (o.image_name ? ("الخلفية: " + o.image_name + " — ") : fallback) + parts.join("، ");
}

async function setImage(key) {
  const targets = selectedTargets();
  if (!targets.length) return toast("اختر شاشة واحدة على الأقل (رئيسية أو قفل).", true);
  try {
    const data = await postJson("/api/set", { image: key, targets });
    render(data.status);
    toast(outcomeMessage(data, "تم التطبيق"), !data.outcome.any_ok);
  } catch (e) {
    toast("فشل التطبيق: " + e.message, true);
  }
}

$("saveSettingsBtn").addEventListener("click", async () => {
  const targets = selectedTargets();
  if (!targets.length) return toast("اختر شاشة واحدة على الأقل (رئيسية أو قفل).", true);
  const body = {
    folder: $("folderInput").value.trim(),
    home_folder: $("homeFolderInput").value.trim(),
    lock_folder: $("lockFolderInput").value.trim(),
    interval_minutes: parseInt($("intervalSelect").value, 10),
    targets: targets.length === 2 ? "both" : targets[0],
    shuffle: $("shuffleCheck").checked,
    recursive: $("recursiveCheck").checked,
    fit: $("fitSelect").value,
  };
  try {
    const data = await postJson("/api/settings", body);
    render(data.status);
    toast("تم حفظ الإعدادات ✓");
  } catch (e) {
    toast("فشل حفظ الإعدادات: " + e.message, true);
  }
});

$("applyNextBtn").addEventListener("click", async () => {
  const targets = selectedTargets();
  if (!targets.length) return toast("اختر شاشة واحدة على الأقل (رئيسية أو قفل).", true);
  try {
    const data = await postJson("/api/apply", { targets });
    render(data.status);
    toast(outcomeMessage(data, "تم التطبيق"), !data.outcome.any_ok);
  } catch (e) {
    toast("فشل التطبيق: " + e.message, true);
  }
});

// --- Drag-and-drop / file-picker upload into the shared folder ----------
function readFileAsDataURL(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result);
    reader.onerror = reject;
    reader.readAsDataURL(file);
  });
}

async function uploadFiles(files) {
  let uploaded = 0;
  for (const file of files) {
    if (!file.type.startsWith("image/")) continue;
    try {
      const dataUrl = await readFileAsDataURL(file);
      const data = String(dataUrl).split(",")[1] || "";
      await postJson("/api/upload", { filename: file.name, data, target: "shared" });
      uploaded++;
    } catch (e) {
      toast("فشل رفع " + file.name + ": " + e.message, true);
    }
  }
  if (uploaded > 0) toast("تم رفع " + uploaded + " صورة ✓");
  refresh();
}

const dropzone = $("dropzone");
["dragenter", "dragover"].forEach((name) =>
  dropzone.addEventListener(name, (e) => { e.preventDefault(); dropzone.classList.add("dragging"); }));
["dragleave", "drop"].forEach((name) =>
  dropzone.addEventListener(name, (e) => { e.preventDefault(); dropzone.classList.remove("dragging"); }));
dropzone.addEventListener("drop", (e) => uploadFiles(e.dataTransfer.files));
$("uploadInput").addEventListener("change", (e) => uploadFiles(e.target.files));

refresh();
setInterval(refresh, 8000);

let adminPassword = "";
let deferredInstall = null;
const $ = id => document.getElementById(id);
const setMessage = (id, text, kind = "") => { const el = $(id); el.textContent = text; el.className = "result-box " + kind; };

async function api(path, options = {}) {
  const response = await fetch(path, {
    ...options,
    headers: { "content-type": "application/json", "x-admin-password": adminPassword, ...(options.headers || {}) }
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(data.error || "Sunucu isteği başarısız.");
  return data;
}

function showDashboard() {
  $("loginPanel").classList.add("hidden");
  $("dashboard").classList.remove("hidden");
  $("connection").className = "pill ok";
  $("connection").innerHTML = "<i></i> Sunucu bağlı";
}

function formatDate(value) {
  if (!value) return "—";
  return new Date(value).toLocaleString("tr-TR", { dateStyle: "short", timeStyle: "short" });
}

async function loadStatus() {
  const data = await api("/api/status");
  showDashboard();
  const c = data.config;
  $("topics").value = (c.topics || []).join(", ");
  $("dailyLimit").value = String(c.dailyLimit || 4);
  $("autoEnabled").checked = Boolean(c.autoEnabled);
  $("autoState").textContent = c.autoEnabled ? "Çalışıyor" : "Kapalı";
  $("dailyCount").textContent = "En fazla " + (c.dailyLimit || 4);
  $("lastTime").textContent = data.lastPost ? formatDate(data.lastPost.createdAt) : "—";
  $("lastStatus").textContent = data.lastPost ? "Son paylaşım gönderildi" : "Henüz paylaşım yok";
  $("lastTweet").textContent = data.lastPost?.tweet || "Henüz bir paylaşım yapılmadı.";
  $("secretList").innerHTML = Object.entries(data.configured || {}).map(([key, ok]) =>
    '<div class="secret"><span>' + key + '</span><b class="' + (ok ? "yes" : "no") + '">' + (ok ? "HAZIR" : "EKSİK") + '</b></div>'
  ).join("");
  if (data.missing?.length) setMessage("runMessage", "Paylaşım için eksik sunucu ayarları var: " + data.missing.join(", "), "error");
  await loadHistory();
}

async function loadHistory() {
  try {
    const data = await api("/api/history");
    $("historyList").innerHTML = data.entries?.length ? data.entries.map(item =>
      '<article class="history-item"><p></p><small>' + formatDate(item.createdAt) + '</small></article>'
    ).join("") : '<p class="hint">Henüz paylaşım geçmişi yok.</p>';
    [...$("historyList").querySelectorAll(".history-item p")].forEach((p, i) => { p.textContent = data.entries[i].tweet; });
  } catch (error) { $("historyList").textContent = error.message; }
}

$("loginBtn").addEventListener("click", async () => {
  adminPassword = $("adminPassword").value.trim();
  if (!adminPassword) return;
  $("loginBtn").disabled = true;
  try { await loadStatus(); }
  catch (error) { $("connection").className = "pill muted"; $("connection").textContent = error.message; adminPassword = ""; }
  finally { $("loginBtn").disabled = false; }
});
$("adminPassword").addEventListener("keydown", e => { if (e.key === "Enter") $("loginBtn").click(); });

$("saveBtn").addEventListener("click", async () => {
  try {
    const data = await api("/api/config", { method: "POST", body: JSON.stringify({
      topics: $("topics").value.split(",").map(x => x.trim()).filter(Boolean),
      dailyLimit: Number($("dailyLimit").value),
      autoEnabled: $("autoEnabled").checked
    }) });
    $("autoState").textContent = data.config.autoEnabled ? "Çalışıyor" : "Kapalı";
    $("dailyCount").textContent = "En fazla " + data.config.dailyLimit;
    $("saveMessage").textContent = "Ayarlar sunucuya kaydedildi.";
  } catch (error) { $("saveMessage").textContent = error.message; }
});

$("runBtn").addEventListener("click", async () => {
  $("runBtn").disabled = true;
  setMessage("runMessage", "Kaynaklar taranıyor, yapay zekâ içerik hazırlıyor…");
  try {
    const data = await api("/api/run", { method: "POST", body: "{}" });
    if (data.success) {
      setMessage("runMessage", "Paylaşım X hesabına gönderildi. Tweet ID: " + data.id, "success");
      $("lastTweet").textContent = data.tweet;
      await loadStatus();
    } else setMessage("runMessage", data.reason || "İşlem tamamlanmadı.");
  } catch (error) { setMessage("runMessage", error.message, "error"); }
  finally { $("runBtn").disabled = false; }
});
$("refreshBtn").addEventListener("click", loadHistory);

if ("serviceWorker" in navigator) window.addEventListener("load", () => navigator.serviceWorker.register("/sw.js").catch(() => {}));
window.addEventListener("beforeinstallprompt", event => {
  event.preventDefault(); deferredInstall = event; $("installBtn").classList.remove("hidden");
});
$("installBtn").addEventListener("click", async () => {
  if (!deferredInstall) return;
  deferredInstall.prompt(); await deferredInstall.userChoice; deferredInstall = null;
  $("installBtn").classList.add("hidden");
});

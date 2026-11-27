const DEFAULT_CONFIG = {
  topics: ["teknoloji", "yapay zekâ", "bilim", "dünya gündemi"],
  autoEnabled: false,
  dailyLimit: 4,
  language: "tr"
};

const SECRET_NAMES = ["OPENAI_API_KEY", "X_API_KEY", "X_API_SECRET", "X_ACCESS_TOKEN", "X_ACCESS_TOKEN_SECRET", "ADMIN_PASSWORD"];

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" }
  });
}

async function getConfig(env) {
  if (!env.CONFIG) return DEFAULT_CONFIG;
  const raw = await env.CONFIG.get("settings");
  if (!raw) return DEFAULT_CONFIG;
  try { return { ...DEFAULT_CONFIG, ...JSON.parse(raw) }; }
  catch { return DEFAULT_CONFIG; }
}

function authorized(request, env) {
  const expected = env.ADMIN_PASSWORD;
  const supplied = request.headers.get("x-admin-password") || "";
  return Boolean(expected && supplied && supplied === expected);
}

function missingSecrets(env) {
  return SECRET_NAMES.filter(name => !env[name]);
}

async function hmacSha1(key, message) {
  const cryptoKey = await crypto.subtle.importKey(
    "raw", new TextEncoder().encode(key), { name: "HMAC", hash: "SHA-1" }, false, ["sign"]
  );
  const signature = await crypto.subtle.sign("HMAC", cryptoKey, new TextEncoder().encode(message));
  return btoa(String.fromCharCode(...new Uint8Array(signature)));
}

function pct(value) {
  return encodeURIComponent(value).replace(/[!'()*]/g, c => "%" + c.charCodeAt(0).toString(16).toUpperCase());
}

async function postToX(text, env) {
  const url = "https://api.x.com/2/tweets";
  const oauth = {
    oauth_consumer_key: env.X_API_KEY,
    oauth_nonce: crypto.randomUUID().replace(/-/g, ""),
    oauth_signature_method: "HMAC-SHA1",
    oauth_timestamp: String(Math.floor(Date.now() / 1000)),
    oauth_token: env.X_ACCESS_TOKEN,
    oauth_version: "1.0"
  };
  const params = Object.entries(oauth).sort(([a], [b]) => a.localeCompare(b)).map(([k, v]) => pct(k) + "=" + pct(v)).join("&");
  const base = "POST&" + pct(url) + "&" + pct(params);
  const signingKey = pct(env.X_API_SECRET) + "&" + pct(env.X_ACCESS_TOKEN_SECRET);
  oauth.oauth_signature = await hmacSha1(signingKey, base);
  const authorization = "OAuth " + Object.entries(oauth).sort(([a], [b]) => a.localeCompare(b))
    .map(([k, v]) => pct(k) + '="' + pct(v) + '"').join(", ");
  const response = await fetch(url, {
    method: "POST",
    headers: { authorization, "content-type": "application/json" },
    body: JSON.stringify({ text })
  });
  const result = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error("X paylaşım hatası (" + response.status + "): " + JSON.stringify(result).slice(0, 500));
  return result;
}

function decodeXml(value) {
  return value.replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, "$1")
    .replace(/&amp;/g, "&").replace(/&quot;/g, '"').replace(/&#39;/g, "'")
    .replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/<[^>]+>/g, "").trim();
}

async function collectNews(topics) {
  const all = [];
  for (const topic of topics.slice(0, 6)) {
    const url = "https://news.google.com/rss/search?q=" + encodeURIComponent(topic) + "&hl=tr&gl=TR&ceid=TR:tr";
    let response;
    try { response = await fetch(url, { headers: { "user-agent": "NOVA-X/1.0 research-bot" } }); }
    catch { continue; }
    if (!response.ok) continue;
    const xml = await response.text();
    const items = [...xml.matchAll(/<item>([\s\S]*?)<\/item>/gi)].slice(0, 5);
    for (const match of items) {
      const block = match[1];
      const title = decodeXml((block.match(/<title>([\s\S]*?)<\/title>/i) || [,""])[1]);
      const link = decodeXml((block.match(/<link>([\s\S]*?)<\/link>/i) || [,""])[1]);
      const pubDate = decodeXml((block.match(/<pubDate>([\s\S]*?)<\/pubDate>/i) || [,""])[1]);
      if (title && link) all.push({ topic, title, link, pubDate });
    }
  }
  const seen = new Set();
  return all.filter(item => {
    const key = item.title.toLocaleLowerCase("tr-TR");
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  }).slice(0, 20);
}

async function draftTweet(items, env) {
  if (!env.OPENAI_API_KEY) throw new Error("OPENAI_API_KEY sunucu sırrı tanımlanmamış.");
  if (!items.length) throw new Error("Araştırma için güncel haber bulunamadı.");
  const prompt = [
    "Türkçe yazan, dikkatli ve kaynak odaklı bir sosyal medya editörüsün.",
    "Aşağıdaki güncel haber başlıklarından tek bir özgün X paylaşımı hazırla.",
    "Kesin olmayan ayrıntı ekleme, başlıkta olmayan iddiayı gerçek gibi sunma.",
    "Kopya başlıkları birleştirme; kısa, anlaşılır ve doğal yaz.",
    "En fazla 240 karakter kullan. Hashtag en fazla 2 tane olsun.",
    "Tweet metninden sonra yeni satırda ilgili kaynak bağlantısını ekle.",
    "Sadece paylaşım metnini döndür; açıklama veya tırnak ekleme.",
    "Haberler: " + JSON.stringify(items)
  ].join("\n");
  const response = await fetch("https://api.openai.com/v1/chat/completions", {
    method: "POST",
    headers: { authorization: "Bearer " + env.OPENAI_API_KEY, "content-type": "application/json" },
    body: JSON.stringify({
      model: "gpt-4o-mini",
      temperature: 0.6,
      messages: [{ role: "system", content: "Sen güvenilir, kaynak belirten bir Türkçe sosyal medya editörüsün." }, { role: "user", content: prompt }]
    })
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error("OpenAI hatası (" + response.status + "): " + JSON.stringify(data).slice(0, 400));
  const tweet = data.choices?.[0]?.message?.content?.trim();
  if (!tweet) throw new Error("Yapay zekâ boş paylaşım üretti.");
  if (tweet.length > 280) throw new Error("Üretilen paylaşım 280 karakter sınırını aştı; otomatik gönderilmedi.");
  return tweet;
}

async function runResearchAndPost(env, reason = "manual") {
  const config = await getConfig(env);
  if (!config.autoEnabled && reason === "scheduled") return { skipped: true, reason: "Otomatik paylaşım kapalı." };
  const missing = missingSecrets(env);
  if (missing.length) throw new Error("Eksik sunucu ayarları: " + missing.join(", "));
  const today = new Date().toLocaleDateString("en-CA", { timeZone: "Europe/Istanbul" });
  const countKey = "daily:" + today;
  const count = Number(await env.CONFIG.get(countKey) || 0);
  const limit = Math.max(1, Math.min(12, Number(config.dailyLimit) || 4));
  if (count >= limit) return { skipped: true, reason: "Günlük paylaşım sınırına ulaşıldı." };
  const news = await collectNews(config.topics || DEFAULT_CONFIG.topics);
  const freshNews = [];
  for (const item of news) {
    const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(item.title.toLocaleLowerCase("tr-TR")));
    const fingerprint = [...new Uint8Array(digest)].map(x => x.toString(16).padStart(2, "0")).join("");
    if (!await env.CONFIG.get("seen:" + fingerprint)) freshNews.push({ ...item, fingerprint });
  }
  if (!freshNews.length) throw new Error("Yeni haber bulunamadı; aynı başlık tekrar paylaşılmadı.");
  const tweet = await draftTweet(freshNews, env);
  const posted = await postToX(tweet, env);
  const id = posted.data?.id || crypto.randomUUID();
  await Promise.all(freshNews.slice(0, 5).map(item =>
    env.CONFIG.put("seen:" + item.fingerprint, "1", { expirationTtl: 60 * 60 * 24 * 3 })
  ));
  await env.CONFIG.put(countKey, String(count + 1), { expirationTtl: 60 * 60 * 24 * 3 });
  await env.CONFIG.put("last_post", JSON.stringify({ id, tweet, createdAt: new Date().toISOString(), sources: news.slice(0, 5) }));
  await env.CONFIG.put("history:" + Date.now(), JSON.stringify({ id, tweet, createdAt: new Date().toISOString(), reason }));
  return { success: true, id, tweet, sourceCount: news.length };
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (!url.pathname.startsWith("/api/")) return env.ASSETS.fetch(request);

    if (url.pathname === "/api/status" && request.method === "GET") {
      if (!authorized(request, env)) return json({ error: "Şifre gerekli." }, 401);
      const config = await getConfig(env);
      const last = env.CONFIG ? await env.CONFIG.get("last_post", "json") : null;
      return json({
        config, lastPost: last,
        configured: Object.fromEntries(SECRET_NAMES.map(name => [name, Boolean(env[name])])),
        missing: missingSecrets(env)
      });
    }

    if (url.pathname === "/api/config" && request.method === "POST") {
      if (!authorized(request, env)) return json({ error: "Şifre gerekli." }, 401);
      if (!env.CONFIG) return json({ error: "Cloudflare KV bağlantısı yapılmamış." }, 503);
      const body = await request.json().catch(() => ({}));
      const topics = Array.isArray(body.topics) ? body.topics.map(x => String(x).trim()).filter(Boolean).slice(0, 6) : DEFAULT_CONFIG.topics;
      if (body.autoEnabled) {
        const missing = missingSecrets(env);
        if (missing.length) return json({ error: "Otomatik paylaşımı açmak için önce sunucu sırlarını tamamla: " + missing.join(", ") }, 400);
      }
      const config = {
        topics: topics.length ? topics : DEFAULT_CONFIG.topics,
        autoEnabled: Boolean(body.autoEnabled),
        dailyLimit: Math.max(1, Math.min(12, Number(body.dailyLimit) || 4)),
        language: "tr"
      };
      await env.CONFIG.put("settings", JSON.stringify(config));
      return json({ success: true, config });
    }

    if (url.pathname === "/api/run" && request.method === "POST") {
      if (!authorized(request, env)) return json({ error: "Şifre gerekli." }, 401);
      try { return json(await runResearchAndPost(env, "manual")); }
      catch (error) { return json({ error: error.message || "İşlem başarısız." }, 500); }
    }

    if (url.pathname === "/api/history" && request.method === "GET") {
      if (!authorized(request, env)) return json({ error: "Şifre gerekli." }, 401);
      const list = await env.CONFIG.list({ prefix: "history:", limit: 30 });
      const entries = await Promise.all(list.keys.map(async key => await env.CONFIG.get(key.name, "json")));
      return json({ entries: entries.filter(Boolean).sort((a, b) => b.createdAt.localeCompare(a.createdAt)) });
    }

    return json({ error: "Bulunamadı." }, 404);
  },

  async scheduled(event, env, ctx) {
    ctx.waitUntil(runResearchAndPost(env, "scheduled").catch(async error => {
      if (env.CONFIG) await env.CONFIG.put("last_error", JSON.stringify({ message: error.message, at: new Date().toISOString() }));
    }));
  }
};

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    if (url.pathname === "/api/tg-config") {
      // shortcut: a fixed shared token only stops casual scraping; rotate TG_TOKEN and ship new apps if it leaks
      if (req.headers.get("X-TP-Token") !== env.TG_TOKEN) return new Response("forbidden", { status: 403 });
      return Response.json({ apiId: Number(env.TG_API_ID), apiHash: env.TG_API_HASH }, { headers: { "Cache-Control": "no-store" } });
    }
    const r = await env.ASSETS.fetch(req);
    const h = new Headers(r.headers);
    if (url.pathname === "/sw.js") h.set("Cache-Control", "no-cache");
    return new Response(r.body, { status: r.status, headers: h });
  },
};

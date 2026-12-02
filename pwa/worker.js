export default {
  async fetch(req, env) {
    const r = await env.ASSETS.fetch(req);
    const h = new Headers(r.headers);
    if (new URL(req.url).pathname === "/sw.js") h.set("Cache-Control", "no-cache");
    return new Response(r.body, { status: r.status, headers: h });
  },
};

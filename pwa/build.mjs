import { build } from "esbuild";
const stub = ["fs","path","net","os","tls","http","https","zlib","url","util","child_process","readline","assert","constants","dns"];
await build({
  entryPoints: ["src/tg.js"], bundle: true, minify: true, platform: "browser",
  outfile: "public/tg.js", logLevel: "warning",
  define: { global: "globalThis", "process.env.NODE_ENV": '"production"' },
  alias: { crypto: "crypto-browserify", stream: "stream-browserify", events: "events" },
  inject: ["src/shim.js"],
  plugins: [{ name: "stub", setup(b) {
    b.onResolve({ filter: new RegExp(`^(node:)?(${stub.join("|")})$`) }, a => ({ path: a.path, namespace: "stub" }));
    b.onLoad({ filter: /.*/, namespace: "stub" }, () => ({ contents: "module.exports={inspect:{custom:Symbol.for('nodejs.util.inspect.custom')},promisify:f=>f,type:()=>'Browser',release:()=>'1',platform:()=>'browser',TextEncoder,TextDecoder}", loader: "js" }));
  } }],
});

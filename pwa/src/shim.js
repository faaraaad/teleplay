import { Buffer } from "buffer";
export const process = { env: {}, browser: true, version: "", nextTick: (f, ...a) => setTimeout(() => f(...a)) };
globalThis.Buffer = Buffer;
export { Buffer };

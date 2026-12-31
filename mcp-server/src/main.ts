import { createApp } from "./app.ts";
import { Store } from "./store.ts";

function token(name: string): string {
  const value = process.env[name] ?? "";
  if (!/^\S{32,}$/.test(value)) {
    console.error(`${name} must be set to at least 32 characters (try: openssl rand -hex 32)`);
    process.exit(1);
  }
  return value;
}

const tokens = { launcher: token("LAUNCHER_TOKEN"), muse: token("MUSE_TOKEN") };
if (tokens.launcher === tokens.muse) {
  console.error("LAUNCHER_TOKEN and MUSE_TOKEN must be different");
  process.exit(1);
}

const host = process.env.HOST ?? "127.0.0.1";
const port = Number(process.env.PORT ?? 8787);
const server = createApp(await Store.open(process.env.DATA_DIR ?? "./data"), tokens);
server.listen(port, host, () => console.log(`listening on ${host}:${port}`));
for (const signal of ["SIGINT", "SIGTERM"] as const) process.on(signal, () => server.close(() => process.exit(0)));

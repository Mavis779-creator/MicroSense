import { mkdir, writeFile } from "node:fs/promises";
import { build } from "vite";

// Keep this export standalone even in a workspace configured for a live API.
process.env.VITE_LIVE = "false";
const { output } = await build({
  mode: "offline",
  build: {
    write: false,
    modulePreload: false,
    assetsInlineLimit: () => true,
    cssCodeSplit: false,
  },
});
const page = output.find((item) => item.fileName === "index.html");
const script = output.find((item) => item.type === "chunk" && item.isEntry);
const style = output.find((item) => item.fileName.endsWith(".css"));
if (!page || !script || !style || output.length !== 3)
  throw Error(
    "离线构建需要一份 HTML、一个脚本和一份样式表，请检查是否有独立资源。",
  );

const html = page.source
  .replace(
    /<script\b[^>]*\bsrc="[^"]+"[^>]*><\/script>/,
    () =>
      '<script type="module">' +
      script.code.replace(/<\/script/gi, "<\\/script") +
      "</script>",
  )
  .replace(
    /<link\b[^>]*\brel="stylesheet"[^>]*>/,
    () => "<style>" + style.source + "</style>",
  );
if (!html.includes("<style>") || !html.includes('<script type="module">'))
  throw Error("未能嵌入全部脚本与样式。");

await mkdir("output", { recursive: true });
await writeFile("output/MicroSense.html", html);
console.log("已生成 output/MicroSense.html");

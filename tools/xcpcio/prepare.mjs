import { cpSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const here = fileURLToPath(new URL(".", import.meta.url));
const source = resolve(process.argv[2], "packages/apps/board");
const app = resolve(process.argv[3] || join(here, ".build"));
const copy = (from, to) => cpSync(from, to, { recursive: true });
const load = file => readFileSync(file, "utf8").replaceAll("\r\n", "\n");
const write = (file, text) => writeFileSync(join(app, file), text);
const version = JSON.parse(load(join(source, "package.json"))).version;
if (version !== "0.85.4") throw Error("Use XCPCIO v0.85.4");
mkdirSync(app, {recursive:true});
for (const path of ["locales", "uno.config.ts", "tsconfig.json"]) copy(join(source,path), join(app,path));
write("tsconfig.json",load(join(source,"tsconfig.json")).replace('  "extends": "../../../tsconfig.json",',''));
cpSync(join(source, "src"), join(app, "src"), {
  recursive:true, filter:file => file !== join(source, "src/pages"),
});
copy(join(source, "src/pages/[...all].vue"), join(app, "src/pages/[...all].vue"));
write("src/pages/index.vue", '<script setup>onMounted(() => location.replace("/competitions"))</script><template><div /></template>');
for (const file of ["package.json","vite.config.ts"]) copy(join(here,file),join(app,file));
copy(join(here,"data.mjs"), join(app,"src/data.mjs"));
write("index.html", '<!doctype html><html lang="zh-CN"><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1"></head><body class="font-sans"><div id="app"></div><script type="module" src="/src/main.ts"></script></body></html>');

// Only hook the API envelope and published results. Do not change any template or style.
function hook(file, before, after) {
  const text = load(join(app,file));
  if (text.split(before).length !== 2) throw Error("Upstream changed in " + file);
  write(file, text.replace(before, after));
}
hook("src/composables/useQueryBoardData.ts", "return jsonData[0];", "return adapt(jsonData[0]);");
hook("src/composables/useQueryBoardData.ts", "import type { Contest,", 'import { adapt } from "../data.mjs";\nimport type { Contest,');
hook("src/components/board/Board.vue", '<script setup lang="ts">', '<script setup lang="ts">\nimport { applyPublished } from "../../data.mjs";');
hook("src/components/board/Board.vue", "newRank.buildRank();", "newRank.buildRank();\n  applyPublished(newRank, data.value);");
copy(join(source, "public/favicon.svg"), join(app, "dist-extra/favicon.svg"));
copy(resolve(process.argv[2], "LICENSE"), join(app, "dist-extra/LICENSE"));

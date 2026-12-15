import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const names = ["PROMPT.md", "SETUP.md", "UPGRADE.md", "README.md"];
const docs = Object.fromEntries(names.map((name) => [
  name,
  readFileSync(new URL(`../${name}`, import.meta.url), "utf8"),
]));

test("部署文档统一使用完整健康检查路径 /api/v1/health", () => {
  for (const [name, text] of Object.entries(docs)) {
    assert.match(text, /\/api\/v1\/health/, `${name} 应包含完整路径 /api/v1/health`);
    assert.doesNotMatch(text, /(?<!api\/v1)\/health/, `${name} 不应残留省略 /api/v1 前缀的路径`);
  }
});

test("部署文档版本与 MCP 工具数保持 2.0.4-Expressive / 2.0.4 / 18", () => {
  for (const [name, text] of Object.entries(docs)) {
    assert.ok(text.includes("2.0.4-Expressive"), `${name} 应包含发布版本 2.0.4-Expressive`);
    assert.ok(text.includes("2.0.4"), `${name} 应包含模板指纹 2.0.4`);
    assert.ok(!text.includes("2.0.5-Alpha"), `${name} 不应残留 2.0.5-Alpha`);
    assert.ok(!text.includes("2.0.4.1"), `${name} 不应残留 2.0.4.1`);
    assert.ok(text.includes("18 个工具"), `${name} 应包含 18 个工具`);
  }
});

// Compare native scopes over identical source spans, independent of theme colors.
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import hljs from "highlight.js/lib/core";
import rescript from "highlightjs-rescript";
import Prism from "prismjs";
import loadLanguages from "prismjs/components/index.js";
import { createHighlighter } from "shiki";

process.chdir(fileURLToPath(new URL(".", import.meta.url)));
loadLanguages(["rescript"]);
hljs.registerLanguage("rescript", rescript);
const shiki = await createHighlighter({ themes: ["github-light"], langs: ["rescript"] });
const compiler = process.env.RESCRIPT ?? "./node_modules/.bin/rescript";

function* flatten(node, scope = "plain") {
  if (typeof node === "string") {
    yield [scope, node];
  } else if (Array.isArray(node)) {
    for (const child of node) yield* flatten(child, scope);
  } else {
    // Prism tokens use type/content. highlight.js 11 emits scope/children.
    yield* flatten(node.content ?? node.children, node.type ?? node.scope ?? scope);
  }
}

function* textMate(source) {
  const { tokens } = shiki.codeToTokens(source, {
    lang: "rescript", theme: "github-light", includeExplanation: "scopeName",
  });
  for (const [index, line] of tokens.entries()) {
    if (index) yield ["plain", "\n"];
    for (const token of line) {
      for (const { scopes, content } of token.explanation) {
        const name = scopes.at(-1).scopeName;
        yield [name === "source.rescript" ? "plain" : name, content];
      }
    }
  }
}

function analyze(ext) {
  const source = readFileSync(`fixtures/Examples.${ext}`, "utf8");
  const run = (cmd, args) => execFileSync(cmd, args, { input: source, encoding: "utf8" });
  assert.equal(run(compiler, ["format", "--stdin", `.${ext}`]), source, "Unformatted fixture");
  const highlighted = hljs.highlight(source, { language: "rescript" });
  if (highlighted.errorRaised) throw highlighted.errorRaised;
  const streams = {
    Pygments: JSON.parse(run(process.env.PYTHON ?? "python3", ["-B", "-X", "utf8", "pygments_tokens.py"])),
    PrismJS: [...flatten(Prism.tokenize(source, Prism.languages.rescript))],
    Shiki: [...textMate(source)],
    "highlightjs-rescript": [...flatten(highlighted._emitter.rootNode)],
  };
  for (const [name, tokens] of Object.entries(streams)) {
    assert.equal(tokens.map(([, text]) => text).join(""), source, `${name} lost source text`);
  }
  return { source, streams };
}

// Scope boundaries vary between libraries. Collect every label overlapping the probe.
function scopes(tokens, start, end) {
  let offset = 0;
  const labels = [];
  for (const [scope, text] of tokens) {
    if (offset >= end) break;
    offset += text.length;
    if (offset > start && text && labels.at(-1) !== scope) labels.push(scope);
  }
  return labels.map(name => `\`${name}\``).join(" + ");
}

function row({ source, streams }, label, probe) {
  const start = source.indexOf(probe);
  assert.notEqual(start, -1, `Missing probe ${probe}`);
  const cells = Object.values(streams).map(tokens => scopes(tokens, start, start + probe.length));
  return `| ${label} · \`${probe}\` | ${cells.join(" | ")} |`;
}

const impl = analyze("res");
const intf = analyze("resi");
shiki.dispose();
const probes = [
  [impl, "Nested comment tail", "still_comment"],
  [impl, "After comment", "afterComment"],
  [impl, "Escaped identifier", '\\"switch"'],
  [impl, "Character", "'A'"],
  [impl, "Comment inside string", "not_comment"],
  [impl, "Named variant", "#green"],
  [impl, "Numeric variant", "#404"],
  [impl, "Binary", "0b1011"],
  [impl, "Digit separator", "1_000"],
  [impl, "Hexadecimal float", "0x1.fp2"],
  [impl, "Attribute", "@module"],
  [impl, "Template text", "Welcome"],
  [impl, "Interpolation", "if"],
  [impl, "JSX element", "section"],
  [impl, "JSX component", "Badge"],
  [impl, "Async function", "async"],
  [impl, "Pipe", "->"],
  [impl, "Comparison", "< 10"],
  [intf, "Interface doc", "Public interface"],
  [intf, "Type variable", "'item"],
  [intf, "Optional argument", "~active"],
  [intf, "Type argument", "option<string>"],
];
const result = [
  "| Source span | " + Object.keys(impl.streams).join(" | ") + " |",
  "| --- | --- | --- | --- | --- |",
  ...probes.map(args => row(...args)),
].join("\n");
if (process.argv.includes("--check")) {
  assert.ok(readFileSync("README.md", "utf8").includes(result + "\n"), "Re-run npm run compare and update the table");
} else {
  console.log(result);
}

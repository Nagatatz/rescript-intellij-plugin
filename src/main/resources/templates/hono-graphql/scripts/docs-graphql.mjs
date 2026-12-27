import { mkdir, readFile, writeFile } from "node:fs/promises"
import { assertValidSchema, buildSchema, parse, print, printSchema } from "graphql"

const source = await readFile(new URL("../src/schema.graphql", import.meta.url), "utf8")
const schema = buildSchema(source)
assertValidSchema(schema)

const sections = new Map()
for (const definition of parse(printSchema(schema)).definitions) {
  const kind = definition.kind.replace(/Definition$/, "").replace(/([a-z])([A-Z])/g, "$1 $2")
  if (!sections.has(kind)) sections.set(kind, [])
  const sdl = print(definition)
  const fence = "`".repeat(Math.max(3, ...Array.from(sdl.matchAll(/`+/g), m => m[0].length + 1)))
  sections.get(kind).push(`### ${definition.name?.value ?? "Schema"}\n\n${fence}graphql\n${sdl}\n${fence}`)
}
const body = Array.from(sections, ([kind, entries]) => `## ${kind}\n\n${entries.join("\n\n")}`)
const docs = new URL("../docs/", import.meta.url)
await mkdir(docs, { recursive: true })
await writeFile(new URL("schema.md", docs), "# GraphQL schema\n\n" + body.join("\n\n") + "\n")

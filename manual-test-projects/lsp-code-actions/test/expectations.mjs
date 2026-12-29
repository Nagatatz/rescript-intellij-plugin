import { range } from "./edits.mjs";

const missing = `switch d {
  | North => "up"
  | South => failwith("TODO")
  | East => failwith("TODO")
  | West => failwith("TODO")
  }`;

const inner = `module Inner = {
  let value = 42
  let double = x => x * 2
}`;

function unrelatedAction(uri, title, range, newText) {
  return {
    title, kind: "refactor.rewrite",
    edit: { documentChanges: [{ textDocument: { uri, version: null }, edits: [{ range, newText }] }] },
  };
}

// Positions refer to UTF-16 coordinates in the original #96 sources.
export const samples = [
  {
    id: "01", name: "simpleAddMissingCases", file: "01_missing_cases.res",
    at: range(6, 2),
    diagnostic: {
      severity: 2, code: 8, range: range(6, 2, 8, 3),
      message: "You forgot to handle a possible case here, for example: \n| South | East | West",
    },
    title: "Insert missing cases",
    edits: [{ range: range(6, 2, 8, 3), newText: missing }],
    after: ['switch d {\n  | North => "up"\n  }', missing],
  },
  {
    id: "02", name: "wrapInSome", file: "02_wrap_in_some.res",
    at: range(5, 12),
    diagnostic: {
      severity: 1, range: range(5, 12, 5, 14),
      message: "This has type: int\nBut this function argument is expecting: option<int>",
    },
    unavailable: "Argument mismatch uses 'is expecting', no Some action returned",
    alternatives: () => null,
  },
  {
    id: "03", name: "addUndefinedRecordFields", file: "03_record_missing_fields.res",
    at: range(5, 14),
    diagnostic: {
      severity: 1, range: range(5, 14, 5, 27),
      message: "Some required record fields are missing: age email.",
    },
    title: "Add missing record fields",
    edits: [{ range: range(5, 26), newText: ", age: %todo, email: %todo" }],
    after: ['let u: user = {name: "Ada"}', 'let u: user = {name: "Ada", age: %todo, email: %todo}'],
  },
  {
    id: "04", name: "simpleConversion", file: "04_simple_conversion.res",
    at: range(5, 14),
    diagnostic: {
      severity: 1, range: range(5, 14, 5, 18),
      message: "This has type: string\nBut this function argument is expecting: int\n\n" +
        "You can convert string to int with Int.fromString.",
    },
    title: "Convert string to int with Int.fromString",
    edits: [
      { range: range(5, 14), newText: "Int.fromString(" },
      { range: range(5, 18), newText: ")" },
    ],
    after: ['let _ = toInt("42")', 'let _ = toInt(Int.fromString("42"))'],
    partial: "The edit leaves option<int> where int is required",
  },
  {
    id: "05", name: "didYouMean", file: "05_did_you_mean.res",
    at: range(5, 8),
    diagnostic: {
      severity: 1, range: range(5, 8, 5, 14),
      message: "The value myValu can't be found\n\nHint: Did you mean myValue?",
    },
    title: "Replace with 'myValue'",
    edits: [{ range: range(5, 8, 5, 14), newText: "myValue" }],
    after: ["let _ = myValu", "let _ = myValue"],
  },
  {
    id: "06", name: "removeUnusedCode", file: "06_remove_unused.res",
    at: range(4, 4),
    unavailable: "reanalyze reports dead code, but the LSP offers only unrelated refactors",
    alternatives: (uri) => [
      unrelatedAction(uri, "Add type annotation", range(4, 18), ": unit => string"),
      unrelatedAction(uri, "Add Documentation template", range(4, 0, 4, 41),
        '/**\n\n*/\nlet unusedFunction = () => "never called"'),
    ],
  },
  {
    id: "07", name: "extractLocalModuleToFile", file: "07_extract_local_module.res",
    at: range(3, 7),
    title: 'Extract local module "Inner" to file "Inner.res"',
    edits: [{ range: range(3, 0, 6, 1), newText: "" }],
    create: { name: "Inner.res", text: "let value = 42\nlet double = x => x * 2\n" },
    after: [inner, ""],
    partial: "The source document is a bare path. Only an exact local path match is accepted",
  },
  {
    id: "08", name: "expandCatchAllPatterns", file: "08_expand_catch_all.res",
    at: range(8, 4),
    title: "Expand catch-all",
    edits: [{ range: range(8, 4, 8, 5), newText: "Green | Blue" }],
    after: ['| _ => "other"', '| Green | Blue => "other"'],
  },
  {
    id: "09", name: "applyUncurried", file: "09_apply_uncurried.res",
    at: range(7, 8),
    unavailable: "The uncurried call already compiles with ReScript 12 and has no dot diagnostic",
    alternatives: () => null,
  },
];

// Derived controls never contribute to the nine original results.
export const controls = [
  {
    id: "02c", name: "wrapInSome (pattern)", file: "02_wrap_in_some.res",
    prepare: (source) => source.replace("let _ = foo(42)",
      "let f = (x: option<int>) => switch x { | 42 => () | _ => () }"),
    at: range(5, 41),
    diagnostic: {
      severity: 1, range: range(5, 41, 5, 43),
      message: "This pattern matches values of type int\n" +
        "but a pattern was expected which matches values of type option<int>\n\n" +
        "The value you're pattern matching on here is wrapped in an option, " +
        "but you're trying to match on the actual value.\n" +
        "Wrap the highlighted pattern in Some() to make it work.",
    },
    title: "Wrap in option Some",
    edits: [
      { range: range(5, 41), newText: "Some(" },
      { range: range(5, 43), newText: ")" },
    ],
    after: ["| 42 => ()", "| Some(42) => ()"],
  },
  {
    id: "04i", name: "simpleConversion", file: "04_simple_conversion.res",
    prepare: (source) => source.replace('let _ = toInt("42")', "let _ = toInt(42.1)"),
    at: range(5, 14),
    diagnostic: {
      severity: 1, range: range(5, 14, 5, 18),
      message: "This has type: float\nBut this function argument is expecting: int\n\n" +
        "You can convert float to int with Float.toInt.\n" +
        "If this is a literal, try a number without a trailing dot (e.g. 20).",
    },
    title: "Convert float to int with Float.toInt",
    edits: [
      { range: range(5, 14), newText: "Float.toInt(" },
      { range: range(5, 18), newText: ")" },
    ],
    after: ["let _ = toInt(42.1)", "let _ = toInt(Float.toInt(42.1))"],
  },
];

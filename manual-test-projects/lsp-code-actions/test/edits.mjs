import assert from "node:assert/strict";

export function range(line, character, endLine = line, endCharacter = character) {
  return { start: { line, character }, end: { line: endLine, character: endCharacter } };
}

// ReScript sources here use LF and LSP's default UTF-16 positions.
function offset(text, { line, character }) {
  const lines = text.split("\n");
  assert.ok(Number.isInteger(line) && line >= 0 && line < lines.length, "Invalid line");
  assert.ok(Number.isInteger(character) && character >= 0 && character <= lines[line].length,
    "Invalid character");
  return lines.slice(0, line).reduce((sum, value) => sum + value.length + 1, character);
}

export function applyTextEdits(text, edits) {
  const spans = edits.map(({ range, newText }) => {
    const start = offset(text, range.start);
    const end = offset(text, range.end);
    assert.ok(start <= end, "Reversed range");
    assert.equal(typeof newText, "string");
    return { start, end, newText };
  });
  // Apply from right to left. Reverse ties too so inserts at the same
  // position end up in the order in which the server sent them.
  spans.reverse().sort((a, b) => b.start - a.start);
  let limit = text.length;
  for (const { start, end, newText } of spans) {
    assert.ok(end <= limit, "Overlapping edits");
    text = text.slice(0, start) + newText + text.slice(end);
    limit = start;
  }
  return text;
}

// Compare the complete WorkspaceEdit before using any of its text. Paths for
// filesystem operations come only from the fixture, never from the server.
export function checkedAction(actions, expected) {
  assert.ok(Array.isArray(actions), "No actions returned");
  const matching = actions.filter((action) => action.title === expected.title);
  assert.equal(matching.length, 1, "Expected exactly one matching action");
  const [action] = matching;
  assert.equal(action.kind, expected.kind);
  assert.equal(action.disabled, undefined);
  assert.equal(action.command, undefined);
  assert.deepEqual(action.edit, expected.edit);
  return action;
}

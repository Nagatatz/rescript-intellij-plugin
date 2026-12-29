// Label only the error on the inserted character and the subsequent clean snapshot.
// Some servers omit the optional version. If supplied it must be the latest didChange.
module.exports = function diagnosticEvent(snapshot, version, params, end) {
  if (params.version !== undefined && params.version !== version) return;
  if (snapshot === "broken" && params.diagnostics.some(d => d.severity === 1 &&
      d.range.start.line === 0 && d.range.end.line === 0 && d.range.start.character === end &&
      d.range.end.character === end + 1 && d.message.includes(")"))) {
    return "syntax error";
  }
  if (snapshot === "restored" && params.diagnostics.length === 0) return "cleared";
};

"""Read one fixture from stdin and emit the local lexer's token stream."""

import json
import sys
from pathlib import Path

from pygments.token import Error

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))
from pygments_rescript.lexer import RescriptLexer  # noqa: E402

tokens = []
for offset, kind, value in RescriptLexer().get_tokens_unprocessed(sys.stdin.read()):
    if kind in Error:
        raise ValueError(f"Unexpected {kind} at offset {offset}: {value!r}")
    tokens.append([str(kind).removeprefix("Token."), value])
json.dump(tokens, sys.stdout)

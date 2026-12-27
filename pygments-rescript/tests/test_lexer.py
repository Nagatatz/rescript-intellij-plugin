"""Regression tests for the ReScript lexical states and token boundaries."""

import pytest
from pygments.token import (
    Comment,
    Error,
    Keyword,
    Name,
    Number,
    Operator,
    Punctuation,
    String,
    Whitespace,
)

from pygments_rescript.lexer import RescriptLexer


def lex(source):
    """Check source offsets before removing whitespace for assertions."""
    result = []
    end = 0
    for offset, kind, text in RescriptLexer().get_tokens_unprocessed(source):
        assert offset == end
        assert text and source.startswith(text, offset)
        assert kind not in Error, (offset, text)
        end += len(text)
        if kind not in Whitespace:
            result.append((kind, text))
    assert end == len(source)
    return result


def values(tokens, category):
    return [text for kind, text in tokens if kind in category]


def test_interface():
    tokens = lex("type box<'item> = Box('item)\nlet first: array<'a> => option<'a>")
    assert values(tokens, Keyword.Declaration) == ["type"]
    assert values(tokens, Keyword.Type) == ["array", "option"]
    assert values(tokens, Name.Label) == ["'item", "'item", "'a", "'a"]
    assert values(tokens, Name.Class) == ["Box"]
    assert not values(tokens, Name.Tag)


def test_keyword_boundaries_and_quoted_identifiers():
    assert lex(r"""let let' = \"switch" + type_id + Some'""") == [
        (Keyword, "let"),
        (Name, "let'"),
        (Operator, "="),
        (Name, r'\"switch"'),
        (Operator, "+"),
        (Name, "type_id"),
        (Operator, "+"),
        (Name.Class, "Some'"),
    ]


def test_extensions_decorators_and_keywords():
    tokens = lex(
        "@@jsxConfig({version: 4})\n@react.component\n"
        'let make = async () => { let? x = await load()\n%raw("x") }'
    )
    assert values(tokens, Name.Decorator) == ["@@jsxConfig", "@react.component", "%raw"]
    assert values(tokens, Keyword) == ["let", "async", "let?", "await"]


def test_nested_comments_and_string_contents():
    comment = '/* outer /* inner */ " */'
    tokens = lex(comment + '\r\nlet label = "// /* */" // end')
    assert "".join(values(tokens, Comment.Multiline)) == comment
    assert values(tokens, Comment.Single) == ["// end"]
    assert values(tokens, Keyword) == ["let"]
    assert "".join(values(tokens, String.Double)) == '"// /* */"'


@pytest.mark.parametrize(
    "char", ["'a'", "'字'", r"'\n'", r"'\''", r"'\u007A'", r"'\u{1f600}'", r"'\x41'"]
)
def test_character_literal_before_type_variable(char):
    assert lex(char + " 'a") == [(String.Char, char), (Name.Label, "'a")]


def test_polymorphic_variants():
    assert values(lex('[#green | #Ok | #404 | #"aria-hidden"]'), Name.Constant) == [
        "#green",
        "#Ok",
        "#404",
        '#"aria-hidden"',
    ]


def test_numbers_and_range_operator():
    assert lex("1_234 42n 0xFF 0o17 0b10_01 0x1.fp3 0x1.f 1. 3.14e-5 1E9 0..3") == [
        (Number.Integer, "1_234"),
        (Number.Integer, "42n"),
        (Number.Hex, "0xFF"),
        (Number.Oct, "0o17"),
        (Number.Bin, "0b10_01"),
        (Number.Float, "0x1.fp3"),
        (Number.Float, "0x1.f"),
        (Number.Float, "1."),
        (Number.Float, "3.14e-5"),
        (Number.Float, "1E9"),
        (Number.Integer, "0"),
        (Operator, ".."),
        (Number.Integer, "3"),
    ]


def test_nested_interpolation_and_escaped_dollar():
    tokens = lex(
        r"let html = tag`\${literal} ${if active { `nested ${name}` } "
        r'else { /* } */ render({text: "}"}) }} done`'
    )
    assert values(tokens, String.Interpol) == ["${", "${", "}", "}"]
    assert values(tokens, String.Escape) == [r"\$"]
    assert values(tokens, Keyword) == ["let", "if", "else"]
    assert values(tokens, Punctuation).count("}") == 3
    assert tokens[-2:] == [(String.Backtick, " done"), (String.Backtick, "`")]


def test_jsx_and_nested_attribute_values():
    tokens = lex(
        '<><section id="x"><UI.Button disabled={if n > 0 {true} else {false}} '
        "label={`n = ${label}`} /></section></>"
    )
    assert values(tokens, Name.Tag) == ["section", "UI.Button", "section"]
    assert values(tokens, Name.Attribute) == ["id", "disabled", "label"]
    assert values(tokens, Keyword.Constant) == ["true", "false"]
    assert values(tokens, String.Interpol) == ["${", "}"]
    assert values(tokens, Operator).count(">") == 1
    assert values(tokens, Punctuation)[-3:] == ["</", ">", "</>"]


def test_generic_types_and_comparisons_are_not_tags():
    tokens = lex(
        "let items: array<option<User.t>>\n"
        "let ok = n <limit && get(n) <Max.value && n /* note */ <high\n"
        "let view = <div />"
    )
    assert values(tokens, Name.Tag) == ["div"]
    assert values(tokens, Operator).count("<") == 5


def test_jsx_shorthand_and_quoted_props():
    tokens = lex(
        r'<Widget foo ?bar name=user \"data-test-id"="id" aria-label="label" />'
    )
    assert values(tokens, Name.Attribute) == [
        "foo",
        "bar",
        "name",
        r'\"data-test-id"',
        "aria-label",
    ]
    assert (Name, "user") in tokens


def test_extension_and_remainder():
    tokens = lex('let size = %raw("n")\nlet pos = size%width')
    assert values(tokens, Name.Decorator) == ["%raw"]
    assert values(tokens, Operator) == ["=", "=", "%"]


def test_regex_and_division():
    pattern = r"/[a/b]+\/foo/gi"
    tokens = lex(f"let check = {pattern}\nlet avg = total / n / 2")
    assert values(tokens, String.Regex) == [pattern]
    assert values(tokens, Operator) == ["=", "=", "/", "/"]


@pytest.mark.parametrize(
    "source", ["", "/* /* ...", '"trailing\\', "`a ${{", "<div a={"]
)
def test_round_trip_partial_input(source):
    lex(source)

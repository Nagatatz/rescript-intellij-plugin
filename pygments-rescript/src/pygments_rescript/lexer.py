"""Pygments lexer for ReScript implementations and interfaces."""

from typing import ClassVar

from pygments.lexer import RegexLexer, bygroups, default, include, words
from pygments.token import (
    Comment,
    Keyword,
    Name,
    Number,
    Operator,
    Punctuation,
    String,
    Whitespace,
)

__all__ = ["RescriptLexer"]


class RescriptLexer(RegexLexer):
    """Highlight ReScript, including JSX and interpolated templates."""

    name = "ReScript"
    url = "https://rescript-lang.org/"
    aliases: ClassVar = ["rescript", "res", "resi"]
    filenames: ClassVar = ["*.res", "*.resi"]
    mimetypes: ClassVar = ["text/x-rescript"]

    # An apostrophe is an identifier character. A word boundary would split let'.
    _tail = r"[a-zA-Z0-9_']"
    _ident = r"[a-zA-Z_]" + _tail + "*"
    _path = _ident + r"(?:\." + _ident + r")*"
    _boundary = "(?!" + _tail + ")"
    _quoted = r'\\"[^"\r\n]+"'
    _prop = _ident + r"(?:-" + _ident + r")*|" + _quoted
    _keywords = (
        "and",
        "as",
        "assert",
        "async",
        "await",
        "catch",
        "constraint",
        "downto",
        "else",
        "exception",
        "external",
        "for",
        "if",
        "in",
        "include",
        "lazy",
        "let",
        "module",
        "mutable",
        "of",
        "open",
        "private",
        "rec",
        "switch",
        "throw",
        "to",
        "try",
        "unpack",
        "when",
        "while",
        "with",
    )
    _types = (
        "array",
        "bigint",
        "bool",
        "char",
        "dict",
        "float",
        "int",
        "list",
        "option",
        "ref",
        "result",
        "string",
        "unit",
    )
    _escape = (
        r"\\(?:u\{[\da-fA-F]+\}|u[\da-fA-F]{4}|x[\da-fA-F]{2}|o[0-3][0-7]{2}"
        r"|[0-9]{3}|\r\n|[\s\S])"
    )

    tokens: ClassVar = {
        "root": [
            (r"\s+", Whitespace),
            (r"//[^\r\n]*", Comment.Single),
            (r"/\*", Comment.Multiline, "comment"),
            (r"(?:@@?|%%?)" + _path, Name.Decorator),
            ('"', String.Double, ("after-value", "string")),
            (r"`", String.Backtick, ("after-value", "template")),
            # Character literals and type variables share their opening quote.
            (r"'(?:" + _escape + r"|[^\\'\r\n])'", String.Char, "after-value"),
            (r"'(?:" + _ident + "|" + _quoted + ")", Name.Label, "after-value"),
            (_quoted, Name, "after-value"),
            (
                r"#(?:" + _ident + r'|[0-9][0-9_]*|"(?:[^"\\]|\\.)*")',
                Name.Constant,
                "after-value",
            ),
            include("numbers"),
            (r"let\?", Keyword),
            (words(("type",), suffix=_boundary), Keyword.Declaration),
            (words(_keywords, suffix=_boundary), Keyword),
            (
                words(("true", "false", "None", "Some"), suffix=_boundary),
                Keyword.Constant,
                "after-value",
            ),
            (words(_types, suffix=_boundary), Keyword.Type, "after-value"),
            (
                words(
                    ("mod", "land", "lor", "lxor", "lsl", "lsr", "asr"),
                    suffix=_boundary,
                ),
                Operator.Word,
            ),
            (r"[A-Z]" + _tail + "*", Name.Class, "after-value"),
            (_ident, Name, "after-value"),
            (
                r"(</)(" + _path + r")(\s*)(>)",
                bygroups(Punctuation, Name.Tag, Whitespace, Punctuation),
            ),
            (r"</?>", Punctuation),
            (r"(<)(" + _path + r")(?=[\s/>])", bygroups(Punctuation, Name.Tag), "jsx"),
            # A slash inside a character class does not close a regex.
            (
                r"/(?:[^/\\\[\r\n]|\\.|\[(?:[^\]\\\r\n]|\\.)*\])+/[dgimsuvy]*",
                String.Regex,
                "after-value",
            ),
            (r"\.\.\.?|===|!==|&&&|\|\|\||\^\^\^|~~~|>>>", Operator),
            (
                r"==|!=|<=|>=|=>|->|<-|\|>|::|\+\+|\|\||&&|##|#=|:=|:>|<<|>>|\*\*|\+=",
                Operator,
            ),
            (r"[+\-*/%]\.|[+\-*/%<>=!|&~^?@#]", Operator),
            (r"\{", Punctuation, "braces"),
            (r"[])]", Punctuation, "after-value"),
            (r"[\[(};,.:'\\]", Punctuation),
        ],
        # After a value, '<', '/' and '%' are operators. In expression
        # position they can introduce JSX, regex literals or extensions.
        "after-value": [
            (r"[ \t]+", Whitespace),
            (r"/\*", Comment.Multiline, "comment"),
            (r"<(?=[A-Za-z_])|/(?![/*>])\.?|%(?!%)\.?", Operator, "#pop"),
            default("#pop"),
        ],
        "numbers": [
            (
                (
                    r"0[xX][\da-fA-F][\da-fA-F_]*"
                    r"(?:\.(?!\.)[\da-fA-F_]*(?:[pP][+-]?[0-9][0-9_]*)?"
                    r"|[pP][+-]?[0-9][0-9_]*)[g-zG-Z]?"
                ),
                Number.Float,
                "after-value",
            ),
            (r"0[xX][\da-fA-F][\da-fA-F_]*[g-zG-Z]?", Number.Hex, "after-value"),
            (r"0[oO][0-7][0-7_]*[g-zG-Z]?", Number.Oct, "after-value"),
            (r"0[bB][01][01_]*[g-zG-Z]?", Number.Bin, "after-value"),
            (
                (
                    r"[0-9][0-9_]*(?:\.(?!\.)[0-9_]*(?:[eE][+-]?[0-9][0-9_]*)?"
                    r"|[eE][+-]?[0-9][0-9_]*)[g-zG-Z]?"
                ),
                Number.Float,
                "after-value",
            ),
            (r"[0-9][0-9_]*[g-zG-Z]?", Number.Integer, "after-value"),
        ],
        "comment": [
            (r"[^/*]+", Comment.Multiline),
            (r"/\*", Comment.Multiline, "#push"),
            (r"\*/", Comment.Multiline, "#pop"),
            (r"[/*]", Comment.Multiline),
        ],
        "string": [
            (r'"', String.Double, "#pop"),
            (_escape, String.Escape),
            (r'[^"\\]+', String.Double),
            (r"\\", String.Double),
        ],
        "template": [
            (r"`", String.Backtick, "#pop"),
            (r"\$\{", String.Interpol, "interpolation"),
            (_escape, String.Escape),
            (r"[^`\\$]+|[$\\]", String.Backtick),
        ],
        # Nested record and block braces must close before the surrounding
        # interpolation or JSX attribute can end.
        "interpolation": [
            (r"\}", String.Interpol, "#pop"),
            include("root"),
        ],
        "braces": [
            (r"\}", Punctuation, "#pop"),
            include("root"),
        ],
        "jsx": [
            (r"/?>", Punctuation, "#pop"),
            # Shorthand props, including ?prop, start after whitespace.
            (r"(?<!\S)(\??)(" + _prop + ")", bygroups(Operator, Name.Attribute)),
            include("root"),
        ],
    }

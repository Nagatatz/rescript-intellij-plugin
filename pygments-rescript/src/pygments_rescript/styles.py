"""Palettes derived from Nagatatz/rescript-intellij-plugin's ReScript color schemes."""

from pygments.style import Style
from pygments.token import (
    Whitespace,
    Comment,
    Keyword,
    Operator,
    Name,
    String,
    Number,
    Punctuation,
    Error,
)


class RescriptDarculaStyle(Style):
    """Pygments style matching the ReScript IntelliJ Plugin Darcula theme."""

    name = "rescript-darcula"
    background_color = "#282c34"
    highlight_color = "#3e4451"

    styles = {
        Whitespace: "",
        Comment: "italic #5c6370",
        Comment.Single: "italic #5c6370",
        Comment.Multiline: "italic #5c6370",
        Keyword: "bold #c678dd",
        Operator: "#56B6C2",
        Operator.Word: "bold #c678dd",
        Name: "#abb2bf",
        Name.Class: "#61AFEF",
        Name.Tag: "bold #61AFEF",
        Name.Attribute: "#E5C07B",
        Name.Builtin: "#e5c07b",
        Name.Decorator: "#BBB529",
        Name.Label: "#C678DD",
        Name.Constant: "#D19A66",
        String: "#98c379",
        String.Double: "#98c379",
        String.Backtick: "#98c379",
        String.Char: "#98c379",
        String.Escape: "#d19a66",
        String.Interpol: "#c678dd",
        Number: "#6897BB",
        Number.Integer: "#6897BB",
        Number.Float: "#6897BB",
        Number.Hex: "#6897BB",
        Number.Oct: "#6897BB",
        Number.Bin: "#6897BB",
        Punctuation: "#abb2bf",
        Error: "#e06c75",
    }


class RescriptDefaultStyle(Style):
    """Pygments style matching the ReScript IntelliJ Plugin Default (light) theme."""

    name = "rescript-default"
    background_color = "#ffffff"
    highlight_color = "#e8e8e8"

    styles = {
        Whitespace: "",
        Comment: "italic #767676",
        Comment.Single: "italic #767676",
        Comment.Multiline: "italic #767676",
        Keyword: "bold #000080",
        Operator: "#666666",
        Operator.Word: "bold #000080",
        Name: "#000000",
        Name.Class: "#000080",
        Name.Tag: "bold #000080",
        Name.Attribute: "#795E26",
        Name.Builtin: "#000080",
        Name.Decorator: "#808000",
        Name.Label: "#800080",
        Name.Constant: "#008080",
        String: "#008000",
        String.Double: "#008000",
        String.Backtick: "#008000",
        String.Char: "#008000",
        String.Escape: "#000080",
        String.Interpol: "#000080",
        Number: "#0000FF",
        Number.Integer: "#0000FF",
        Number.Float: "#0000FF",
        Number.Hex: "#0000FF",
        Number.Oct: "#0000FF",
        Number.Bin: "#0000FF",
        Punctuation: "#000000",
        Error: "#ff0000",
    }

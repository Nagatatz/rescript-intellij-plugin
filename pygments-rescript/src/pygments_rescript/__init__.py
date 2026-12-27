"""ReScript syntax highlighting for Pygments."""

from .lexer import RescriptLexer
from .styles import RescriptDarculaStyle, RescriptDefaultStyle

__all__ = ["RescriptLexer", "RescriptDarculaStyle", "RescriptDefaultStyle"]

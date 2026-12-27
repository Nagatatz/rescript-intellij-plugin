# ReScript for Pygments

Highlight ReScript source files, interfaces and documentation snippets with Pygments. The package registers a lexer and two optional color themes. It runs without Node.js, an IDE or a language server.

## Install and use

From a checkout of this project, run:

```sh
python -m pip install .
pygmentize -l rescript -f terminal256 -O style=rescript-darcula Example.res
pygmentize -f html -O full,style=rescript-default -o Example.html Example.resi
```

The lexer recognizes `.res` and `.resi` files and the language aliases `rescript`, `res` and `resi`. Select `rescript` explicitly if a different file format shares the extension.

In Sphinx, install the package into the environment that runs the documentation build. Remove any local extension that overrides the same aliases. No changes to the extensions list are required. Use a `.. code-block:: rescript` directive or a MyST fenced block. Optional settings in `conf.py`:

```python
pygments_style = "rescript-default"
pygments_dark_style = "rescript-darcula"
```

For Python consumers:

```python
from pygments import highlight
from pygments.formatters import HtmlFormatter
from pygments.lexers import get_lexer_by_name

html = highlight("let answer = Some(42)", get_lexer_by_name("rescript"),
                 HtmlFormatter(style="rescript-default"))
```

## Scope and testing

This is a lexical highlighter. Use the ReScript compiler for syntax, scope and type diagnostics. In particular, uppercase names can denote modules or constructors. The lexer does not resolve symbols.

```sh
python -m pip install -e '.[test]'
python -m pytest
```

The lexer draws on the MIT-licensed [rescript-tauri extension](https://github.com/Nagatatz/rescript-tauri/blob/938d356d8c0e7702666bf778af749f6965526612/sphinx-docs/_ext/rescript_lexer.py) and the [ReScript IntelliJ plugin](https://github.com/Nagatatz/rescript-intellij-plugin). The light and dark styles derive from that plugin’s color schemes. This is a community project.

See the [syntax comparison](comparison/README.md) for reproducible checks against the ReScript formatter, Prism, Shiki and highlight.js. The comparison tools are separate from the Python package.

"""Exercise lookup from installed entry points without manual lexer registration."""

import os
import subprocess
import sys

import pytest
from pygments.lexers import get_lexer_by_name, get_lexer_for_filename
from pygments.styles import get_style_by_name


@pytest.mark.parametrize("alias", ["rescript", "res", "resi"])
def test_alias(alias):
    assert type(get_lexer_by_name(alias)).__module__ == "pygments_rescript.lexer"


@pytest.mark.parametrize("suffix", ["res", "resi"])
def test_extension(suffix):
    assert (
        type(get_lexer_for_filename("Main." + suffix)).__module__
        == "pygments_rescript.lexer"
    )


@pytest.mark.parametrize("name", ["rescript-default", "rescript-darcula"])
def test_theme(name):
    assert get_style_by_name(name).name == name


def test_sphinx(tmp_path):
    pytest.importorskip("sphinx")
    (tmp_path / "conf.py").write_text(
        "project = 'demo'\npygments_style = 'rescript-default'\n"
        "pygments_dark_style = 'rescript-darcula'\n",
        encoding="utf-8",
    )
    (tmp_path / "index.rst").write_text(
        "Demo\n====\n\n.. code-block:: rescript\n\n    let answer = Some(42)\n",
        encoding="utf-8",
    )
    target = tmp_path / "html"
    subprocess.run(
        [
            sys.executable,
            "-m",
            "sphinx",
            "-W",
            "-b",
            "html",
            str(tmp_path),
            str(target),
        ],
        env={**os.environ, "PYTHONNOUSERSITE": "1"},
        check=True,
    )
    html = (target / "index.html").read_text(encoding="utf-8")
    assert 'class="highlight-rescript' in html
    assert ">let</span>" in html

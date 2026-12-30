"""Install the built ZIP and a test-only driver in a fresh Linux IDEA sandbox."""

import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import zipfile

HERE = Path(__file__).resolve().parent


def prepare(root, distribution, driver, actions=None):
    with zipfile.ZipFile(distribution) as archive:
        archive.extractall(root / "plugins")
    with zipfile.ZipFile(driver) as jar:
        if jar.read("META-INF/plugin.xml") != (HERE / "resources/META-INF/plugin.xml").read_bytes():
            raise RuntimeError("Test driver descriptor was replaced during packaging")
    companion = root / "plugins/driver/lib"
    companion.mkdir(parents=True)
    shutil.copy(driver, companion)
    project = root / "fixture"
    if actions:
        project.mkdir()
        for name in ("package.json", "package-lock.json"):
            shutil.copy(actions / name, project)
        shutil.copy(HERE / "actions.cjs", project)
    else:
        shutil.copytree(HERE / "fixture", project,
                        ignore=shutil.ignore_patterns("node_modules", ".idea", "lib", "*.res.js"))
    subprocess.run(["npm", "ci", "--ignore-scripts", "--prefer-offline", "--no-audit", "--no-fund",
                    "--include=dev", "--include=optional"],
                   cwd=project, check=True, timeout=180)
    for name, expected in [("rescript", "12.2.0"), ("@rescript/language-server", "1.72.0")]:
        version = json.loads((project / "node_modules" / name / "package.json").read_text())["version"]
        if version != expected:
            raise RuntimeError(f"Unexpected {name} version {version}")
    # Replace the temporary npm symlink, leaving the installed server untouched.
    proxy = project / "trace.cjs"
    shutil.copy(HERE / "trace.cjs", proxy)
    shutil.copy(HERE / "diagnostics.cjs", project)
    proxy.chmod(0o755)
    binary = project / "node_modules/.bin/rescript-language-server"
    binary.unlink()
    binary.symlink_to(proxy)
    return project


def build(project):
    subprocess.run(["node_modules/.bin/rescript", "build"], cwd=project, check=True, timeout=60)
    subprocess.run(["node", "--input-type=module", "-e",
                    "import {answer} from './src/Main.res.js'; if (answer !== 42) process.exit(1)"],
                   cwd=project, check=True, timeout=20)


def launch(ide, root, project):
    home = root / "home"
    home.mkdir()
    # Avoid first-run import and onboarding in this disposable configuration only.
    (root / "config/options").mkdir(parents=True)
    vm = root / "idea.vmoptions"
    vm.write_text(f"""-Xmx1536m
-XX:ActiveProcessorCount=2
-Duser.home={home}
-Didea.config.path={root}/config
-Didea.system.path={root}/system
-Didea.plugins.path={root}/plugins
-Didea.log.path={root}/log
-Drescript.test.root={root}
-Didea.trust.all.projects=true
-Didea.initially.ask.config=never
-Djb.privacy.policy.text=<!--999.999-->
-Djb.consents.confirmation.enabled=false
-Dide.no.platform.update=true
-Dide.experimental.ui.onboarding=false
-Dide.show.tips.on.startup.default.value=false
-Dide.browser.jcef.enabled=false
-Dawt.toolkit.name=XToolkit
""")
    # Use the real Node binary even when the caller uses a home-relative version manager.
    node = Path(subprocess.check_output(["node", "-p", "process.execPath"], text=True).strip())
    env = dict(HOME=str(home), PATH=f"{node.parent}:/usr/bin:/bin",
               IDEA_VM_OPTIONS=str(vm), IDEA_JDK=str(ide / "jbr"), LANG="C.UTF-8")
    with (root / "console.log").open("wb") as log:
        process = subprocess.Popen([ide / "bin/idea.sh", project], cwd=root, env={
            **env, "DISPLAY": os.environ["DISPLAY"], "XAUTHORITY": os.environ["XAUTHORITY"],
        }, stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
        try:
            deadline = time.monotonic() + 360
            while not (root / "result").is_file():
                if process.poll() is not None:
                    raise RuntimeError(f"IDE stopped before completing the test ({process.returncode})")
                if time.monotonic() > deadline:
                    raise TimeoutError("IDE failed to finish in six minutes")
                time.sleep(0.5)
            if (root / "result").read_text() != "PASS":
                raise RuntimeError("IDE assertion failed")
        finally:
            # Stop only this run's session, including the server, also on timeout.
            try:
                os.killpg(process.pid, signal.SIGTERM)
                process.wait(timeout=15)
            except ProcessLookupError:
                pass
            except subprocess.TimeoutExpired:
                os.killpg(process.pid, signal.SIGKILL)
                process.wait()


def verify_trace(lines):
    """Reject missing interactions, including diagnostics cleared only before the edit."""
    if "unexpected edit" in lines:
        raise RuntimeError("Unexpected Main.res document change")
    events = iter(lines)
    for expected in (
        "opened", "broken", "syntax error", "restored", "cleared", "prefix",
        "completion", "definition", "library opened", "annotation",
    ):
        if expected not in events:
            raise RuntimeError(f"Missing ordered LSP event: {expected}")


def collect(root, report):
    """Only keep fixture events and bounded diagnostics from this run."""
    for name in ("steps.log", "lsp.log"):
        if (root / name).exists():
            text = (root / name).read_text()[-8192:]
            (report / name).write_text(text)
            print(text)
    for source, dest in (("log/idea.log", "idea.log"), ("failure", "failure.log")):
        path = root / source
        if not path.exists():
            continue
        # Never upload raw JVM arguments, environment, project content or LSP payloads.
        with path.open(errors="replace") as log:
            matches = []
            for line in log:
                if "Starting ReScript Language Server from:" in line:
                    matches.append("Starting ReScript Language Server")
                elif match := re.search(r"BeforeFileOpenLoggerListener - fileOpened (0[1-9]_[a-z_]+\.res)$", line):
                    matches.append("fileOpened " + match[1])
                elif match := re.search(r"\bat (com\.rescript\.[\w.$]+\([\w.:]+\))", line):
                    matches.append(match[1])
                elif match := re.match(r"(?:Caused by: )?([a-zA-Z][\w.$]+(?:Exception|Error)):", line):
                    matches.append(match[1])
        (report / dest).write_text("\n".join(matches[-100:])[-8192:])


def verify_extraction_log(root, project):
    """Check the exact rejected source path without copying the user's log or paths."""
    source = project / "07/src/07/07_extract_local_module.res"
    expected = ["LspClientDescriptor - Unexpected URI scheme", "LspIntentionAction - File not found"]
    with (root / "log/idea.log").open(errors="replace") as log:
        for message in expected:
            if not any(line.rstrip().endswith(f"{message}: {source}") for line in log):
                raise RuntimeError(f"07 missing IDEA evidence: {message}")
            with (root / "steps.log").open("a") as steps:
                print(f"07 {message} (original file)", file=steps)


def run_actions(ide, root, project, actions):
    def cases(phase):
        subprocess.run(["node", "test/ide.mjs", phase, project], cwd=actions,
                       check=True, timeout=180)

    cases("prepare")
    launch(ide, root, project)
    verify_extraction_log(root, project)
    cases("verify")


def main(ide, distribution, driver, report, actions=None):
    report.mkdir(parents=True, exist_ok=True)
    for name in ("steps.log", "lsp.log", "idea.log", "failure.log"):
        (report / name).unlink(missing_ok=True)
    info = json.loads((ide / "product-info.json").read_text())
    node = subprocess.check_output(["node", "--version"], text=True).strip()
    with tempfile.TemporaryDirectory(prefix="rescript-ide-") as directory:
        root = Path(directory).resolve()
        steps = root / "steps.log"

        def step(message):
            with steps.open("a") as log:
                print(message, file=log)

        try:
            step(f"IDEA {info['version']} {info['buildNumber']} Node {node}")
            step(f"{distribution.name} sha256={hashlib.sha256(distribution.read_bytes()).hexdigest()}")
            project = prepare(root, distribution, driver, actions)
            if actions:
                step("ReScript 12.2.0 LSP 1.72.0 code actions")
                run_actions(ide, root, project, actions)
                step("PASS code actions")
                return
            build(project)
            step("ReScript 12.2.0 LSP 1.72.0 baseline answer=42")
            launch(ide, root, project)
            verify_trace((root / "lsp.log").read_text().splitlines())
            if (project / "src/Main.res").read_bytes() != (HERE / "fixture/src/Main.res").read_bytes():
                raise RuntimeError("Completion did not restore the saved Main.res")
            expected = "let answerFromLibrary: int = 42\nlet answerFromElsewhere = 0\n"
            if (project / "src/Library.res").read_text() != expected:
                raise RuntimeError("Saved Library.res did not contain the intended annotation")
            build(project)
            step("PASS rebuilt answer=42")
        finally:
            collect(root, report)


if __name__ == "__main__":
    # Let launch() reap its process group when Gradle cancels the task.
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(143))
    main(*map(Path, sys.argv[1:]))

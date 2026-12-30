#!/usr/bin/env python3
"""Hygiene checks for GitHub Actions workflows (ci-workflow-tooling).

Usage: workflow_hygiene.py <check> <workflow-or-directory>...

Checks:
  pins      every external `uses:` is pinned by a full SHA with a `# vX.Y.Z`
            comment; one SHA carries one comment; one major version per action;
            runs `forms` first
  forms     rejects the YAML forms the line parser cannot read: a job with an
            inline value (flow mapping), a flow collection as a sequence item
            or as the value of a key the checks read, an anchor, alias or merge
            key, a quoted `jobs`, `steps`, `runs-on`, `timeout-minutes`, `run`,
            `uses`, `with` or `script` key, a key followed by spaces before
            `:` (`run :`), a job key indented differently from the first key
            of its job, and a `run:`/`script:` scalar that is not a `|`/`>`
            block yet continues on the next lines; the text lines of a
            `run:`/`script:` block are script, not YAML, and are not read
  inputs    no expression reading `inputs` (or `github.event.inputs`) inside a
            `run:` block or a `script:` parameter; runs `forms` first
  timeouts  every job with `runs-on:` declares `timeout-minutes`; runs `forms`
            first; the keys of a job are read at the indentation of its
            first key
  runners   benchmark and performance qualification jobs use versioned images
  credentials  every `actions/checkout` step sets `persist-credentials: false`
            under `with:`; runs `forms` first
  contexts  inside a `run:` block or a `script:` parameter, only the expressions
            of an allow list (`github.event_name`, `github.sha`,
            `github.run_id`, `runner.*`, `matrix.*`, `env.*`, `inputs.*`, read
            after normalising spaces and the `['name']` notation) are
            interpolated; any other context, function or operator goes through
            `env:`; runs `forms` first
  toolchain the required Linux gates (`linux-reactor` of ci.yml, `build-sbom`
            of osv-scanner.yml) run on an `ubuntu-NN.NN` image and an exact
            `java-version` equal to the one of `windows-gate`; runs `forms` first
  paths     the `paths:` filters of the gates built with the Maven wrapper list
            the wrapper, its integrity anchor and its verifiers (and `LICENSE`
            for the Docker image), and hold no
            pattern whose first literal segment is not tracked by Git (exit 2
            outside a Git repository); runs `forms` first
  upstream  (network) every external pin is the commit of the upstream tag
            named by its version comment, annotated tags dereferenced
  java-runtime  [--root <dir>] every Java 21 `java-version` equals
            `java.setup-java.version` of config/tool-integrity.properties; every
            `actions/setup-java` step declares a literal `java-version`; the last
            stage of both Dockerfiles starts from the same `eclipse-temurin`
            image, digest included, whose tag names `java.runtime.version`;
            runs `forms` first
  java-upstream [--root <dir>] [--recorded <file>] (network) the declared Java
            is the latest Temurin 21 published by Adoptium; exit 2 when the
            source is unavailable or unreadable

A directory argument covers its `*.yml`/`*.yaml` files and the composite
actions `action.yml` in its subdirectories, at any depth (`.github/actions`).

The parser is line based on purpose: it needs no third-party YAML library and
only reads the subset of YAML the repository workflows use (block mappings, one
key per line). The forms it cannot read fail the `forms` check instead of
passing silently; a runner value followed by a comment is rejected by the
runners check.
"""
from __future__ import annotations

import http.client
import json
import os
import re
import subprocess
import sys
import urllib.request
from pathlib import Path

USES = re.compile(r"^\s*(?:-\s+)?uses:\s*['\"]?(?P<ref>[^'\"\s#]+)['\"]?\s*(?:#\s*(?P<comment>.*?))?\s*$")
PINNED = re.compile(r"^(?P<action>[\w.-]+/[\w.-]+(?:/[^@\s]+)?)@(?P<sha>[0-9a-f]{40})$")
VERSION_COMMENT = re.compile(r"^v(?P<major>\d+)(?:\.\d+){0,2}$")
RUN = re.compile(r"^(?P<indent>\s*)(?P<dash>-\s+)?(?P<key>run|script):\s*(?P<value>.*)$")
QUOTED_KEY = re.compile(
    r"^\s*(?:-\s+)?(['\"])(?P<key>jobs|steps|runs-on|timeout-minutes|run|uses|with|script)\1\s*:"
)
EMPTY_VALUE = re.compile(r"^\s*(?:#.*)?$")
EXPRESSION = re.compile(r"\$\{\{(?P<body>.*?)(?:\}\}|$)")
INPUTS_WORD = re.compile(r"\binputs\b")
# Anchor, alias or merge key: the value is defined elsewhere in the file.
ALIAS = re.compile(r"^\s*(?:-\s+(?:[\w\"'-]+:\s+)?|[\w\"'-]+:\s+)[&*][\w-]+|^\s*(?:-\s+)?<<\s*:")
# Flow collection as a sequence item, or as the value of a key the checks read.
FLOW = re.compile(
    r"^\s*-\s+[\[{]|^\s*(?:-\s+)?(?:jobs|steps|with|env|run|uses|script|runs-on|timeout-minutes):\s*[\[{]"
)
TOP_LEVEL_KEY = re.compile(r"^[A-Za-z_][\w-]*:")
KEY = re.compile(r"^(?P<indent> *)(?P<key>[A-Za-z_][\w-]*):(?:\s|$)")
MAPPING_KEY = re.compile(r"^\s*[A-Za-z_][\w-]*:(?:\s|$)")
# A key followed by spaces before ':' (`run :`): valid YAML the other patterns do not read.
SPACED_KEY = re.compile(r"^\s*(?:-\s+)?[A-Za-z_][\w-]*\s+:(?:\s|$)")

# Benchmark and performance qualification jobs measured against budgets.
PINNED_RUNNER_JOBS = {
    "scale-benchmark.yml": ("benchmark",),
    "lucene-lifecycle-benchmark.yml": ("benchmark",),
    "scanner-corpus-benchmark.yml": ("benchmark",),
    "redaction-throughput-benchmark.yml": ("benchmark",),
    "indexing-heap-benchmark.yml": ("benchmark",),
    "git-context-cache-qualification.yml": ("benchmark",),
    "runtime-flags-qualification.yml": ("scale-comparison",),
    "measurement-tools.yml": ("minos-replay", "index-baselines"),
    "search-quality.yml": ("search-quality",),
    "semantic-search-qualification.yml": ("semantic-diagnostics",),
}
VERSIONED_RUNNER = re.compile(r"^(?:ubuntu-\d{2}\.\d{2}|windows-\d{4}|macos-\d+)$")


def workflow_files(arguments: list[str]) -> list[Path]:
    files: list[Path] = []
    for argument in arguments:
        path = Path(argument)
        if not path.exists():
            raise SystemExit(f"workflow hygiene: {argument} does not exist")
        if path.is_dir():
            files.extend(sorted(p for p in path.iterdir() if p.is_file() and p.suffix in (".yml", ".yaml")))
            files.extend(
                sorted(p for p in path.rglob("action.y*ml") if p.parent != path and p.suffix in (".yml", ".yaml"))
            )
        else:
            files.append(path)
    return files


def lines_of(path: Path) -> list[str]:
    return path.read_text(encoding="utf-8").splitlines()


def external_pins(files: list[Path]):
    """Yield (location, action, sha, comment) for each external `uses:`, or an error string."""
    for path in files:
        for number, line in enumerate(lines_of(path), 1):
            match = USES.match(line)
            if not match:
                continue
            ref = match.group("ref")
            if ref.startswith("./") or ref.startswith("docker://"):
                continue
            where = f"{path.as_posix()}:{number}"
            pinned = PINNED.match(ref)
            comment = (match.group("comment") or "").strip()
            if not pinned:
                yield f"{where}: {ref} is not pinned by a full commit SHA"
            elif not VERSION_COMMENT.match(comment):
                yield f"{where}: {ref} must carry a '# vX.Y.Z' version comment, found {comment!r}"
            else:
                yield (where, pinned.group("action"), pinned.group("sha"), comment)


def first_conflict(seen: dict, key, value: str, where: str):
    """Record value for key; return the earlier (value, where) when it differs."""
    previous = seen.setdefault(key, (value, where))
    return previous if previous[0] != value else None


def check_pins(files: list[Path]) -> list[str]:
    errors: list[str] = check_forms(files)
    comments_by_sha: dict = {}
    shas_by_version: dict = {}
    majors_by_action: dict[str, dict[str, str]] = {}
    for pin in external_pins(files):
        if isinstance(pin, str):
            errors.append(pin)
            continue
        where, action, sha, comment = pin
        repository = "/".join(action.split("/")[:2])
        conflict = first_conflict(comments_by_sha, (repository, sha), comment, where)
        if conflict:
            errors.append(f"{where}: {repository}@{sha} is commented {comment!r} but {conflict[1]} says {conflict[0]!r}")
        conflict = first_conflict(shas_by_version, (action, comment), sha, where)
        if conflict:
            errors.append(f"{where}: {action} {comment} is pinned on {sha} but {conflict[1]} uses {conflict[0]}")
        major = VERSION_COMMENT.match(comment).group("major")
        majors_by_action.setdefault(repository, {}).setdefault(major, where)
    for repository, majors in sorted(majors_by_action.items()):
        if len(majors) > 1:
            listed = ", ".join(f"v{major} ({where})" for major, where in sorted(majors.items()))
            errors.append(f"{repository} is pinned on several major versions: {listed}")
    return errors


def run_blocks(lines: list[str]):
    """Yield the (line number, text) lines of each `run:` or `script:` value.

    Block scalars and a plain scalar continued on the next lines are included."""
    index = 0
    while index < len(lines):
        match = RUN.match(lines[index])
        index += 1
        if not match:
            continue
        block = [(index, match.group("value"))]
        value = match.group("value").strip()
        scalar = value[:1] in ("|", ">") or (EMPTY_VALUE.match(value) and not opens_mapping(lines, index))
        if scalar:
            column = key_column(match)
            while index < len(lines) and not ending_block(lines[index], column):
                block.append((index + 1, lines[index]))
                index += 1
        yield block


def ending_block(line: str, key_indent: int) -> bool:
    return bool(line.strip()) and len(line) - len(line.lstrip()) <= key_indent


def key_column(match: re.Match) -> int:
    """Column of the `run`/`script` key itself, after a sequence dash."""
    return len(match.group("indent")) + len(match.group("dash") or "")


def next_content(lines: list[str], start: int) -> str | None:
    """First non-blank, non-comment line from index `start`, or None at the end of the file."""
    return next((text for text in lines[start:] if text.strip() and not text.lstrip().startswith("#")), None)


def opens_mapping(lines: list[str], start: int) -> bool:
    """True when the line after an empty `run:` is a mapping key (`defaults: run: shell:`)."""
    following = next_content(lines, start)
    return following is not None and bool(MAPPING_KEY.match(following))


def has_input_expression(text: str) -> bool:
    """True when an expression `${{ ... }}` of the line reads `inputs` (braces inside it included)."""
    return any(INPUTS_WORD.search(match.group("body")) for match in EXPRESSION.finditer(text))


def unclosed_quote(value: str) -> bool:
    """True for a quoted scalar that does not end on its own line."""
    text = value.strip()
    if text[:1] not in ("'", '"'):
        return False
    quote = text[0]
    rest = text[1:].replace("\\\\", "").replace("\\" + quote, "") if quote == '"' else text[1:].replace("''", "")
    return quote not in rest


def scalar_form(lines: list[str], number: int, run: re.Match) -> str | None:
    """Unsupported form of a `run:`/`script:` value starting on line `number`."""
    key = run.group("key")
    value = run.group("value").strip()
    if value[:1] in ("|", ">"):
        return None
    if unclosed_quote(value):
        return f"{key}: quoted scalar continued on the next line, use a | block"
    following = next_content(lines, number)
    if following is None or ending_block(following, key_column(run)):
        return None
    if EMPTY_VALUE.match(value):
        if MAPPING_KEY.match(following):
            return None
        return f"{key}: followed by a plain scalar, use a | block"
    return f"{key}: plain scalar continued on the next line, use a | block"


def block_text_lines(lines: list[str]) -> set[int]:
    """Line numbers of the script text of each `run:`/`script:` value, key lines excluded."""
    return {number for block in run_blocks(lines) for number, _ in block[1:]}


def unread_line_form(lines: list[str], number: int, block_text: set[int]) -> str | None:
    """Describe the unsupported form of line `number` (1-based), or None.

    `block_text` holds the script lines of the `run:`/`script:` values: they are
    not YAML and are not read."""
    line = lines[number - 1]
    if line.lstrip().startswith("#") or number in block_text:
        return None
    if SPACED_KEY.match(line):
        return "key followed by a space before ':'"
    quoted = QUOTED_KEY.match(line)
    if quoted:
        return f"quoted key {quoted.group('key')!r}"
    if ALIAS.match(line):
        return "anchor, alias or merge key"
    if FLOW.match(line):
        return "flow collection"
    run = RUN.match(line)
    return scalar_form(lines, number, run) if run else None


def check_forms(files: list[Path]) -> list[str]:
    """Reject the YAML forms the other checks cannot read (fail closed)."""
    errors: list[str] = []
    for path in files:
        lines = lines_of(path)
        where = path.as_posix()
        errors.extend(
            f"{where}:{number}: unsupported YAML form: job '{job}' is not a block mapping"
            for job, number, keys in jobs_of(lines)
            if keys.get("__inline__")
        )
        errors.extend(
            f"{where}:{keys['__misaligned__']}: unsupported YAML form: "
            f"job key indented differently from the first key of job '{job}'"
            for job, number, keys in jobs_of(lines)
            if keys.get("__misaligned__")
        )
        block_text = block_text_lines(lines)
        for number in range(1, len(lines) + 1):
            form = unread_line_form(lines, number, block_text)
            if form:
                errors.append(f"{where}:{number}: unsupported YAML form: {form}")
    return errors


def check_inputs(files: list[Path]) -> list[str]:
    errors: list[str] = check_forms(files)
    for path in files:
        for block in run_blocks(lines_of(path)):
            errors.extend(
                f"{path.as_posix()}:{number}: an input is interpolated inside a run: or script: block"
                for number, text in block
                if has_input_expression(text)
            )
    return errors


def jobs_of(lines: list[str]) -> list[tuple[str, int, dict[str, int]]]:
    """Return (job id, line number, job-level keys) for each job of a workflow.

    The keys of a job are read at the indentation of its first key; a key placed
    between the job id and that indentation is recorded as `__misaligned__`."""
    jobs: list[tuple[str, int, dict[str, int]]] = []
    in_jobs = False
    job_indent = None
    body_indent = None
    current = None
    for number, line in enumerate(lines, 1):
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        if TOP_LEVEL_KEY.match(line):
            in_jobs = line.startswith("jobs:")
            current = None
            continue
        if not in_jobs:
            continue
        key = KEY.match(line)
        if not key:
            continue
        indent = len(key.group("indent"))
        if job_indent is None:
            job_indent = indent
        if indent == job_indent:
            current = (key.group("key"), number, {})
            body_indent = None
            if not EMPTY_VALUE.match(line[key.end():]):
                # A job is a block mapping; any inline value (flow mapping, alias...) is unread.
                current[2]["__inline__"] = number
            jobs.append(current)
        elif current is not None and indent > job_indent:
            if body_indent is None:
                body_indent = indent
            if indent == body_indent:
                current[2].setdefault(key.group("key"), number)
            elif indent < body_indent:
                current[2].setdefault("__misaligned__", number)
    return jobs


def check_timeouts(files: list[Path]) -> list[str]:
    errors: list[str] = check_forms(files)
    for path in files:
        for job, number, keys in jobs_of(lines_of(path)):
            if "uses" in keys:
                continue
            if "runs-on" in keys and "timeout-minutes" not in keys:
                errors.append(f"{path.as_posix()}:{number}: job '{job}' has runs-on but no timeout-minutes")
    return errors


def declared_runners(lines: list[str], start: int, end: int) -> list[tuple[int, str]]:
    """Return (line number, image) for each literal runner declared between start and end."""
    runners = []
    for number in range(start, end):
        text = lines[number - 1].strip()
        prefix = next((p for p in ("runs-on:", "- os:", "os:") if text.startswith(p)), None)
        if prefix is None:
            continue
        value = text[len(prefix):].strip().strip("'\"")
        if not value.startswith("${{"):
            runners.append((number, value))
    return runners


def check_runners(files: list[Path]) -> list[str]:
    errors: list[str] = []
    for path in files:
        expected_jobs = PINNED_RUNNER_JOBS.get(path.name, ())
        lines = lines_of(path) if expected_jobs else []
        starts = {job: number for job, number, _ in jobs_of(lines)}
        for job in expected_jobs:
            if job not in starts:
                errors.append(f"{path.as_posix()}: benchmark job '{job}' not found")
                continue
            start = starts[job]
            end = min((n for n in starts.values() if n > start), default=len(lines) + 1)
            runners = declared_runners(lines, start, end)
            if not runners:
                errors.append(f"{path.as_posix()}:{start}: benchmark job '{job}' declares no runner image")
            errors.extend(
                f"{path.as_posix()}:{number}: benchmark job '{job}' runs on unpinned image {value!r}"
                for number, value in runners
                if not VERSIONED_RUNNER.match(value)
            )
    return errors


def step_range(lines: list[str], index: int) -> tuple[int, int]:
    """Return the [start, end) line indexes of the step holding line `index`.

    A step starts at its `- ` item and ends at the next line indented at most as
    much as that dash (the next item or the end of the steps list)."""
    start = index
    if not re.match(r"^\s*-\s", lines[index]):
        indent = len(lines[index]) - len(lines[index].lstrip())
        start = index - 1
        while start >= 0:
            candidate = lines[start]
            if re.match(r"^\s*-\s", candidate) and len(candidate) - len(candidate.lstrip()) < indent:
                break
            start -= 1
        if start < 0:
            return index, index + 1
    dash = len(lines[start]) - len(lines[start].lstrip())
    end = start + 1
    while end < len(lines) and not ending_block(lines[end], dash):
        end += 1
    return start, end


def persist_credentials_values(lines: list[str], with_at: int, end: int) -> list[str]:
    """Values of the `persist-credentials:` keys directly under the `with:` line at `with_at`."""
    with_indent = len(lines[with_at]) - len(lines[with_at].lstrip())
    values = []
    for n in range(with_at + 1, end):
        text = lines[n]
        if text.strip() and len(text) - len(text.lstrip()) <= with_indent:
            break
        key = re.match(r"^\s*persist-credentials:\s*(?P<value>[^#]*?)\s*(?:#.*)?$", text)
        if key:
            values.append(key.group("value").strip("'\""))
    return values


def checkout_step_errors(lines: list[str], where: str, start: int, end: int) -> list[str]:
    """Errors of the `actions/checkout` step spanning [start, end): one `with:` block, `persist-credentials: false`."""
    with_blocks = [n for n in range(start, end) if re.match(r"^\s*with:\s*(?:#.*)?$", lines[n])]
    if not with_blocks:
        return [f"{where}: actions/checkout step has no with: block, persist-credentials: false is required"]
    if len(with_blocks) > 1:
        return [f"{where}: actions/checkout step has {len(with_blocks)} with: blocks, use a single one"]
    values = persist_credentials_values(lines, with_blocks[0], end)
    if not values:
        return [f"{where}: actions/checkout step does not set persist-credentials: false"]
    if len(values) > 1:
        return [
            f"{where}: actions/checkout step sets persist-credentials {len(values)} times "
            f"({', '.join(values)}), set it once to false"
        ]
    if values[0] != "false":
        return [f"{where}: actions/checkout step sets persist-credentials: {values[0]}, it must be false"]
    return []


def check_credentials(files: list[Path]) -> list[str]:
    """Every `actions/checkout` step sets `persist-credentials: false` under `with:`."""
    errors: list[str] = check_forms(files)
    for path in files:
        lines = lines_of(path)
        for index, line in enumerate(lines):
            match = USES.match(line)
            if not match or not match.group("ref").lower().startswith("actions/checkout@"):
                continue
            start, end = step_range(lines, index)
            errors.extend(checkout_step_errors(lines, f"{path.as_posix()}:{index + 1}", start, end))
    return errors


# Expressions a run: or script: block may interpolate: values the workflow or the runner controls.
# Everything else (github.actor, github.head_ref, steps, needs, github.event.*, functions, operators)
# reaches the shell through env:. `inputs.*` is also refused by the `inputs` check.
SAFE_CONTEXT = re.compile(r"^(?:github\.(?:event_name|sha|run_id)|(?:runner|matrix|env|inputs)\.[\w-]+(?:\.[\w-]+)*)$")
BRACKET_NAME = re.compile(r"\[\s*(['\"])(?P<name>[^'\"\]]*)\1\s*\]")


def normalise_expression(body: str) -> str:
    """Lower-case body without spaces around `.`, with `['name']` rewritten as `.name`."""
    text = BRACKET_NAME.sub(lambda match: "." + match.group("name"), body.strip().lower())
    return re.sub(r"\s*\.\s*", ".", text)


def unsafe_expression_reason(text: str, match: re.Match) -> str | None:
    """Why the `${{` expression opened at `match` may not be interpolated in a run: block (None when it is safe)."""
    end = text.find("}}", match.end())
    if end < 0:
        return "an unterminated ${{ expression"
    body = text[match.end() : end]
    if SAFE_CONTEXT.match(normalise_expression(body)):
        return None
    return f"the expression '{' '.join(body.split())}'"


def block_context_errors(path: Path, block: list[tuple[int, str]]) -> list[str]:
    """Errors of one run: or script: block, each reported at the line of its `${{`."""
    text = "\n".join(line for _, line in block)
    first = block[0][0]
    offsets = [(number, sum(len(line) + 1 for _, line in block[: number - first])) for number, _ in block]
    errors = []
    for match in re.finditer(r"\$\{\{", text):
        reason = unsafe_expression_reason(text, match)
        if reason is None:
            continue
        line = max(number for number, offset in offsets if offset <= match.start())
        errors.append(
            f"{path.as_posix()}:{line}: a GitHub context outside the safe list ({reason}) is interpolated "
            "inside a run: or script: block, pass it through env: "
            "(allowed: github.event_name, github.sha, github.run_id, runner.*, matrix.*, env.*, inputs.*)"
        )
    return errors


def check_contexts(files: list[Path]) -> list[str]:
    errors: list[str] = check_forms(files)
    for path in files:
        for block in run_blocks(lines_of(path)):
            errors.extend(block_context_errors(path, block))
    return errors


# Required gates on the Linux reactor: the job and the JDK they share with the Windows gate.
TOOLCHAIN_REFERENCE = ("ci.yml", "windows-gate")
TOOLCHAIN_JOBS = {"ci.yml": ("linux-reactor",), "osv-scanner.yml": ("build-sbom",)}
LINUX_RUNNER = re.compile(r"^ubuntu-\d{2}\.\d{2}$")
EXACT_JDK = re.compile(r"^\d+\.\d+\.\d+\+[\w.]+$")


def job_java_versions(lines: list[str], start: int, end: int) -> list[tuple[int, str]]:
    found = []
    for number in range(start, end):
        match = re.match(r"^\s*java-version:\s*(?P<value>[^#]*?)\s*(?:#.*)?$", lines[number - 1])
        if match:
            found.append((number, match.group("value").strip("'\"")))
    return found


def job_starts(lines: list[str]) -> dict[str, int]:
    return {job: number for job, number, _ in jobs_of(lines)}


def job_end(starts: dict[str, int], start: int, line_count: int) -> int:
    """Line after the job starting at `start`: the next job's start, or the end of the file."""
    return min((n for n in starts.values() if n > start), default=line_count + 1)


def reference_jdk(jobs: dict[str, tuple[Path, list[str]]]) -> str | None:
    """Java version of the reference job (the Windows gate), None when it cannot be read."""
    ref_file, ref_job = TOOLCHAIN_REFERENCE
    if ref_file not in jobs:
        return None
    _, lines = jobs[ref_file]
    starts = job_starts(lines)
    if ref_job not in starts:
        return None
    versions = job_java_versions(lines, starts[ref_job], job_end(starts, starts[ref_job], len(lines)))
    return versions[0][1] if versions else None


def gate_job_errors(path: Path, lines: list[str], job: str, start: int, end: int, reference: str | None) -> list[str]:
    """Errors of one required gate job: pinned Linux runner image and exact JDK equal to the reference."""
    where = path.as_posix()
    runners = declared_runners(lines, start, end)
    errors = [f"{where}:{start}: job '{job}' declares no runner image"] if not runners else []
    errors.extend(
        f"{where}:{number}: job '{job}' runs on unpinned image {value!r}, use ubuntu-NN.NN"
        for number, value in runners
        if not LINUX_RUNNER.match(value)
    )
    versions = job_java_versions(lines, start, end)
    if not versions:
        errors.append(f"{where}:{start}: job '{job}' declares no java-version")
    for number, value in versions:
        if not EXACT_JDK.match(value):
            errors.append(f"{where}:{number}: job '{job}' java-version {value!r} is not an exact version")
        elif reference and value != reference:
            errors.append(
                f"{where}:{number}: job '{job}' java-version {value!r} "
                f"differs from {TOOLCHAIN_REFERENCE[1]} ({reference!r})"
            )
    return errors


def check_toolchain(files: list[Path]) -> list[str]:
    errors: list[str] = check_forms(files)
    jobs = {path.name: (path, lines_of(path)) for path in files if path.name in TOOLCHAIN_JOBS}
    reference = reference_jdk(jobs)
    if reference is None or not EXACT_JDK.match(reference):
        errors.append(f"{TOOLCHAIN_REFERENCE[0]}: reference job '{TOOLCHAIN_REFERENCE[1]}' does not declare an exact java-version")
    for name, expected in TOOLCHAIN_JOBS.items():
        if name not in jobs:
            continue
        path, lines = jobs[name]
        starts = job_starts(lines)
        for job in expected:
            if job not in starts:
                errors.append(f"{path.as_posix()}: required gate job '{job}' not found")
                continue
            errors.extend(gate_job_errors(path, lines, job, starts[job], job_end(starts, starts[job], len(lines)), reference))
    return errors


# Path filters of the gates that build with the Maven wrapper: entries each event must list.
WRAPPER_PATHS = (
    "mvnw",
    "mvnw.cmd",
    ".mvn/**",
    "config/tool-integrity.properties",
    "scripts/release/verify-pinned-checksum.sh",
    "scripts/release/ToolArchiveVerifier.java",
)
# `LICENSE` is copied into the image by packaging/docker/Dockerfile.
DOCKER_PATHS = WRAPPER_PATHS + ("LICENSE",)
REQUIRED_PATHS = {
    "docker-distribution.yml": {"pull_request": DOCKER_PATHS, "push": DOCKER_PATHS},
    "windows-installer.yml": {"pull_request": ("config/tool-integrity.properties",)},
    "main-push-windows-installer.yml": {"push": ("config/tool-integrity.properties",)},
}
GLOB_CHARS = re.compile(r"[*?\[]")


def path_filters(lines: list[str]) -> dict[str, list[tuple[int, str]]]:
    """Map each event of `on:` to the (line number, pattern) entries of its `paths:` list."""
    filters: dict[str, list[tuple[int, str]]] = {}
    in_on = False
    event = None
    event_indent = None
    paths_indent = None
    for number, line in enumerate(lines, 1):
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        indent = len(line) - len(line.lstrip())
        if TOP_LEVEL_KEY.match(line):
            in_on = line.startswith("on:")
            event, event_indent, paths_indent = None, None, None
            continue
        if not in_on:
            continue
        item = re.match(r"^\s*-\s+(?P<value>[^#]*?)\s*(?:#.*)?$", line)
        if paths_indent is not None:
            if item and indent >= paths_indent:
                filters.setdefault(event, []).append((number, item.group("value").strip("'\"")))
                continue
            paths_indent = None
        key = KEY.match(line)
        if not key:
            continue
        if event_indent is None:
            event_indent = indent
        if indent == event_indent:
            event = key.group("key")
        elif event is not None and key.group("key") == "paths" and indent > event_indent:
            paths_indent = indent
            filters.setdefault(event, [])
    return filters


def tracked_entries() -> set[str]:
    """First path segment of every file tracked by Git, from the repository root."""
    try:
        result = subprocess.run(["git", "ls-files"], capture_output=True, text=True, check=False, timeout=60)
    except (OSError, subprocess.TimeoutExpired):
        result = None
    if result is None or result.returncode != 0:
        print("workflow hygiene (paths): git ls-files failed, run the check inside a Git repository", file=sys.stderr)
        raise SystemExit(2)
    return {line.split("/", 1)[0] for line in result.stdout.splitlines() if line.strip()}


def check_paths(files: list[Path]) -> list[str]:
    errors: list[str] = check_forms(files)
    tracked = None
    for path in files:
        required = REQUIRED_PATHS.get(path.name)
        if required is None:
            continue
        filters = path_filters(lines_of(path))
        for event, entries in sorted(required.items()):
            present = {pattern for _, pattern in filters.get(event, [])}
            errors.extend(
                f"{path.as_posix()}: the {event} paths filter lacks {entry!r}"
                for entry in entries
                if entry not in present
            )
        if tracked is None:
            tracked = tracked_entries()
        for event, patterns in sorted(filters.items()):
            for number, pattern in patterns:
                first = pattern.lstrip("!").split("/", 1)[0]
                if first and not GLOB_CHARS.search(first) and first not in tracked:
                    errors.append(
                        f"{path.as_posix()}:{number}: {event} paths filter {pattern!r} is a dead pattern, "
                        f"{first!r} is not tracked by Git"
                    )
    return errors


def parse_ls_remote(output: str) -> dict[str, str]:
    """Map each ref name of a `git ls-remote` output to its object id."""
    refs: dict[str, str] = {}
    for line in output.splitlines():
        fields = line.strip().split()
        if len(fields) == 2 and re.fullmatch(r"[0-9a-f]{40}", fields[0]):
            refs[fields[1]] = fields[0]
    return refs


def tag_commit(refs: dict[str, str], tag: str) -> str | None:
    """Commit named by a tag: the peeled `^{}` entry of an annotated tag, else the tag itself."""
    return refs.get(f"refs/tags/{tag}^{{}}") or refs.get(f"refs/tags/{tag}")


def compare_upstream(where: str, action: str, sha: str, tag: str, refs: dict[str, str]) -> str | None:
    commit = tag_commit(refs, tag)
    if commit is None:
        return f"{where}: {action} tag {tag} not found upstream"
    if commit != sha:
        return f"{where}: {action}@{sha} is not the commit of upstream tag {tag} ({commit})"
    return None


def live_ls_remote(repository: str, tag: str) -> str:
    # Isolated from the local git configuration (insteadOf rewrites, credential
    # helpers) and never prompting: a missing repository fails instead of waiting.
    environment = {
        **os.environ,
        "GIT_TERMINAL_PROMPT": "0",
        "GIT_CONFIG_GLOBAL": os.devnull,
        "GIT_CONFIG_NOSYSTEM": "1",
    }
    result = subprocess.run(
        ["git", "-c", "credential.helper=", "ls-remote", "--tags", f"https://github.com/{repository}.git",
         f"refs/tags/{tag}", f"refs/tags/{tag}^{{}}"],
        capture_output=True, text=True, timeout=60, check=False, env=environment,
    )
    if result.returncode != 0:
        raise RuntimeError(f"git ls-remote {repository} {tag} failed: {result.stderr.strip()}")
    return result.stdout


def check_upstream(files: list[Path], recorded: Path | None = None) -> list[str]:
    """Compare each external pin with its upstream tag (network, or recorded outputs)."""
    errors: list[str] = []
    # None marks a lookup that failed: reported once, not repeated as "tag not found".
    cache: dict[tuple[str, str], dict[str, str] | None] = {}
    for pin in external_pins(files):
        if isinstance(pin, str):
            errors.append(pin)
            continue
        where, action, sha, tag = pin
        repository = "/".join(action.split("/")[:2])
        if (repository, tag) not in cache:
            if recorded is not None:
                record = recorded / f"{repository.replace('/', '__')}.txt"
                cache[(repository, tag)] = parse_ls_remote(
                    record.read_text(encoding="utf-8") if record.is_file() else ""
                )
            else:
                try:
                    cache[(repository, tag)] = parse_ls_remote(live_ls_remote(repository, tag))
                except (RuntimeError, OSError, subprocess.TimeoutExpired) as failure:
                    errors.append(f"{where}: {failure}")
                    cache[(repository, tag)] = None
        refs = cache[(repository, tag)]
        if refs is None:
            continue
        error = compare_upstream(where, action, sha, tag, refs)
        if error:
            errors.append(error)
    return errors


# Java 21 shipped by the Docker image and the Windows distribution (AUD-DEP-01, AUD-DEP-02, AUD-DEP-03).
INTEGRITY_FILE = "config/tool-integrity.properties"
JAVA_RUNTIME_KEY = "java.runtime.version"
JAVA_SETUP_KEY = "java.setup-java.version"
JAVA_RUNTIME = re.compile(r"^21(?:\.\d+)+\+\d+-LTS$")
JAVA_SETUP = re.compile(r"^21\.\d+\.\d+\+[\w.]+$")
JAVA_VERSION_LINE = re.compile(r"^\s*(?:-\s+)?java-version:\s*(?P<value>[^#]*?)\s*(?:#.*)?$")
JAVA_VERSION_FILE_LINE = re.compile(r"^\s*(?:-\s+)?java-version-file:")
JAVA_VERSION_LITERAL = re.compile(r"^(?P<major>\d+)(?:[.+-][\w.+-]*)?$")
RUNTIME_DOCKERFILES = ("packaging/docker/Dockerfile", "packaging/docker/Dockerfile.runtime")
FROM_LINE = re.compile(r"^\s*FROM\s+(?:--\S+\s+)*(?P<image>\S+)", re.IGNORECASE)
RUNTIME_IMAGE = re.compile(r"^eclipse-temurin:(?P<tag>[\w.-]+)@sha256:[0-9a-f]{64}$")
ADOPTIUM_RELEASES = (
    "https://api.adoptium.net/v3/info/release_versions"
    "?version=%5B21%2C22%29&release_type=ga&vendor=eclipse&sort_order=DESC&page_size=20"
)
ADOPTIUM_MAX_BYTES = 1_000_000


def declared_java(root: Path) -> tuple[str, str]:
    """(java.runtime.version, java.setup-java.version) of the integrity file under `root`."""
    path = root / INTEGRITY_FILE
    if not path.is_file():
        raise SystemExit(f"workflow hygiene: {path.as_posix()} does not exist")
    values = dict(line.split("=", 1) for line in lines_of(path) if "=" in line and not line.startswith("#"))
    for key, form in ((JAVA_RUNTIME_KEY, JAVA_RUNTIME), (JAVA_SETUP_KEY, JAVA_SETUP)):
        if not form.match(values.get(key, "")):
            raise SystemExit(f"workflow hygiene: {path.as_posix()}: {key} is missing or not a Java 21 version")
    return values[JAVA_RUNTIME_KEY], values[JAVA_SETUP_KEY]


def java_step_errors(path: Path, lines: list[str], expected: str) -> tuple[int, list[str]]:
    """Number of Java 21 steps of one workflow, and the errors of its `java-version` values."""
    where = path.as_posix()
    script = block_text_lines(lines)
    count = 0
    errors = []
    for number, line in enumerate(lines, 1):
        if number in script or line.lstrip().startswith("#"):
            continue
        uses = USES.match(line)
        if uses and uses.group("ref").lower().startswith("actions/setup-java@"):
            start, end = step_range(lines, number - 1)
            if not any(JAVA_VERSION_LINE.match(text) for text in lines[start:end]):
                errors.append(f"{where}:{number}: unsupported form: actions/setup-java step without a literal java-version")
        if JAVA_VERSION_FILE_LINE.match(line):
            errors.append(f"{where}:{number}: unsupported form: java-version-file, declare a literal java-version")
        declared = JAVA_VERSION_LINE.match(line)
        if not declared:
            continue
        value = declared.group("value").strip("'\"")
        literal = JAVA_VERSION_LITERAL.match(value)
        if not literal:
            errors.append(f"{where}:{number}: unsupported form: java-version {value!r} is not a literal version")
        elif literal.group("major") == "21":
            count += 1
            if value != expected:
                errors.append(f"{where}:{number}: java-version {value!r} differs from {JAVA_SETUP_KEY} ({expected!r})")
    return count, errors


def runtime_image_errors(root: Path, runtime: str) -> list[str]:
    """Errors of the runtime image (last stage) of both Dockerfiles against the declared Java."""
    expected = runtime.removesuffix("-LTS").replace("+", "_")
    errors = []
    images = {}
    for name in RUNTIME_DOCKERFILES:
        path = root / name
        if not path.is_file():
            errors.append(f"{name}: missing Dockerfile")
            continue
        stages = [(n, match.group("image")) for n, line in enumerate(lines_of(path), 1) if (match := FROM_LINE.match(line))]
        number, image = stages[-1] if stages else (1, "")
        pinned = RUNTIME_IMAGE.match(image)
        if not pinned:
            errors.append(f"{name}:{number}: runtime image {image!r} is not eclipse-temurin:<tag>@sha256:<digest>")
            continue
        images[name] = image
        tag = pinned.group("tag")
        if tag.split("-jre-", 1)[0] != expected or "-jre-" not in tag:
            errors.append(f"{name}:{number}: image tag {tag!r} is not Java {runtime} (expected {expected}-jre-...)")
    if len(set(images.values())) > 1:
        errors.append(f"{' and '.join(images)} start from different runtime images: {' / '.join(images.values())}")
    return errors


def check_java_runtime(files: list[Path], root: Path) -> tuple[int, list[str]]:
    runtime, setup = declared_java(root)
    errors = check_forms(files)
    total = 0
    for path in files:
        count, found = java_step_errors(path, lines_of(path), setup)
        total += count
        errors.extend(found)
    if not total:
        errors.append("no Java 21 step found, the check reads nothing")
    return total, errors + runtime_image_errors(root, runtime)


class SourceUnavailable(Exception):
    """The published Java versions cannot be read: neither up to date nor outdated."""


def live_adoptium_releases() -> str:
    request = urllib.request.Request(ADOPTIUM_RELEASES, headers={"Accept": "application/json", "User-Agent": "java-upstream-check"})
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            return response.read(ADOPTIUM_MAX_BYTES).decode("utf-8")
    except (OSError, http.client.HTTPException, UnicodeDecodeError) as failure:
        raise SourceUnavailable(f"Adoptium did not answer: {failure}") from failure


def latest_temurin(payload: str) -> tuple[str, str]:
    """(openjdk version, semver) of the highest Java 21 of an Adoptium `release_versions` answer."""
    try:
        releases = [entry for entry in json.loads(payload)["versions"] if entry["major"] == 21]
        latest = max(
            releases,
            key=lambda entry: tuple(int(entry.get(part, 0)) for part in ("minor", "security", "patch", "build")),
        )
        runtime, setup = latest["openjdk_version"], latest["semver"]
        readable = JAVA_RUNTIME.match(runtime) and JAVA_SETUP.match(setup)
    except (ValueError, KeyError, TypeError, AttributeError) as failure:
        raise SourceUnavailable(f"unreadable Adoptium answer: {failure!r}") from failure
    if not readable:
        raise SourceUnavailable(f"unreadable Adoptium answer: version {runtime!r}, semver {setup!r}")
    return runtime, setup


def check_java_upstream(root: Path, recorded: Path | None) -> list[str]:
    declared = declared_java(root)
    published = latest_temurin(recorded.read_text(encoding="utf-8") if recorded else live_adoptium_releases())
    return [
        f"{INTEGRITY_FILE}: {key} is {current}, the latest published Temurin 21 is {latest}"
        for key, current, latest in zip((JAVA_RUNTIME_KEY, JAVA_SETUP_KEY), declared, published)
        if current != latest
    ]


def java_main(check: str, arguments: list[str]) -> int:
    """`java-runtime` and `java-upstream`: `--root` and `--recorded` serve the fixtures."""
    options = {"--root": Path("."), "--recorded": None}
    while len(arguments) >= 2 and arguments[0] in options:
        options[arguments[0]] = Path(arguments[1])
        arguments = arguments[2:]
    if bool(arguments) != (check == "java-runtime"):
        print(__doc__, file=sys.stderr)
        return 2
    detail = ""
    if check == "java-runtime":
        count, errors = check_java_runtime(workflow_files(arguments), options["--root"])
        detail = f" ({count} Java 21 steps)"
    else:
        try:
            errors = check_java_upstream(options["--root"], options["--recorded"])
        except SourceUnavailable as failure:
            print(f"workflow hygiene ({check}): source unavailable, nothing was compared: {failure}", file=sys.stderr)
            return 2
    for error in errors:
        print(f"workflow hygiene ({check}): {error}", file=sys.stderr)
    if errors:
        return 1
    print(f"workflow-hygiene-{check}=PASS{detail}")
    return 0


CHECKS = {
    "pins": check_pins,
    "forms": check_forms,
    "inputs": check_inputs,
    "timeouts": check_timeouts,
    "runners": check_runners,
    "credentials": check_credentials,
    "contexts": check_contexts,
    "toolchain": check_toolchain,
    "paths": check_paths,
}


def main(arguments: list[str]) -> int:
    if arguments and arguments[0] in ("java-runtime", "java-upstream"):
        return java_main(arguments[0], arguments[1:])
    if len(arguments) >= 2 and arguments[0] == "upstream":
        # upstream [--recorded <dir>] <paths...>: <dir>/<owner>__<repo>.txt holds a
        # recorded `git ls-remote --tags` output, for offline tests.
        recorded = None
        paths = arguments[1:]
        if paths[0] == "--recorded" and len(paths) >= 3:
            recorded, paths = Path(paths[1]), paths[2:]
        errors = check_upstream(workflow_files(paths), recorded)
    elif len(arguments) < 2 or arguments[0] not in CHECKS:
        print(__doc__, file=sys.stderr)
        return 2
    else:
        errors = CHECKS[arguments[0]](workflow_files(arguments[1:]))
    for error in errors:
        print(f"workflow hygiene ({arguments[0]}): {error}", file=sys.stderr)
    if errors:
        return 1
    print(f"workflow-hygiene-{arguments[0]}=PASS")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

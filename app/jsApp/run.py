"""Build and serve the Kotlin/JS jsApp module locally.

Kotlin Toolchain 0.15.0 cannot run `js/app` modules directly with `kotlin run`.
This script links the JS output, repairs broken ESM imports emitted by Kotlin 2.5.0
for Compose 1.13.0, copies the Skiko JS/WASM runtime and styles.css, renders
index.html from resources/index.html, and serves the resulting directory over
localhost (required for camera access).
"""

import functools
import http.server
import os
import pathlib
import re
import shutil
import subprocess
import sys
import threading
import urllib.request
import webbrowser
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / "build/artifacts/CompiledWebArtifact/jsAppjsrelease/kotlin-output"
RESOURCES = ROOT / "app/jsApp/resources"
PORT = os.environ.get("PORT", "8081")

IMPORT_RE = re.compile(
    r"(import\s*\{)([^}]+)(\}\s*from\s*['\"])([^'\"]+)(['\"])", re.S
)
EXPORT_RE = re.compile(r"export\s*\{([^}]+)\}", re.S)
EXPORT_NAME_RE = re.compile(r"([A-Za-z_$][\w$]*)\s*(?:as\s*([A-Za-z_$][\w$]*))?$")


def skiko_runtime_jar() -> pathlib.Path:
    """Locate (or download) the skiko-js runtime jar that ships skiko.mjs / skiko.wasm."""
    cache = pathlib.Path(os.environ.get("LOCALAPPDATA", "")) / "JetBrains/Kotlin/.m2.cache"
    skiko_dir = cache / "org/jetbrains/skiko/skiko-js"
    for version_dir in sorted(skiko_dir.glob("*/"), reverse=True):
        jar = version_dir / f"skiko-js-{version_dir.name}-skiko-runtime.jar"
        if jar.is_file():
            return jar
        version = version_dir.name
        break
    else:
        version = "0.156.1"

    dest = ROOT / "build/temp" / f"skiko-js-{version}-skiko-runtime.jar"
    dest.parent.mkdir(parents=True, exist_ok=True)
    url = (
        f"https://repo1.maven.org/maven2/org/jetbrains/skiko/skiko-js/"
        f"{version}/skiko-js-{version}-skiko-runtime.jar"
    )
    print(f"Downloading {url}", flush=True)
    urllib.request.urlretrieve(url, dest)
    return dest


def long_path(path: pathlib.Path) -> pathlib.Path:
    """Windows MAX_PATH workaround for deeply nested generated JS modules."""
    if os.name == "nt":
        text = str(path.resolve())
        if not text.startswith("\\\\?\\"):
            return pathlib.Path("\\\\?\\" + text)
    return path


def copy_skiko_runtime() -> None:
    """Amper does not unpack the skiko-runtime jar; Compose's ESM files expect it next to Wrapper/Native."""
    jar = skiko_runtime_jar()
    destinations = [
        long_path(OUT / "skiko-kjs/org/jetbrains/skiko/wasm"),
        long_path(OUT / "skiko-kjs/org/jetbrains/skia/impl"),
    ]
    with zipfile.ZipFile(jar) as z:
        runtime_files = {
            name: z.read(name)
            for name in z.namelist()
            if name.endswith((".mjs", ".wasm"))
        }
    for dest in destinations:
        dest.mkdir(parents=True, exist_ok=True)
        for name, data in runtime_files.items():
            (dest / name).write_bytes(data)


def repair_broken_imports() -> int:
    """Fix ESM imports whose relative path was emitted as './...mjs' or './.mjs'.

    Kotlin 2.5.0's per-file ESM linker drops the target filename for some internal
    Compose declarations. Every imported symbol is still exported by exactly one
    generated .mjs file, so resolve the target by exported symbol name.
    """
    out = long_path(OUT)
    files = list(out.rglob("*.mjs"))
    exports = {}
    for path in files:
        text = path.read_text(encoding="utf-8", errors="ignore")
        rel = path.relative_to(out).as_posix()
        for block in EXPORT_RE.findall(text):
            for item in block.split(","):
                match = EXPORT_NAME_RE.search(item.strip())
                if match:
                    exports.setdefault(match.group(2) or match.group(1), set()).add(rel)

    repaired = 0
    for path in files:
        original = path.read_text(encoding="utf-8", errors="ignore")

        def fix(match: re.Match[str]) -> str:
            nonlocal repaired
            head, names_block, middle, spec, tail = match.groups()
            if not spec.startswith(("./", "../")):
                return match.group(0)
            if (path.parent / spec).exists():
                return match.group(0)

            names = [
                item.strip().split(" as ")[0].strip()
                for item in names_block.split(",")
                if item.strip()
            ]
            targets = {target for name in names for target in exports.get(name, ())}
            if len(targets) != 1:
                return match.group(0)
            target = out / next(iter(targets))
            new_spec = os.path.relpath(target, path.parent).replace("\\", "/")
            if not new_spec.startswith("."):
                new_spec = "./" + new_spec
            repaired += 1
            return head + names_block + middle + new_spec + tail

        fixed = IMPORT_RE.sub(fix, original)
        if fixed != original:
            path.write_text(fixed, encoding="utf-8")
    return repaired


def main() -> None:
    if os.name == "nt":
        link_cmd = ["cmd", "/c", "kotlin.bat", "task", ":jsApp:linkJs"]
    else:
        link_cmd = ["./kotlin", "task", ":jsApp:linkJs"]
    subprocess.run(link_cmd, cwd=ROOT, check=True)

    copy_skiko_runtime()
    repaired = repair_broken_imports()
    if repaired:
        print(f"Repaired {repaired} broken ESM imports", flush=True)

    shutil.copyfile(RESOURCES / "styles.css", OUT / "styles.css")
    template = (RESOURCES / "index.html").read_text(encoding="utf-8")
    html = template.replace(
        "{{kotlin.scripts}}", '<script type="module" src="jsApp.mjs"></script>'
    )
    (OUT / "index.html").write_text(html, encoding="utf-8")

    url = f"http://127.0.0.1:{PORT}"

    class LongPathHandler(http.server.SimpleHTTPRequestHandler):
        def translate_path(self, path: str) -> str:
            return str(long_path(pathlib.Path(super().translate_path(path))))

    handler = functools.partial(LongPathHandler, directory=str(OUT))
    server = http.server.ThreadingHTTPServer(("127.0.0.1", int(PORT)), handler)
    print(f"jsApp served at {url}", flush=True)
    threading.Thread(target=webbrowser.open, args=(url,), daemon=True).start()
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()

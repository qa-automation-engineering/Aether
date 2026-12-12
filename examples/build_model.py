"""Build a standalone sample provider using the Java 21 SDK and a packaged Aether runtime."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

EXAMPLES = Path(__file__).resolve().parent
PROVIDERS = {"editor": "example.EditorModel", "calendar": "example.CalendarModel"}


def build(name, runtime, destination, fixed=False):
    def jdk(tool):
        if not os.environ.get("JAVA_HOME"):
            return tool
        return str(Path(os.environ["JAVA_HOME"]) / "bin" / tool)

    if fixed and name != "editor":
        raise ValueError("--fixed applies to the editor example")
    with tempfile.TemporaryDirectory() as tmp:
        classes = Path(tmp) / "classes"
        classes.mkdir()
        sources = sorted((EXAMPLES / (name + "-model") / "src").rglob("*.java"))
        subprocess.run([jdk("javac"), "--release", "21", "-cp", str(runtime),
                        "-d", str(classes), *map(str, sources)], check=True)
        services = classes / "META-INF" / "services"
        services.mkdir(parents=True)
        (services / "io.aether.model.ValueModel").write_text(PROVIDERS[name] + "\n", encoding="utf-8")
        if fixed:
            (classes / "invalidate-redo").touch()
        jar = Path(tmp) / "provider.jar"
        subprocess.run([jdk("jar"), "cf", str(jar), "-C", str(classes), "."], check=True)
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(jar, destination)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", choices=PROVIDERS)
    parser.add_argument("runtime", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--fixed", action="store_true")
    args = parser.parse_args()
    build(args.model, args.runtime, args.output, args.fixed)

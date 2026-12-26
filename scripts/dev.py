#!/usr/bin/env python3
"""Run and test PR Review Agent on your own computer.

  python scripts/dev.py setup           once: settings, packages, the whole system
  python scripts/dev.py start           the whole system in Docker, on http://localhost:5174
  python scripts/dev.py db              only the database, to run the rest from VS Code
  python scripts/dev.py stop            stop it and keep the data
  python scripts/dev.py check           the tests CI runs, before you push
  python scripts/dev.py check backend   only one part: backend or web

Needs Docker and Node.js. The checks use a database of their own."""
import argparse
import json
import re
import shutil
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ENV_FILE = ROOT / ".env"
TEST_DB = "pr-review-agent-test-db"


def run(*command, cwd=ROOT) -> None:
    print("\n>", *command, flush=True)
    subprocess.run([str(c) for c in command], cwd=cwd, check=True)


def quietly(*command) -> bool:
    return subprocess.run(command, cwd=ROOT, capture_output=True).returncode == 0


def need_docker() -> None:
    if not shutil.which("docker") or not quietly("docker", "info"):
        raise SystemExit("Docker is not running. Open Docker Desktop, wait until it says "
                         "'Engine running', then try again.")


def npm(*arguments) -> None:
    program = shutil.which("npm")
    if not program:
        raise SystemExit("Node.js was not found. Install it from https://nodejs.org and try again.")
    version = subprocess.run(["node", "--version"], capture_output=True, text=True).stdout.strip()
    if tuple(int(n) for n in re.findall(r"\d+", version)[:2]) < (20, 19):
        raise SystemExit(f"Node.js {version} is too old for this project. Install version 22 or newer.")
    run(program, *arguments, cwd=ROOT / "frontend")


def need_setup() -> None:
    if not ENV_FILE.exists():
        raise SystemExit("Run `python scripts/dev.py setup` first.")


def settings() -> dict:
    lines = (line.partition("=") for line in ENV_FILE.read_text(encoding="utf-8").splitlines())
    return {name.strip(): value.strip() for name, equals, value in lines if equals and not name.startswith("#")}


def answers(address: str):
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    for _ in range(90):
        try:
            with opener.open(address, timeout=10) as response:
                return json.load(response)
        except (OSError, ValueError):
            time.sleep(1)
    raise SystemExit(f"{address} did not answer. `docker compose logs backend` shows why.")


def start(_=None) -> int:
    need_docker()
    need_setup()
    run("docker", "compose", "up", "-d", "--build")
    # Through the website's address, so this covers the website, the backend and the database.
    website = f"http://127.0.0.1:{settings().get('WEB_PORT', '5173')}"
    answers(f"{website}/api/health")
    print("\nThe server answers:", json.dumps(answers(f"{website}/api/status")))
    print("PR Review Agent is running on", website.replace("127.0.0.1", "localhost"))
    return 0


def setup(_) -> int:
    need_docker()
    if not ENV_FILE.exists():
        shutil.copy(ROOT / ".env.example", ENV_FILE)
    npm("ci", "--no-audit", "--no-fund")
    return start()


def database(_) -> int:
    """The apps are stopped first: they use the same ports as the ones VS Code starts."""
    need_docker()
    need_setup()
    run("docker", "compose", "stop", "backend", "frontend")
    run("docker", "compose", "up", "-d", "--wait", "db")
    return 0


def stop(_) -> int:
    run("docker", "compose", "stop")
    return 0


def check_backend() -> None:
    """In a container with Java 21, on a copy of the code, with the same PostgreSQL as in CI."""
    need_docker()
    quietly("docker", "rm", "-f", "-v", TEST_DB)
    try:
        run("docker", "run", "-d", "--name", TEST_DB, "--tmpfs", "/var/lib/postgresql/data",
            "-e", "POSTGRES_DB=pragent_test", "-e", "POSTGRES_USER=pragent",
            "-e", "POSTGRES_PASSWORD=ci-only", "pgvector/pgvector:pg16")
        for _ in range(60):
            if quietly("docker", "exec", TEST_DB, "pg_isready", "-h", "127.0.0.1", "-U", "pragent"):
                break
            time.sleep(1)
        run("docker", "run", "--rm", "--network", f"container:{TEST_DB}",
            "-v", f"{ROOT / 'backend'}:/source:ro", "-v", "pr-review-agent-maven:/root/.m2",
            "-e", "PRAGENT_TEST_DATABASE_URL=jdbc:postgresql://localhost:5432/pragent_test",
            "-e", "PRAGENT_TEST_DATABASE_USERNAME=pragent", "-e", "PRAGENT_TEST_DATABASE_PASSWORD=ci-only",
            "maven:3.9-eclipse-temurin-21", "sh", "-c",
            "cp -r /source /work && rm -rf /work/target && cd /work && mvn -B -ntp test")
    finally:
        quietly("docker", "rm", "-f", "-v", TEST_DB)


def check_web() -> None:
    npm("run", "lint")
    npm("test")
    npm("run", "build")


CHECKS = {"backend": check_backend, "web": check_web}


def check(args) -> int:
    results = []
    for name in args.parts or CHECKS:
        started = time.time()
        try:
            CHECKS[name]()
            passed = True
        except subprocess.CalledProcessError as error:
            print(f"\n{name}: a command failed with exit code {error.returncode}")
            passed = False
        results.append((name, passed, time.time() - started))
    print("\n" + "-" * 32)
    for name, passed, seconds in results:
        print(f"{'PASSED' if passed else 'FAILED'}  {name:<8} {seconds:6.0f} s")
    return 0 if all(passed for _, passed, _ in results) else 1


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(required=True, metavar="command")
    for name, action in (("setup", setup), ("start", start), ("db", database), ("stop", stop)):
        commands.add_parser(name).set_defaults(run=action)
    part = commands.add_parser("check")
    part.add_argument("parts", nargs="*", metavar="part", help="backend or web")
    part.set_defaults(run=check)
    args = parser.parse_args()
    unknown = set(getattr(args, "parts", [])) - set(CHECKS)
    if unknown:
        parser.error(f"unknown part: {', '.join(sorted(unknown))}. Choose from {', '.join(CHECKS)}.")
    try:
        return args.run(args)
    except subprocess.CalledProcessError as error:
        print(f"\nStopped: a command failed with exit code {error.returncode}.")
        return 1


if __name__ == "__main__":
    sys.exit(main())

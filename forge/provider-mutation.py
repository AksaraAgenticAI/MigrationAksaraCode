"""Compile and exercise actual Kotlin provider code and isolated deliberate mutants."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile

SOURCE = "android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ProviderConnectionStatus.kt"
# Product files the mutated one reads. Each is compiled unchanged and needs nothing else from the app.
COLLABORATORS = ["android-native/app/src/main/java/my/aksara/nativeapp/core/network/AdaptiveProviders.kt"]
MUTANTS = {
    "ignore-http-429": ("http == 429", "false"),
    "ignore-auth-http": ("http in setOf(401,403)", "false"),
    "accept-stale-refresh": ("requestId == latest.get()", "requestId <= latest.get()"),
}
HARNESS = """package my.aksara.nativeapp.feature.chat

import kotlin.system.exitProcess

fun main() {
    val failures = mutableListOf<String>()
    fun requireCase(id: String, expected: Any, actual: Any) {
        if (expected != actual) failures.add(id)
    }
    requireCase("quota-precedence", "rate limited", ProviderConnectionStatus.state("online", 429))
    requireCase("auth-precedence", "auth error", ProviderConnectionStatus.state("online", 401))
    requireCase("forbidden-precedence", "auth error", ProviderConnectionStatus.state("online", 403))
    requireCase("successful-probe", "online", ProviderConnectionStatus.state("online", 200))
    val gate = LatestRefreshGate()
    val first = gate.begin()
    val second = gate.begin()
    requireCase("latest-refresh", true, gate.isCurrent(second))
    requireCase("reject-stale-refresh", false, gate.isCurrent(first))
    if (failures.isNotEmpty()) {
        println("FORGE_BEHAVIOR_FAILURE:" + failures.joinToString(","))
        exitProcess(42)
    }
    println("FORGE_BEHAVIOR_PASS")
}
"""

def variants(source):
    yield "baseline", source
    for name, (before, after) in MUTANTS.items():
        if source.count(before) != 1:
            raise ValueError("Mutation anchor missing or ambiguous: " + name)
        yield name, source.replace(before, after, 1)

def execute(source, collaborators, compiler_cp, directory):
    directory.mkdir()
    product = directory / "ProviderConnectionStatus.kt"
    harness = directory / "ForgeMutationHarness.kt"
    product.write_text(source, encoding="utf-8")
    harness.write_text(HARNESS, encoding="utf-8")
    siblings = []
    for name, text in collaborators.items():
        siblings.append(directory / name)
        siblings[-1].write_text(text, encoding="utf-8")
    classes = directory / "classes"
    subprocess.run(["java", "-cp", compiler_cp, "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                    "-no-stdlib", "-no-reflect", "-classpath", compiler_cp, "-jvm-target", "17",
                    "-d", str(classes), str(product), str(harness), *map(str, siblings)], check=True, timeout=120)
    run = subprocess.run(["java", "-cp", str(classes) + os.pathsep + compiler_cp,
                          "my.aksara.nativeapp.feature.chat.ForgeMutationHarnessKt"],
                         capture_output=True, text=True, timeout=30)
    if run.returncode == 0 and run.stdout.strip() == "FORGE_BEHAVIOR_PASS":
        return "passed", []
    if run.returncode == 42 and run.stdout.startswith("FORGE_BEHAVIOR_FAILURE:"):
        return "behavior-failed", run.stdout.strip().split(":", 1)[1].split(",")
    raise RuntimeError("Unexpected harness failure (not counted as killed): " + str(run.returncode))

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("compiler_classpath", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    cp = args.compiler_classpath.read_text(encoding="utf-8").strip()
    if not cp or not all(Path(p).is_file() for p in cp.split(os.pathsep)):
        raise SystemExit("Missing compiler dependency")
    repo = Path(__file__).resolve().parent.parent
    commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=repo, text=True).strip()
    raw = subprocess.check_output(["git", "show", f"{commit}:{SOURCE}"], cwd=repo)
    collaborators = {Path(path).name: subprocess.check_output(["git", "show", f"{commit}:{path}"], cwd=repo, text=True)
                     for path in COLLABORATORS}
    rows = []
    with tempfile.TemporaryDirectory(prefix="forge-mutation-") as temp:
        for name, source in variants(raw.decode("utf-8")):
            status, failed = execute(source, collaborators, cp, Path(temp) / name)
            rows.append({"id": name, "status": status if name == "baseline" else
                         ("killed" if status == "behavior-failed" else "survived"), "failedCases": failed})
            if name == "baseline" and status != "passed":
                raise SystemExit("Unmodified implementation failed behavioral baseline")
    passed = all(r["status"] == "killed" for r in rows[1:])
    report = {"schema": 1, "commit": commit, "source": SOURCE,
              "sourceSha256": hashlib.sha256(raw).hexdigest(), "cases": rows, "passed": passed,
              "limitations": ["Three targeted non-equivalent source mutants; no whole-app mutation score.",
                              "Standalone host JVM, no Android runtime or concurrency proof.",
                              "Compile and infrastructure failures never count as killed mutants."]}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    if not passed:
        raise SystemExit("Targeted product mutant survived")

if __name__ == "__main__":
    main()

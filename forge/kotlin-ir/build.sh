#!/usr/bin/env bash
set -euo pipefail
if [[ $# != 2 ]]; then
  echo "Usage: bash forge/kotlin-ir/build.sh COMPILER_CLASSPATH_FILE NEW_BUILD_DIRECTORY" >&2
  exit 2
fi
cp=$(cat "$1")
out=$2
[[ -n "$cp" && ! -e "$out" ]] || exit 2
mkdir -p "$out/classes/META-INF/services"
java -cp "$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
  -classpath "$cp" -jvm-target 17 -d "$out/classes" forge/kotlin-ir/ForgeIr.kt
printf '%s\n' forge.ir.ForgeRegistrar > "$out/classes/META-INF/services/org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar"
printf '%s\n' forge.ir.ForgeCommandLine > "$out/classes/META-INF/services/org.jetbrains.kotlin.compiler.plugin.CommandLineProcessor"
jar cf "$out/forge-ir.jar" -C "$out/classes" .
cat > "$out/Fixture.kt" <<'KOTLIN'
package fixture
fun target(x: Int): String = x.toString()
fun target(x: String): Int = x.length
fun probe() = target(3)
KOTLIN
java -cp "$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
  -classpath "$cp" -jvm-target 17 -Xplugin="$out/forge-ir.jar" \
  -P "plugin:forge-ir:output=$out/fixture.jsonl" \
  -d "$out/fixture-classes" "$out/Fixture.kt"
python3 - "$out/fixture.jsonl" <<'PY'
import json, sys
rows = [json.loads(line) for line in open(sys.argv[1], encoding="utf-8")]
assert rows[0]["schema"] == 1 and rows[-1]["end"] is True
assert rows[-1]["calls"] == len(rows) - 2
assert any(r.get("target") == "fixture.target" and r.get("symbolBound") is True
           and r.get("parameterClassifiers") == ["kotlin.Int"]
           and r.get("returnClassifier") == "kotlin.String" for r in rows)
print("Forge compiler IR overload resolution fixture passed")
PY

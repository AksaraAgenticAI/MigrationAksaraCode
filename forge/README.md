# Aksara Forge
Frontier AI-native engineering infrastructure. Development-only; no application UI, runtime dependency, model, provider, telemetry or extra release pipeline.

## Start here
1. Read [Constitution](CONSTITUTION.md).
2. Run `node forge/forge.cjs plan android-native/app/src/main/java/...` or pass actual changed paths. Read the returned playbooks and canonical contracts.
3. Use `node forge/forge.cjs audit` for repository-wide inventory and investigation candidates. Use `node forge/forge.cjs validate` and `node --test forge/forge.test.cjs` to check the harness.
4. For cross-system work, follow [root audit](skills/root-audit/SKILL.md); use [evidence and checkpoint](EVIDENCE.md).
5. Read [baseline findings](ROOT_AUDIT.md), [decision ledger](DECISIONS.md), and [capability ledger](CAPABILITIES.md). Revalidate historical observations on current source.

The machine-readable routing and canonical references are in [registry.json](registry.json). The existing UI contract remains authoritative for visual rules. Existing CI, tests, SBOM, runtime and performance infrastructure remain authoritative for their domains. The router is a deterministic recommendation, not an AI orchestrator or proof of coverage. No agent auto-discovery is assumed; AGENTS.md explicitly points here.

## Frontier target
Level 7 is a target, not a certified achieved maturity. Add capabilities only with demonstrated value, compatibility, cost and evidence; use existing tools first. Runtime/device tests, independent review, external model benchmarks and continuous monitoring require real execution environments and explicit budgets. Never fabricate scores or silently close open findings.

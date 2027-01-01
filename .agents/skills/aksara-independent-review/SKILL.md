---
name: aksara-independent-review
description: Independently review Aksara changes against actual code and acceptance criteria; the implementer must not be the sole reviewer.
---
# Aksara Independent Review
- Review the diff at a pinned HEAD; commit titles, PR text and implementer claims are leads, never proof.
- Verify each acceptance criterion in code, trace execution paths, and classify findings P0-P3 with file/line evidence.
- Check locked protections: Liquid Glass kernel/AGSL, E5, memory, Askesis, Cortex, ILMU/Free Fallback, functional Explore, Bisik/Sara, typography, navigation, response length, no R8.
- Distinguish implemented / partially implemented / tests passed / device verified / blocked / not implemented.
- Never weaken tests or checks to obtain green status. Report residual risk and exact blockers.

# Repository development instructions

## Mandatory Global UI Compliance Audit

Before adding or changing any Android UI, read [Aksara Global UI Design Contract](docs/GLOBAL_UI_DESIGN_CONTRACT.md). Use the existing shared Liquid Glass, Liquid Glass Focus, AksaraMotion, typography and native icon registry. Do not introduce gold, white optical outlines, symbol/emoji icons, remote icon URLs or independent modal engines.

Every UI PR must pass the automatic Global UI Compliance Audit in Android Source Checks and include manual review evidence in the PR checklist. Report physical-device testing honestly; do not claim a visual pass from source checks alone. Do not bypass the check or change the locked design without explicit owner approval.

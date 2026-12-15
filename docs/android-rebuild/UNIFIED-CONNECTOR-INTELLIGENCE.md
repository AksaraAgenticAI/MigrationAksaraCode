# Aksara Unified Connector Intelligence

Status: owner-locked planning draft, 2026-12-15 04:25 UTC. Separate from Memory PR #201. No production implementation authorized by this planning update. Audit and improve existing MCP/connector infrastructure; add only verified missing capabilities.

## Physical evidence and source audit
- Owner screenshots: GitHub OAuth displays Authorized · review tools; Discover tools produces a review list including create_repository, get_me, get_team_members, get_teams, search_code, search_commits, search_repositories, search_users. Approve & connect not yet completed in evidence; actual tool execution unverified. Screenshots are partial, not a complete inventory.
- Dynamic Island previously displayed MCP authorization required while UI showed authorization. Investigate whether this reflects pending tool approval or stale/incorrect state; do not assume OAuth failure.
- Source reviewed at main 5bc70eec48a750d6d34669998ef1ad5ddc180d88: McpConnectorCatalog.kt uses https://api.githubcopilot.com/mcp/; StreamableMcpClient.kt has no GitHub-specific X-MCP-Toolsets header, supports paginated tools/list, caps total tools at 128 and pages at 16, and skips invalid names or unsupported schemas. McpIntegrationService.kt and McpConnectorCatalog.kt restrict approved tools to 64. These are potential limitations, not proof of the physical catalog's exact cause.
- Official GitHub MCP reference: https://github.com/github/github-mcp-server . Verify current remote toolset configuration, authorization scopes, supported schemas and available capabilities against upstream documentation and actual authorized discovery. No assumed parity with tools unavailable to the account.

## Owner-locked scope
1. Full Toolset Discovery: audit GitHub default and opt-in toolsets, permissions, endpoint configuration, pagination and schema compatibility; inventory raw, compatible, approved and executable tools separately. Include repository, PR, issues, Actions, security and releases where actually available.
2. Dynamic Tool Registry: reuse existing MCP registry and encrypted connector registration; discover and refresh tools without hard-coded catalog assumptions. Reconcile removals/changes and approvals safely. No duplicate adapter or registry.
3. Automatic Capability Detection: identify actual server, tool schema, read/write characteristics, provider support and authorized account/repository scope. Diagnose unavailable or incompatible tools instead of silently presenting incomplete capability.
4. Adaptive Tool Selection: expose only task-relevant authorized tools to the active model under its actual context/tool budget; support retrieval of additional tools as needed without permanently hiding available tools. Reuse existing provider routing and execution pipeline.
5. Scalable Tool Catalog: audit the 128/64/16 limits and other hidden caps, replace arbitrary bottlenecks with paginated/resource-aware handling where justified. Preserve real protocol, security, response-size, timeout and memory safeguards; never truncate silently or allow unbounded untrusted responses.
6. Approval experience: provide explicit user-selected Allow All for currently discovered compatible tools alongside individual selection. Show scope and count before consent. Do not auto-authorize newly discovered or materially changed tools; do not grant OAuth scopes or bypass repository permissions. Keep execution approval for data-changing actions and existing write-replay protections. Audit read-only approval flow without weakening current controls.
7. Lifecycle and verification: distinguish OAuth authorized, review pending, connected and execution failure states; ensure Dynamic Island and existing Liquid Glass UI reflect actual status. No global redesign. Apply shared improvements to existing connectors where compatible; GitHub first physical acceptance case. Preserve connector-specific protocol differences.

## Acceptance
- Compare server-advertised raw tool names/pages with compatible and approved registries; record counts and reasons for exclusions, using redacted diagnostics (no credentials).
- Test default and supported expanded GitHub toolsets with owner-authorized scopes, schema compatibility, pagination, catalogs beyond legacy limits, cancellation and reconnect, permission revocation, approval changes and provider parity.
- Validate actual read-only calls (identity, repository/PR/CI lookup), then separately approved reversible write tests in designated test resources; verify effects and prevent replay. No unauthorized repository edits.
- Test Allow All and per-tool approval, changed tool schemas, no privilege escalation, connection state and Dynamic Island accuracy; preserve prior functioning OAuth and other connectors.
- Measure model context/token overhead, discovery and selection latency, and resource usage against baseline; require CI and Android physical evidence, not vendor claims or green CI alone.
- Batch Execution & Consolidated Verification. Keep draft, no merge until authorized. PR #201 remains separate and unchanged.

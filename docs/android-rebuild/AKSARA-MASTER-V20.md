# Aksara master upgrade V1–V20: implementation and acceptance evidence

Base: development e7712a9cde54b78888b395637e72e13d2cb1cb9f.
Scope: Main Chat attachments and on-demand built-in official skills; Cortex UI only. No change intended to Cortex executable/installation code, OpenCode/Hermes controllers, core NativeSkillRegistryV9, or literary screens.

## Source inventory (raw SKILL.md candidates)
| Upstream | Count |
| --- | ---: |
| anthropics/skills | 20 |
| openai/skills | 44 |
| openai/plugins | 541 |
| NousResearch/hermes-agent | 185 |
| google-gemini/gemini-skills | 4 |
| microsoft/skills | 215 |
| huggingface/skills | 20 |
| vercel-labs/agent-skills | 9 |
| cloudflare/skills | 24 |
| netlify/context-and-tools | 48 |
| Total | 1110 |

Counts come from recursive GitHub trees at the pinned revisions in tools/official-skills-sources.json. They are not unique, approved, installed or tested skills. The builder reports every candidate and conservatively recognizes full MIT and Apache-2.0 license evidence; other or ambiguous licenses and unresolved files remain pending, not rejected on category/popularity grounds. All original SKILL.md bytes and governing notices for packaged entries are retained; additional text resources are included under the same verified license evidence. Scripts are inert assets. No upstream scripts execute. Binary assets and any more complex license obligations require separate review. Verify third-party notices and publisher trademark rights separately.

## Implementation and limits
- Existing attachment pipeline reused; distinct Photos/Videos/Audio/Files selection, MIME alias normalization, image validation, upload metadata and failed batch receipt cleanup.
- Manual official skills selection only, separate from native automatic skills. No automatic selection or injection of unused skills. Context is bounded and deduplicated by identity/content hash, selected assets are verified before loading. Scope guidance is provided as document reference, not arbitrary client system prompt; model-level adherence is not proven.
- Android uses existing document context contract for selected guides; local automatic execution shortcuts are not used while a plugin is active. Existing privacy constraints remain. Backend source is not in this repository: no proof of plugin-specific server hierarchy, provider fallback parity, reference/script tool execution, or all-provider compatibility. The current document route may require Gemini.
- UI: five-function popover, plus, manual capsules, search and org navigation, placeholder, locked Cortex initialization, static header, shared colors and bubble tints. Organization logo assets are not yet verified/included. Physical Android screenshots and contrast, popover refraction, and terminal/agent behavior have not been verified.
- Build integration generates the library before preBuild from fixed Git revisions. Runtime has no install download. CI records actual audit and registry; no claim of completed packaging until a successful run.

## Acceptance gates before merge
1. Full source and fixture tests pass.
2. Pinned upstream checkout and license inventory succeed; examine unresolved licenses/assets and source attribution; verified official logos added.
3. Android non-Cortex and Cortex variants compile; verify APK includes registry and licensed resources. Confirm actual storage.
4. Live gateway and all ten providers audited for modality and plugin context, safe fallback and conflict handling; no data leakage or unsupported tool claims.
5. On-device regression: attachment picker/read/send/stop/retry for photos, user audio/song, videos, docs; plugin choose/remove/multi-select/new chat; no change without selection; fixed runtime entry, consent/install behavior; four-surface UI parity and protected literary routes.
6. Benchmark actual memory, prompt budget, rendering and streaming; do not call V20 passed without evidence.

Status: partial implementation, review branch only. No merge, release or APK validation claimed.

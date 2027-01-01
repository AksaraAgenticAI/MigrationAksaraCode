# Finding your way around Aksara

The bottom bar has four destinations. Select **Chat** to return to a conversation, **Code** to work in Ubuntu, **Core** to change how Aksara responds, or **Explore** to open an application.

| I want to… | Where to go |
| --- | --- |
| Find a conversation or start over | Chat → Dashboard → Search Messages or New Chat. Pinned chats have their own section. |
| Find a Linux tutorial | Code → Dashboard → Search Tutorials. Workspace tools live in Explore → Cortex Ubuntu LTS. |
| Change writing preferences | Core → Persona → Edit. Saving preferences grants no extra tool permissions. |
| Check what Aksara remembers | Core → Dreaming Memory. Review, correct or forget individual notes. |
| Review model access | Core → ILMU, Aksara Free Fallback, Askesis or E5. For personal keys open Aksara Free Fallback → BYOK. E5 handles retrieval. |
| Change reasoning effort | Open Thinking Mode in the Chat composer. |
| Find a creative tool | Explore → Aksara Playground → application. |

## What changed on main

- [#339](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/339) and [#340](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/340) brought ILMU speech and streaming improvements. Voice Chat uses real-time recognition, a response from Adaptive AI and streamed synthesis. Malay is the default. English and Mandarin are available.
- [#342](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/342) simplified in-app backgrounds to static artwork and photos. Android system live wallpapers remain separate.
- [#343](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/343), [#346](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/346) and [#347](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/347) introduced the four destinations, moved model details into Core and separated the Askesis and E5 pages. Random Thoughts and Crazy Ideas are permanent pinned chats; Welcome to Aksara is the permanent unpinned welcome chat. Clear messages preserves these three local conversation anchors.
- [#348](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/348) added Bisik, the cream and caramel fennec in the workspace header. One ear stands upright and the other folds over. Bisik reflects activity in Chat, Code, Core and Explore. Settings and the chat list can cover the header. Dynamic Island still carries progress and Stop controls. Bisik is separate from Sara and does not select a provider.

Light is the new-install and reset theme. It uses warm cream with dark text and icons. Existing theme choices survive an update. Select Dark or Liquid Glass in Settings → Customize. The Stillness of Ivory is the default static artwork for Glass.

## Changes by build

Both changes below are merged in main at da91a04. Check the installed build before relying on them. Scope is the current native implementation, not full upstream parity.

### [#345 · Explore workflows](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/345)

Draft notes in Typewriter and save an editable DOCX. Sharing a saved file with Chat requires an explicit action. Discovery lists supported sources without opening records. Reading and disclosing a saved record still depend on availability, context settings and approval.

### [#349 · Identity and visibility](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/349)

The hotfix extends Bisik to the launcher, splash, shortcuts and About Aksara while preserving Cortex branding. It also updates shared product knowledge. A deployed gateway needs the matching data update before it can use those facts.

Check Search Messages, Search Tutorials and New Chat against their panels. Verify the active Explore category and bottom destination, then reopen Mochy and Editor in each theme after a restart. These are acceptance checks. See the PR for current evidence.

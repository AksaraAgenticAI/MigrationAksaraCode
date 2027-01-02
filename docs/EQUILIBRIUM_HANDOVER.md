# Aksara Equilibrium (08)

What the owner asked for, what was done and what is left. Nothing here was tried on a phone yet: section 08 of [PHYSICAL-QA.md](PHYSICAL-QA.md).

## Voice Chat lost the conversation when the chat changed

Reported on 2 January 2027 on a phone with Release 845: after New Chat the voice session went on, but the answers knew nothing of what was said before.

Root cause: each spoken question took its history from the open chat alone, and a change of chat also made the voice client forget. Now a session keeps the names of the messages that belong to it (`VoiceSessionContext`), and reads their words from the chats at each question. The conversation follows the person from chat to chat, each chat keeps its own history, and a deleted message is gone from the session too. Dreaming Memory, E5, Context Sharing and the audio pipeline were not changed.

## The caption showed formatting marks

An answer's `**heading**` appeared with its asterisks. The caption now shows plain words.

## Graph as a web

The rules are in the [UI contract](GLOBAL_UI_DESIGN_CONTRACT.md), section Graph.

- `GraphWeb.kt` spins a mirrored web and places each node where threads cross, in mirrored pairs, so that no name covers another. The same content always gives the same web.
- `GraphBisik.kt` is Bisik on the web. His pictures come from the rig: `bisik_rig.py -- --web`, then `bisik_web.py`, in `tools/living`. The header leaves him out while Graph is open.
- The card in Core holds three totals and no picture.

## A shorter Journal in Core

One card holds the title, the latest change of Aksara and View More, which opens the rest with a search. A pull down refreshes it instead of an icon. A second refresh within a minute no longer reports a failure when the first one succeeded. Nothing was taken out of the Journal. The approved picture of both: [Core](mockups/core-graph-journal.webp).
- Libraries named on the web are a choice from the full list; the card of Android Libraries, Go and Rust, Ubuntu and Node.js holds all of them.
- A web of more than 100 names, as Memory can have, uses a simpler placement so that thousands of memories open at once.

## Attachment and Audio as small menus

Done as in the locked mockups: [Attachment](mockups/attachment-menu.webp), [Audio](mockups/audio-menu.webp).

## ILMU Voice Data switch

On by default, like Context Sharing. On: no request card. Off: no audio and no reading text goes to ILMU, the phone's engine is used, and Voice Chat asks for the switch. An off choice stored by an old version is not brought back.

## Approvals in Main Chat

**Always Allow**, **Allow Once**, **Deny**, in that order. Always Allow is offered only when the engine names what it will remember and the project can be told apart from others; the card shows the full text of it. Saved approvals are listed in Cortex and can be taken back there. Proposals from outside content, connectors, private data and paid actions keep their own consent.

## Left for later

- Notes for project 08 in [AKSARA_SENTINEL.md](AKSARA_SENTINEL.md): weekly counts by kind of phone, trust as a criterion of the budget, the cost of a registration, measured waits.
- A sandbox for the programs an agent runs.

## Voice Chat read emoji aloud

The Listen button already left emoji out, but Voice Chat gave the reply to the voice as the model wrote it, so ILMU and the phone's engine said the names of emoji and could stumble on the marks of Markdown. `VoiceTtsText` now holds the one rule for both: `spoken` for Listen and `live` for Voice Chat. Only the voice goes without emoji; the caption, the chat and what was heard keep the text as it is. A part with nothing to say is not sent at all.

## Names in Graph were blots

A name is first cut out of the web with a thick stroke, then written. A measured line of Compose keeps the style it was last drawn in, so the letters were written with that stroke too. They are now asked for filled, and `GraphUiTest` compares the two drawings pixel by pixel.

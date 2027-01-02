# Handover to Aksara Equilibrium (08)

Findings kept for project 08. Nothing here is implemented, and 08 starts only when the owner says so, in a pull request of its own.

## Voice Chat loses the conversation when the chat changes

Reported by the owner on 2 January 2027, on a physical phone with Release 845 (94501).

| | |
|---|---|
| Steps | Start Voice Chat and talk. Without ending the session, open New Chat or another chat. Ask about what was just said |
| Seen | The session and its timer go on, but the answers know nothing of the conversation before the change. Dreaming Memory still works: saved preferences were known |
| Expected | Same Voice Session, same conversation context |
| Conditions | Context Sharing was on. It is not the cause to change |
| Works, and must stay as it is | Voice Chat itself was stable for almost 20 minutes. Dreaming Memory, E5 and the audio pipeline are not to be changed |

Root cause: **not examined yet**. The first step of 08 is to find out in the code which chat the context of a spoken question is taken from, and when.

To decide with it:

- What a spoken question carries after the change: the whole conversation of the session, and how it stays within the model's context.
- What is written to which chat, so that the history of each chat stays true.
- What happens when the earlier chat is deleted, or its data erased, while the session is still on. Deleted words must not come back through the session.
- The Shared Brain, which today lets Aksara explain the loss as intended behaviour.

## The Voice Chat caption shows formatting marks

Seen in a screenshot of the same release: a heading in an answer appears in the caption with its asterisks, as `**2. Voice context**`. Small. Not examined.

## Graph as a web (mockup version 3, locked by the owner)

The owner asked for this redesign of the Graph for 08. The locked mockups are [Open Source](mockups/graph-open-source.webp), [Explore](mockups/graph-explore.webp), [a pressed work](mockups/graph-mochy.webp), [its card pulled up](mockups/graph-mochy-sources.webp) and [a pressed part](mockups/graph-voice-chat.webp). Memory follows the same form: topics and chats with their number of memories, and a pressed topic lists each memory with its date, time and chat.

- Tabs in this order: Open Source, Explore, Memory.
- Removed: "Colour by", the "Direct integration" and "Shared dependency" key, the small play button with its date, the full screen button and every play button. The bars of Memory stay.
- Aksara in the middle is a web and the other nodes sit on its threads. A spider walks along the threads at random by itself. It must not take touches, and it stands still with Reduce motion.
- More information and a source for every part: licence and developer under each work, purpose and links under each part. A pressed node becomes the middle of its own web, and its card lists what it holds with the source of each.
- All lines of text stay visible at the ordinary zoom, as in the mockups. The owner zooms in to read the small ones.
- The [Graph card in Core](mockups/graph-core-card.webp), also locked: the same size and the same icon on the left as now, with the web and the walking spider in place of the small graph. The spider moves only while the card is on the screen.
- Four parts of Mochy have no source address in `android-native/ci/license-rules.json`: HPFloat, EEL2 and WDL, libsamplerate, MIT KEMAR HRTF. Find them before the list promises a source for every part.

## Attachment and Audio become small menus (locked by the owner)

The locked mockups are [Attachment](mockups/attachment-menu.webp) and [Audio](mockups/audio-menu.webp).

- A menu about half as wide as the screen and as tall as its four rows, in place of the full-width sheet. Attachment opens above the plus on the left, Audio above the voice button on the right.
- No title and no back button. A tap beside the menu or Back closes it.
- The whole background is blurred as it is now, so the menu alone is in focus. Keep the one shared modal and its blur; only the size and place change.
- Icons, names and order stay. The global UI contract needs the new form, and tests read `AttachmentsPopover.kt`.

## ILMU Voice Data gets a switch

The row in Settings, Privacy shows the word "On" and cannot be changed, while the rows around it have controls. The owner wants the same switch as Context Sharing, on by default.

- The switch must work. Off means that no audio and no reading text goes to ILMU. What dictation, Listening Mode, reading aloud, Live Translation and Voice Chat do then has to be decided for each; check first what each can do without ILMU.
- Old versions stored an off choice that the app ignores since ILMU became the default. An update must not bring that old choice back.
- It is fixed as always on in `tests/aksara-ilmu-secondary-voice.test.cjs`, `docs/PERMISSIONS.md`, `docs/android-rebuild/ILMU-VOICE-MIGRATION.md` and the privacy text of the app. Change them together with it.

## From Sentinel (07)

See "Notes for project 08" in [AKSARA_SENTINEL.md](AKSARA_SENTINEL.md).

## Main Chat engineering approvals

Owner decision for 08. Show **Always Allow**, **Allow Once**, **Deny** in that order. Use the existing card and Code permission path. Main Chat currently converts the decision to a Boolean in AutonomousCore and publishes once or deny. Carry a scoped choice through the full path before enabling persistence. Offer Always Allow only when the engine supplies a valid save scope. Show exactly what will be remembered and verify revocation, restarts and isolation across projects. Retain separate consent for external proposals, connectors, private data and paid actions. Ordinary player controls stay on the media route.

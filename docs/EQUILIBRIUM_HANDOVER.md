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

## From Sentinel (07)

See "Notes for project 08" in [AKSARA_SENTINEL.md](AKSARA_SENTINEL.md).

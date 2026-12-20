# Session storage v2 and E5-first episodic recall

Aksara is pre-release: existing development data is disposable, so neither change carries a
migration or compatibility layer. A device that still has `conversation.enc` simply starts empty.

## Session storage (`core/storage/SegmentedArchive.kt`)

- One AES-GCM file per session (`sessions-v2/seg-<session>-<digest>.enc`) plus an encrypted
  `manifest-v2.enc` listing session id, file, plaintext digest, message count and first/last time.
- A save serialises, encrypts and writes only sessions whose messages changed. Segments are
  content addressed, so a changed session is a new file; the **manifest rename is the single
  commit point**. A crash before it leaves the previous manifest and every file it names intact;
  a crash after it leaves only unreferenced files, removed by the next commit or load.
- Each blob is sealed with its role/file name as associated data (no swapping files), and the
  manifest records the plaintext digest of every segment.
- A corrupt or missing segment drops only that session (`SessionSnapshot.damagedSessions`). A
  corrupt manifest is rebuilt from the sessions (ordered by first message time; newest generation
  of a session wins).
- Deleting a session removes its file; tests assert deleted text is absent from every file.
- `SessionStore.sessionIndex()` (manifest only) and `loadSession(startId)` are the lazy-loading
  primitives. **`loadSnapshot()` still returns the whole history** because `ChatState.archive`,
  search and the session list consume it; moving those UI consumers to the index is the next
  step and was not done in this change.
- Pin/rename/bulk operations are unaffected: they are expressed as `save(messages, starts)` and
  only the touched sessions are rewritten.

## Episodic recall (`NativeEpisodicMemory.ranked`)

- Candidates come from E5 nearest neighbours in the existing encrypted vector index (one query
  embedding, no archive text embedded on this path), mapped back onto **live** archive turns.
  Lexical overlap fills remaining places, and is the whole answer when the index is cold,
  failing, empty or partial.
- Eligibility is decided from the canonical archive (complete turns, not superseded by a
  `FactStamp`, not private, not excluded), so a deleted turn cannot resurface through a stale vector.
- Used only by explicit/implicit archive recall; the normal chat path is unchanged.
- The trigger phrases that decide a message is a recall request are still pattern based and
  unchanged by this work.

## Recall without phrase triggers

Natural recall ("what did I tell you about X", "my first message") is no longer parsed. Those turns
use the normal pipeline, where the E5 index (lexical fallback when it is cold) supplies the most
relevant archived turns as context and the selected provider answers. No extra provider request is made.

Only two literal command prefixes remain, because they are a consent protocol rather than intent
detection: `ingat sesi lama:` searches locally and shows the excerpt on the device, `rujuk sesi lama:`
lets an eligible excerpt join the provider request. Removed: the natural-language recall regexes, the
implicit recall probe, the whole-archive first/last-message interceptor and the active-session
first/last-message interceptor. Deletion integrity is unchanged: recall maps index hits back onto live
archive turns, so a deleted turn cannot come back through the derived index.

Known limitation: an exact "first/last message across every session" answer now depends on the
provider seeing the relevant turn through E5 retrieval; it is no longer guaranteed verbatim.

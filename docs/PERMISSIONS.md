# Permission inventory

A new installation opens Main Chat and asks for nothing. A feature asks for its own permission when it is used, through `AksaraPermissions`, which allows one Android dialog at a time.

Shared behaviour: a refusal returns to the same screen and leaves every other feature working. A background or passive caller never asks twice after a refusal. When Android no longer shows its dialog, pressing the feature's own control opens Aksara's page in Android Settings. State is read again on every resume, so a change made in Settings applies at once.

## Asked while using a feature

| Permission | Owner and entry points | Asked when | If refused | Android | Before P1.5 |
|---|---|---|---|---|---|
| `RECORD_AUDIO` | Voice Chat, Voice Notes, dictation and hold-to-talk in the composer, Live Translation | The microphone control is used | Typing continues; no audio is recorded or sent; Camera records without sound | All | Asked in a sequence at first launch |
| `CAMERA` | Attachment → Camera, which opens the phone's own camera app | Camera is chosen | Main Chat says the camera needs permission; choosing Camera again asks again; other attachments still work | All | First launch |
| `ACCESS_COARSE_LOCATION` | Weather; prayer times and public holidays in Today; the weather widget, which reuses the last position for up to three days and never takes a new one; a location action in chat | Current location is chosen, or a request needs it | The saved or manually chosen place is used | All | First launch |
| `ACCESS_FINE_LOCATION` | The prayer zone of the current place, which needs a precise position near a zone boundary | Together with approximate location | The zone follows the approximate position, or the one chosen by hand | All | First launch |
| `BLUETOOTH_CONNECT` | Voice audio routing | A Bluetooth output is chosen or used in Voice | The phone speaker or earpiece is used | 12+ | First launch |
| `POST_NOTIFICATIONS` | Deep Research, autonomous tasks, model and update downloads, Cortex agent | Offered once when such work starts | Work still runs; its notification is hidden | 13+ | First launch |

ILMU is the primary/default speech engine. Microphone permission is not an API key: active cloud voice sessions transmit PCM and selected reading text via the authenticated Aksara Netlify gateway, whose ILMU credential remains server-side. ILMU Voice Data is a switch in Privacy, on by default (an OFF of much older versions does not count). Off means that no audio and no reading text goes to ILMU: dictation, Voice Notes, Live Translation, Listening Mode and reading aloud use the speech engines of the phone, and Voice Chat, which needs ILMU, offers a button that turns the switch on. Turning it off ends a running Voice Chat. While it is off, the speech service of Android, which may use its own network, is offered and never taken up by itself. Android microphone permission and system speech fallback consent remain independent. External Voice shortcuts open an inert, owner-confirmed Start screen; no microphone is activated by an external launch alone. Explicit local-only engine choices remain respected. Older saved recordings are not uploaded in the background; transcription of an existing recording is user-triggered. Stop, permission withdrawal and leaving a microphone session close its capture. Offline speech and local recording are still available.

Location is foreground only. `ACCESS_BACKGROUND_LOCATION`, contacts, calendar, SMS, notification-listener and accessibility permissions are not declared. Mochy declares scoped audio-media access. Earlier builds also asked for `READ_CALENDAR` at launch; Malaysian events in Today come from public sources, so it was removed.

## Special access

| Access | Owner | Asked when | If refused |
|---|---|---|---|
| `MANAGE_EXTERNAL_STORAGE` | Cortex Storage, and a Cortex command that asks for it | The user presses Allow Access in Cortex Storage; Android Settings owns the switch | Cortex keeps its private workspace; Android's file picker still works everywhere else |
| `REQUEST_INSTALL_PACKAGES` ("install unknown apps") | Update, in Settings and Cortex Settings | A verified Aksara release is about to be installed and the user presses Allow Installation; Android Settings owns the switch, and Android's ordinary installation confirmation is required; an explicit verifier or device-policy refusal ends the attempt without automatic retry | Nothing is installed; the verified download stays for a later attempt |

## Dashboard applications

Each asks for its own permissions, from its own screen, when its feature is used. They share Aksara's identity and ordinary app UID in Android, so permissions are package-wide, not separate per-process security grants. An isolated service is a distinct OS sandbox; process names alone are not. Cortex guest clipboard, browser, sharing and settings requests need a visible one-shot owner approval; status/battery/storage metadata stays direct.

| Permission | Application | Use |
|---|---|---|
| Android's VPN consent | Warden | Protection starts only after the person turns it on and accepts Android's dialog |
| `QUERY_ALL_PACKAGES` | Warden | Lists the installed applications so that rules can be set for each. Granted at installation |
| `FOREGROUND_SERVICE_SYSTEM_EXEMPTED` | Warden | Keeps the local VPN running. Granted at installation |
| Usage access | Warden | Data use per application while protection is off. Android Settings owns the switch |
| `CAMERA` | Warden | Scans a WireGuard QR code |
| `RECORD_AUDIO` | Editor, Mochy | Records a voiceover; recognises a song when asked |
| `SYSTEM_ALERT_WINDOW` | Stream, Mochy | Popup player and floating lyrics. Android Settings owns the switch |
| `READ_MEDIA_AUDIO` | Mochy | Songs already on the phone |
| `BLUETOOTH_CONNECT` | Mochy | Resumes on, and names, the connected headphones |
| `ACCESS_LOCAL_NETWORK`, `CHANGE_WIFI_MULTICAST_STATE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Mochy | The device link, off until a device is paired |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Mochy | Offered for playback that Android keeps stopping |
| `POST_PROMOTED_NOTIFICATIONS` | Mochy | Lyrics as a live update on Android 16. Granted at installation |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Stream, Mochy | Playback off screen. Granted at installation |
| `READ_EXTERNAL_STORAGE` (through API 32) | Mochy | Local music on Android 12/12L; unused legacy write permission removed (minimum API 31) |
| `POST_NOTIFICATIONS` | All | Playback, downloads, exports, protection status |

## Granted at installation

| Permission | Used by |
|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | Chat, providers, downloads, connection status |
| `VIBRATE` | Touch feedback |
| `USE_BIOMETRIC` | Access Lock |
| `MODIFY_AUDIO_SETTINGS` | Voice output routing |
| `FOREGROUND_SERVICE`, `WAKE_LOCK` | Work the user started that continues off screen |
| `FOREGROUND_SERVICE_DATA_SYNC` | Chat response, model download, update download |
| `FOREGROUND_SERVICE_MEDIA_PROCESSING` | Media generation |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Cortex runtime |
| `RECEIVE_BOOT_COMPLETED` | WorkManager and Mochy |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Reading aloud |
| `FOREGROUND_SERVICE_MICROPHONE` | A Voice Chat that goes on behind other apps and a locked screen, with a notification and Stop |

## Evidence

- `AksaraPermissionsTest`: queueing, refusal, permanent refusal, interruption, revocation, offers made once.
- `tests/aksara-storage-access.test.cjs`: launch contains no permission request; storage access stays in Cortex.
- Packaged release manifest permission/export policy is verified in CI, not inferred from the main source manifest alone.
- Dialog behaviour differs between manufacturers and still needs a check on a physical phone.

## Without a permission

The phone's registration with the Aksara gateway uses a key in the Android Keystore. It needs no permission and shows nothing. Android's attestation for it names the application, its signing certificate and the state of the system; Aksara does not ask for serial numbers or other device identifiers.

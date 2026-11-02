# App diagnostics

[Русский](LOGGING.ru.md)

Open **Settings > Logs** to inspect or export diagnostics. Automatic logging is
enabled by default for new and existing installations unless you turn it off.
The choice survives app restarts. Turning it off stops new entries and retains
the existing journal; **Clear logs** removes saved diagnostic history.

Like IgnorantShuffle, Carriex keeps two rotating files of up to 2 MB each in its
private app storage. A bounded worker queue writes them off the UI thread.
Logging storage failures are shown on the Logs page and do not stop messaging.
Live view retains the latest 200 events. Saved history loads the retained files;
search and filters examine that snapshot, with up to 200 matches displayed.
Choose Live to resume refreshing. Full export includes both retained files.

Events cover app lifecycle, authentication, HTTP status/timing, WebSocket changes
and reconnects, message send/retry results, inbox policy synchronization,
acknowledgement retries, group errors, notification checks and update operations.
Uncaught Java exceptions are written before delegating to Android's normal crash
handler. Exception classes and code locations are retained, while exception
messages are excluded. Native crashes and OS process termination may not leave a
Java crash entry.

Logs omit message bodies and ciphertext, keys, tokens, signatures, contact/group
names, raw server addresses and raw device/message IDs. Per-install salted
references correlate events without exporting those identifiers or the salt.
The diagnostic header includes app/Android/device versions, language, notification
and battery access, polling interval, server count and log storage/drop status.
Event timestamps use UTC.

**Copy summary** copies the header and recent events. **Export full log** opens
Android's Save As picker, as in IgnorantShuffle. Choose a folder and save the
suggested `Carriex-yyyy-MM-dd_HH-mm-ss.log` file. UTF-8 text is written in the
background; the journal is re-read after the picker returns, including after
activity recreation. Canceling does not export. No storage permission or account
is needed, and the app does not upload logs automatically. Exported copies remain
in the location you selected when you clear the app's private journal.

When reporting a bug, reproduce it, export the full log, and describe the action
and approximate time. For delivery issues, keeping logs from both phones helps
distinguish server acceptance, acknowledgement retry and receipt handling.

# Public app releases

The app checks `https://api.github.com/repos/khivus/Carriex/releases`
at most once a day on launch when automatic checks are enabled, without an account token. A private repository or a repository
without a release returns 404 and leaves normal startup alone. Publishing the
repository and a release enables the existing checker; no embedded secret is needed.
The build property `-PcarriexUpdateRepository=owner/repository` changes this source.

Publish a stable GitHub release with a numeric tag such as `v1.13.1`, a description
of its changes, and a **signed universal APK**. Its Android version name must
match the tag and its version code must exceed the installed app's code. The
current development version is `1.13.1`, code `15`. Use the same application ID
and signing key for every update. Android Studio's signed APK export can create
the release artifact; `assembleRelease` alone does not configure release signing.
Do not publish a debug APK. A single `Carriex-v1.13.1-universal.apk` is recommended;
ABI-specific assets may instead use Android ABI names in their filenames.

Settings > App updates opens the full-screen updater even when no release is
available. Adapted from IgnorantShuffle, it keeps actions pinned below scrolling
notes, with progress, cancellation, retry, Download/Install and Not now. Notes
render native Markdown headings, emphasis, links, lists, quotes, code, dividers
and horizontally scrolling tables. HTML and unsafe links stay inert; large notes
are bounded with a link to the full release. Automatic checks and optional preview
releases have their own switches. Stable releases remain the default.

Skip this version suppresses automatic prompts for exactly that tag; manual
checking can revisit it. Drafts, older tags, previews unless opted in, and releases
without a matching APK are ignored. Checks scan up to 1,000 release entries.
Downloads are bounded to the advertised size and 300 MB,
checked against GitHub's SHA-256 asset digest when present, and inspected for
package ID, increasing version code, minimum Android version and signing key.
Android requests install-source permission and shows its own installer; Carriex
does not silently install an APK. A failed or interrupted download can be retried.

The server's `/health` response separately reports its version and a small
compatibility manifest. App/server release numbers are independent. Protocol 3
and the advertised app-code range determine full, limited or incompatible use.
Absent metadata is shown as limited compatibility. The notice explains that
the app will work but some features may have issues. **Hide message** remembers
the choice for that server and app/server version; a changed version shows it
again. Compatibility status remains available in server details. Incompatible servers are
stopped before device authentication. Guidance links to app releases and asks
the server owner to update when appropriate. Server maintainers must review the
advertised range whenever they change the protocol or support a new app release.

Live downloading and installation from GitHub can be exercised after a newer
signed release is public. Local tests cover release selection, version ordering,
compatibility and Android UI independently of repository visibility.

## Release 1.12

App 1.12/code 13 includes delivery recovery, the Markdown updater, notification
setup prompts and automatic diagnostic logs. Update the relay to 0.7.0 first;
protocol 3 is unchanged, but older servers advertise a maximum app code of 12.
The existing setup revision, app identity and release signing key are preserved.

## Test the 1.10 to 1.11 update

Keep the signed GitHub **1.10** installed on the phone while building and signing
**1.11/code 12** with the same release key. Publish the signed 1.11 APK as a stable
`v1.11` release. Reopen 1.10 or use **Settings > App updates > Check for updates**,
review the app-lock release notes, download, allow this install source if Android
asks, and install. Saved identity, chats and servers should remain available.
Then open **Settings > App lock** in 1.11 to configure protection. This update keeps
the same setup revision and does not repeat completed onboarding.

The relay patch **0.6.1** advertises support for app code 12 without changing the
wire protocol. Update the relay first: older 0.6.0 advertises a maximum of code 11
and the app will stop an explicitly incompatible connection. Codes 10–12 use the
same protocol 3; codes 11 and 12 have full compatibility with relay 0.6.1.

# Port Test v3.10

## Settings tab (v3.10)
The top navigation now includes Testing, Records and Settings. All Fluke integration controls, direct Android Wi-Fi diagnostics, LinkWare adapter connection, cable ID export, CSV import and setup instructions are under Settings. Switching tabs does not disconnect an active adapter or reset testing progress. Viewer mode remains read-only; equipment connections are controlled by the tester.

## Direct Android Wi-Fi diagnostic (v3.9)
In the native Android APK, open Settings → Enable Fluke integration → Direct Wi-Fi to Android (diagnostic) → Test direct Wi-Fi. Connect the phone and Versiv 2 **main** to the same employer-approved Wi-Fi, then obtain the tester's IP under Tools → Network. Enter its private IPv4 address in the native dialog. Leave the optional TCP port blank unless Fluke confirms a specific port for your firmware. The app checks only that explicitly entered host on the phone's Wi-Fi subnet; it does not scan the network, send application commands, authenticate or change tester settings. A response is not proof of tester identity or a working test result connection. No response is inconclusive. Keep the tester idle while checking.

Fluke documents [local IP result transfer to LinkWare PC](https://www.flukenetworks.com/knowledge-base/linkwaretm-pc-10x/connect-versiv-ip-address) and [secure Versiv 2 network connectivity in LinkWare PC 11.8](https://www.flukenetworks.com/knowledge-base/release-notes-linkware-pc). No supported Android SDK or local result-transfer protocol has been verified, so direct automatic RX/TX downloads are not implemented. Do not bypass tester authentication or site network controls. The web browser displays setup information but cannot invoke the native diagnostic. Manual testing, authorized adapter integration and CSV import are unchanged.

Build/download the Android APK from [GitHub Actions](https://github.com/inevitableworry/Port-Test/actions/workflows/android.yml). The APK is not hardware-tested; Android network permission policies and Wi-Fi client isolation can affect results.

## Optional Fluke Versiv 2 integration (v3.8)
Manual RX/TX testing remains the default. In Testing, assign a building and MDF room and select your rack. Then open Settings and turn on **Enable Fluke integration**. Download the cable ID list and use those exact IDs in your authorized LinkWare project. IDs are unique to the browser and rack; keep using the same browser and preserve its local storage. Odd-numbered fibers are RX and even-numbered fibers are TX within each U, subject to physical polarity verification. Never assign a duplex overall result to both fibers unless individual results are established.

On Versiv 2, choose **SYNC** from Home, configure an approved Wi-Fi network, sign in to LinkWare Live, select your project and sync. Save tests and sync again to upload results. The tester interrupts Wi-Fi during tests; this is not live streaming. [Fluke sync instructions](https://support.linkwarelive.com/hc/en-us/articles/115009336668-How-do-I-sync-a-tester-to-LinkWare-Live).

- **CSV:** Import the synchronized project into LinkWare PC and export a CSV report. Normalize the report if needed so it contains a separate row per fiber and unique `Cable ID` and `Result` columns (PASS or FAIL only). In Port Test, choose **Import LinkWare CSV**, review the count and confirm. Raw proprietary FLW files and combined duplex results are not supported.
- **Automatic connection:** A site-authorized service using the actual Fluke developer API must expose an HTTPS GET endpoint returning `{"results":[{"cableId":"<exact generated ID>","status":"PASS"}]}`. Enter its URL under **Wireless connection and setup**, then **Connect**. The app polls every 15 seconds while open, and stops on errors, rack changes, or viewer mode. The adapter must be deployed separately; Fluke credentials and proprietary API details are not included. Same-origin cookies may be used; cross-origin endpoints need explicitly authorized CORS and private-network access. Do not use a public unauthenticated feed or embed credentials in URLs. A successful connection means the adapter returned valid JSON, not that the physical tester was independently verified. Use the internal authorized deployment rather than uploading employer test data to public services.
- Only untested matching fibers are filled; conflicting duplicates and ambiguous statuses are skipped. Existing results are preserved. Auto-advance and paired/admin synchronization use the existing app state. Disconnect before retesting or clearing results; reconnecting can read previously saved results again. Review the tester project and feed before reconnecting.

JavaScript syntax and isolated ID mapping, existing-result protection, conflict rejection and repeat suppression checks passed. Real Fluke hardware, LinkWare CSV variants, API credentials and end-to-end adapter connectivity have not been verified.

Mobile-first MDF rack testing: 52 rack units, four A–D cassettes per unit, 12 LC connections per cassette (2,496 total).

## Records and rack deletion (v3.7)
The top Testing / Records tabs switch between live testing and a searchable list of all locally saved racks grouped by building and MDF room. Records shows pass/fail/untested counts, completion percentages and a read-only per-unit view of all four cassettes, fiber labels and previous port results. Export any rack directly without changing the active rack. Open rack returns to testing. Delete rack is available in both rack management and Records, requires confirmation, and commits the new local storage state before removing data from memory. Deleting the active rack selects a remaining rack; deleting the last rack creates a fresh, unassigned empty rack. Viewer mode is read-only and additionally shows the partner's active rack. Central synchronization, when deployed, sends the updated rack collection, including deletions. Cross-device records still require the central administrator service. Both English and Spanish and both themes are supported.

## Continuous fiber numbering (v3.6)
Every rack unit has 96 numbered fibers: cassette A 1–24, B 25–48, C 49–72, D 73–96. Each of the 12 duplex LC positions per cassette has an odd-numbered RX and even-numbered TX fiber. Numbering restarts at 1 in the next rack unit. Front and rear views, paired viewers, private and central admin views, locate and progression text show the numbers. The CSV adds a Fiber Number column; existing CSV files without it still import, and mismatched supplied fiber numbers are rejected. Existing test results and labels are unchanged.

## Central admin (v3.5) — deployment required
An authorized internal deployment automatically synchronizes every technician's local saved rack collection, name, role, active work location, results, labels and testing progress. No pairing, group code or worker account is required. Admin opens **Admin** and unlocks with the deployment's administrator password; all saved racks from all synchronized devices are then available, including the last saved data of offline devices. The admin view is read-only and refreshes every four seconds. Offline edits remain local until the device reconnects. Device/browser identities are represented by private cookies, not verified employee identities.

**Do not deploy this service on the open internet.** Use an employer-authorized private network/VPN, HTTPS reverse proxy and restricted access to the database. Configure a strong unique admin password (16+ characters); do not commit credentials or database files. The private network is the worker enrollment boundary. No public broadcast feature is enabled. GitHub Pages and the bundled Android WebView remain local/manual-pairing clients; use the internal hosted web app in the device browser for central monitoring. Existing local data on a different origin must be imported via CSV (one rack per file). The central server does not collect audio.

Local development:
```sh
python -m pip install -r requirements.txt
export PORT_TEST_ORIGIN=http://localhost:8080
# Set PORT_TEST_ADMIN_PASSWORD securely in your environment, never in source control.
python server.py
```
For production, set PORT_TEST_ORIGIN to the exact internal HTTPS origin, PORT_TEST_DB to a protected persistent database path outside the repository, and PORT_TEST_ADMIN_PASSWORD to a secret from your hosting environment. Run `waitress-serve --listen=127.0.0.1:8080 server:app` behind the HTTPS reverse proxy. Back up the SQLite database and establish appropriate retention/access policies. Keep all workers on the same internal origin. The former private peer-to-peer group is still optional and separate from the central administrator. This service is source code only until deployed; it is not hosted by GitHub Pages.

## Named racks and rear fiber mapping
- Create up to 50 independent 52U rack profiles with **+ Rack**, then rename any rack or rack unit. The physical U number remains fixed.
- Switch between **Front · LC testing** and **Rear · Incoming fibers**. The rear view supports a rack rear name, a rear unit name, an incoming trunk label per cassette, and a fiber identifier per logical LC connection.
- Rear fiber positions use the same logical LC numbers as the front. Verify the physical cassette's polarity and connector mapping before labeling.
- The tester can edit names and labels; the paired viewer receives the active rack and its labels and can highlight the corresponding port on either side.
- CSV export includes names, rear labels, incoming trunks, fiber IDs and test status for the active rack.
- Existing v2.0 results on the same origin migrate to the first rack. Both devices should use v2.5 (compatible with v2.4) to pair.

## Live sync repair and supervisor view
- Pair using v2.5 (or compatible v2.4) on both devices. The data channel uses PeerJS binary serialization for large snapshots. Revision acknowledgments, a 4-second recovery check, and Refresh live data help recover missing updates.
- A viewer is not considered synchronized until a valid full rack snapshot is received. The tester shows the last acknowledged revision. Locate follows the exact RX or TX path and scrolls it into view.
- On a third device, choose **View all pairs**, then **Start monitoring**. Copy the private supervisor group code. On each User 1 device, enter that same code in **Supervisor monitoring** and choose **Share with supervisor**.
- The dashboard shows all testers sharing that group, whether each has a paired viewer, active rack name, counts, directional results and live locate. Select any pair to inspect its rack. It is read-only; it does not receive audio. No login required.
- This is opt-in monitoring rather than public/global discovery. Static GitHub Pages does not host a session registry; the supervisor browser must stay open, and testers must share the group code. Do not distribute group codes outside authorized staff. If the dashboard is closed, create a new code and reconnect testers.
- The v2.3 local rack data key is unchanged. Real-device connectivity and deployment are not verified.

## RX and TX tracking
Every logical LC port has two independently selectable directions: RX (receive) and TX (transmit). This provides 96 directional paths per U, 24 per cassette and 4,992 per rack. Front testing, rear labels, directional highlights, synchronization and CSV export all distinguish RX from TX. Direction labels are logical relative to the connected equipment; verify actual connector type, fiber count and polarity before assigning them.
Existing port-only pass/fail and shared fiber labels are preserved as prior values. New directional results start untested because earlier records did not identify which direction was tested. Statistics count directional tests only. Both devices should update to v2.5; the v2.4 wire protocol is unchanged.

## English and Spanish (v3.3)
In Profile & team, open Edit name, availability & language and select English or Español. First-use profile setup shows the selector. The choice applies immediately and is saved per device, so partners can use different languages. Menus, testing guidance, location and pairing controls, supervisor dashboard and microphone status are localized. User-entered labels and names, identifiers, RX/TX, and the CSV schema/status values remain unchanged for interoperability. Voice is not automatically translated. Native Android system dialogs use the device's system language.

## Building and room hierarchy (v3.2)
On first use, Work location opens the setup form. Enter the building number (RPL prefix) and room number (MDF prefix), for example RPL01 / MDF101. Numbers preserve leading zeros. Assign current rack retains all existing names, labels and results; Add new location opens an existing matching room or creates an empty first rack for a new room. Building and room dropdowns filter the rack dropdown. New racks inherit their selected location. Existing unassigned racks remain accessible, and moving an assigned rack requires confirmation. Building and room are saved locally and included in CSV imports/exports and live snapshots to paired viewers and supervisors. Older CSV files without location columns inherit the current rack's location. The existing 50-rack limit applies across all buildings and rooms. No new server or login is required. Update all devices to v3.2 to see location labels.

## Light mode and duplex-port progression (v3.1)
Use the header's Light mode / Dark mode button to switch themes. The preference is saved on each device independently.
Auto advance highlights the complete numbered LC port (RX and TX together). Test the directions independently with the Pass/Fail/Cycle/Clear modes, or use Pass both / Fail both when both directions have the same result. The guide stays on the port until both directions are tested, then advances by one numbered port. A mixed RX pass/TX fail is valid. Tap a different port to reposition the guide without changing its result; Locate remains a separate directional highlight. The viewer and supervisor receive the entire port position. Update all devices to v3.1 for matching visuals. Local data and pairing wire protocol remain compatible.

## Auto-advance testing guide and compact layout (v3.0, superseded by v3.1)
Enable **Auto advance** in the rack toolbar. The cyan CURRENT highlight starts at the first untested path in the selected unit; tap any RX/TX tile or use a cassette's Start here button to reposition it. Pass current or Fail current records that direction, then advances RX → TX → next LC port → next cassette → next lower rack unit. At U1 cassette D LC12 TX, the sequence stops. Turning auto advance off restores manual test modes. Yellow Locate remains independent and can coexist with the cyan progress highlight. The paired viewer receives the current position and can turn Follow progress on/off; the supervisor sees the current test and can follow activity. Auto advance preference is saved locally; the cursor is recalculated when switching racks or reloading. Profile name and availability, manual pairing, and group controls are collapsible to reduce screen space. Existing rack data and wire protocol remain unchanged.

## Online user directory and code-free pairing (v2.9)
Join the same supervisor group to see named online technicians and their availability in the Other online users dropdown. A standalone technician can enable **Available for automatic pairing as User 1**. Another standalone technician selects that available name to connect automatically as User 2; no pairing code is typed. The supervisor routes the pairing request privately, and the selected technician's rack remains the source of truth. Existing pairs cannot be interrupted, and users who have not opted in are listed but cannot be automatically paired. The group code is still required for initial group membership. A viewer who joined from the group automatically rejoins that group on ending the pair. The supervisor browser must remain online. No login or new server required; the feature requires v2.9 participants and supervisor, while manual pairing retains the existing wire protocol.

## User profiles (v2.8)
Every user can enter or edit their name in the **Your profile** panel at the top. The name is saved locally on their device, automatically restored on reload, and shared with their paired partner and authorized supervisor group. User 1 and User 2 see one another's names in their session, and the supervisor sees both names on the pair card. Standalone workers retain their individual names. No login is required; names are self-reported, not verified identities. Existing wire protocol and rack data are unchanged.

## Supervisor monitoring for all users (v2.7)
On the admin device, open **View all users** and start monitoring. Any standalone tester or User 1 can enter the shared supervisor group code under Supervisor monitoring without pairing with User 2. An optional technician name identifies their feed. The dashboard shows paired, waiting-for-viewer, standalone and disconnected states, with the active rack's live RX/TX pass/fail results and locate highlights. Monitoring uses an independent peer connection and continues when a tester starts or ends pairing. Joining as User 2 stops sharing local tester work. Stop sharing disconnects the feed. No account or login required; workers must opt in with the group code and stay online. Existing wire protocol and local data remain compatible.

## CSV import (v2.6)
Select **Import CSV** and choose an exported Port Test CSV. Review the validated row and result counts, then import as a new rack (recommended) or explicitly confirm replacement of the active rack. One file represents one rack. Imported records restore rack and unit names, incoming trunks, RX/TX labels, directional results and prior port results. Older port-only exports preserve legacy status without guessing RX/TX. Malformed rows, duplicate connections, unsupported statuses and multiple rack names are rejected before storage changes. The file limit is 8 MB. User 2 cannot import; the tester's imported rack is synchronized to viewers and supervisors. The native Android source includes a document picker.

## Floating walkie-talkie (v2.6)
The mic icon is visible even before pairing; tapping it when disconnected scrolls to the pairing panel. Both devices can continue using the v2.4/v2.5 wire protocol.
The microphone now floats in the bottom-left corner including while scrolling. Tap it once to enable microphone permission, then hold to transmit and release to mute. Green means transmitting; a yellow outline means your partner is speaking. The small status panel shows voice readiness and a Disable voice control. No network protocol changes.

## Walkie-talkie voice
- Pair normally, then both technicians tap the floating microphone and grant microphone permission. Once voice is ready, hold **Hold to talk** to transmit and release to mute. Either user can speak while the other uses the rack interface.
- The microphone is muted between transmissions; **Disable voice** releases it. Losing focus, hiding the page, canceling touch, or disconnecting mutes the microphone. The app does not record voice.
- Audio travels through a separate encrypted WebRTC media connection to the paired peer, using the same signaling service. The speaking indicator is informational, not an exclusive radio floor; simultaneous talking is possible.
- Requires HTTPS (or the native wrapper), microphone permission and a working WebRTC audio path. If browser autoplay is blocked, tap **Enable audio**. Restricted corporate networks may block voice even when test sync works.
- Native Android requests RECORD_AUDIO only after the user opts in. Real-device audio and APK compilation remain unverified.

## Two-person testing
1. User 1 selects **Start testing session** and shares the private pairing code or invitation link.
2. User 2 selects **Join as viewer**, enters the code or opens the invite and connects.
3. User 1 marks each port green (pass), red (fail), or gray (untested).
4. User 2 sees the tester's live results and can tap a port to highlight it yellow on both devices. The tester's results cannot be edited by the viewer.
5. Both can follow the highlighted rack unit, or turn following off. The tester can continue locally if disconnected. Rejoin with the same code while the host session remains open to receive a fresh snapshot.

The tester's browser saves results locally; viewer data is session-only. Export CSV before clearing browser/app data. The standalone tester works offline after the first successful web load. Pairing requires internet access to PeerJS Cloud signaling and a viable WebRTC peer connection; restricted networks may block it. No server database is included. Do not use public pairing codes or upload confidential rack information to a public repository; test results are not committed to GitHub. Obtain employer authorization before using external signaling on a work network.

## GitHub Pages
Open repository Settings > Pages, choose Deploy from a branch, main, / (root), Save. Once deployed: https://inevitableworry.github.io/Port-Test/

On Android, open the Pages site in Chrome, then menu > Add to Home screen / Install app. The service worker caches the application shell. Pairing still requires internet.

## Native Android source
Open the repository's android/ folder in Android Studio, using JDK 17 and SDK 35. The Gradle copy task bundles the same root HTML interface. Build > Build APK(s). The app supports Android 7+ and native CSV file saving. No signed or tested APK is included; native compilation and live two-device testing remain to be performed.

## Prior data
Version 1 local browser data is recognized only if it remains on the same browser origin. Old standalone file and native app data are not automatically transferred to the new HTTPS origin; export the previous results before switching.

## Dependencies
PeerJS 1.5.5, loaded from jsDelivr for signaling and WebRTC data channels. AndroidX WebKit 1.12.1 in the native wrapper. GitHub Pages is static hosting and is not the synchronization server.

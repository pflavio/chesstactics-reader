# Chess Tactics Reader

A free, noncommercial Android reader for Ward Farnsworth’s *Predator at the Chessboard*. The entire online book is inside the APK. First launch, all 204 topics, all 1,175 positions, the original diagrams and full-text search work in airplane mode. Requires Android 8.0 or later.

## Install or update

Add `https://github.com/pflavio/chesstactics-reader` as a GitHub source in Obtainium, or install the universal APK from [Releases](https://github.com/pflavio/chesstactics-reader/releases).

## Reading

**Contents** opens the book by part, chapter, topic and position. Use **Search** for titles or lesson text and **More → Bookmark this position** to save a place. The reader automatically remembers the last lesson and scroll position. Share a lesson link from your browser to open it offline.

The background and system bars are pure black. Text size, text brightness and diagram brightness are adjustable. **More → Focus mode** hides the controls. Press Back to show them again. The reader requests no Android permissions, runs no website scripts and sends no analytics. An explicitly opened external link belongs to your browser.

## Attribution and license

Ward Farnsworth wrote [Predator at the Chessboard](https://www.chesstactics.org/). The [original online book’s license](https://creativecommons.org/2007/10/05/chess-tactics-cc-licensed-chess-guide/) and the notices on individual lesson pages identify [CC BY-NC-ND 2.5 Generic](https://creativecommons.org/licenses/by-nc-nd/2.5/). That license applies to the book and its diagrams. The offline edition preserves the source HTML, authorship notices and original image bytes. Each displayed position credits the author and links to its source and license. **More → About and attribution** includes the full license offline.

This edition contains 1,147 distinct original images. Two pages missing from the live site, 2.3.7.2 and 4.5.12.2, come from an [archived copy of ChessTactics.org](https://github.com/nathanj/predator-epub/tree/07491ef01f8d1ab70398e925af04d1e4d45eeff6/www.chesstactics.org). Position 6.2.1.1 uses the archived original page with the same prose and the author’s available GIF. All three pages retain their CC notices. This independent reader covers the online book. The separate puzzle trainer, print editions and Chessable course are outside this edition.

## Builds and release signing

GitHub Actions assembles the book from the checked-in chapter archives, validates their checksums, tests the parser against every position and builds the APK. A release maintainer signs that exact Actions artifact with the permanent Android key using `tools/approve_release.py`. Its output contains the build identifier, checksums and a public binary delta carrying the APK signature. Only the delta is committed. The private key and password stay outside GitHub.

The release workflow reapplies the signature to the original Actions artifact, checks both SHA-256 hashes and the pinned certificate, exercises the signed APK on Android with networking disabled, and publishes the APK and checksum together. For an update, increase Android versionCode and versionName, then approve the new build with the same key.

The source archives can be rebuilt with `tools/collect_book.py` and `tools/snapshot.py export`. Ordinary APK builds use the stored edition without contacting the author’s website.

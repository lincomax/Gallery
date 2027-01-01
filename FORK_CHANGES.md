# Fork changes

Changes in this fork of Fossify Gallery, newest first. Release numbers are the upstream version with the fork number added.

## 1.14.3.17 - 2026-12-31
- Rotating a JPG, PNG or WebP photo in the viewer saves over the original right away, without the Save as box or an overwrite question
- Rotated WebP photos are saved without losing quality, files can get larger
- Rotated PNG and WebP photos keep their date taken, location and camera info
- Rotate no longer damages HEIC, AVIF, TIFF, BMP and animated PNG or WebP files: the viewer saves a rotated copy under a new name, and the grid skips them

## 1.14.3.16 - 2026-12-31
- Motion photo previews work like in Google Photos: only the last 0.75 seconds before the photo was taken play, slowing down and fading into the photo
- Swiping to a motion photo shows the start of its preview right away instead of the photo first
- Photos that don't store the moment they were taken no longer play a preview

## 1.14.3.15 - 2026-12-30
- Export video action for motion photos saves the video part as a separate file
- Menu backgrounds match the dialogs
- Grid thumbnails and folder covers update right after a photo is rotated or edited
- The viewer no longer briefly shows the old version of a photo when swiping back to it after an edit

## 1.14.3.14 - 2026-12-23
- Photos and videos opened from another app, like a download in Messages, show in the normal viewer with all actions if they're saved on the device
- Edit works on photos from other apps that aren't saved on the device, and saves them as a new file
- Photos can be zoomed right away, while the full quality version is still loading
- Change view type: folders in list view have a thumbnail size option (small, medium, large)
- Settings: Hide from folder paths, under Thumbnails, leaves out parts you choose (like /storage/emulated/0) from paths in the folder list
- Long paths in the folder list are shortened from the start, so the last folder stays visible
- Shorter menu item: Stop showing hidden
- Samsung motion videos are only looked for in photos from Samsung phones, so opening other photos takes less reading
- Motion photo videos kept in the cache are limited to about 100 MB
- TIFF pages are counted without reading the whole file
- Two APKs: arm64 for most phones and universal for every processor type

## 1.14.3.13 - 2026-12-16
- Settings: Customize appearance moved into General, and the Look & feel category is removed
- Settings category headings and arrows are larger and vertically centered, with the arrows moved in from the screen edge
- Photo and video details update right after renaming a file
- Shorter menu items: Show hidden and Show excluded
- Actions dialog: items only drag from their handle, so scrolling no longer moves them by accident
- The selection bar keeps the top bar's color instead of turning blue

## 1.14.3.12 - 2026-12-12
- Settings sections are collapsible and start collapsed
- Exporting settings opens the file picker at the last export location
- Added extension tab to multi-file rename dialog
- Shorter footer in the actions dialog

## 1.14.3.11 - 2026-12-10
- Fixed action sorting: Copy to clipboard, Create shortcut, Open with, Print, Restore this file, and Settings can now only be placed in the menu

## 1.14.3.10 - 2026-12-10
- Settings: Bottom Actions is now Actions, with one simple list to show/hide and sort each action into the top bar (up to 2), the bottom bar (unlimited), or the menu
- Motion button moved from top bar to now centered above the photo
- Top bar shows two tools again as it should
- Fixed delay before motion photo preview
- Last modified date change in Properties now sticks
- Edit button updates when swiping between files
- Rename dialog spacing matches Create Folder dialog
- Taller Sort dialog with less space above options
- Folder picker dialog buttons stay in one row on displays with enlarged font

## 1.14.3.8 - 2026-12-05
- Taller sort dialog with better spacing so it no longer requires scroll on displays with large font sizes
- Folder picker (Copy to, Move to) keeps its buttons in one row on displays with large font sizes
- Rename dialog has less empty space above Cancel and OK
- Edit button in viewer's bottom bar now shows/hides correctly when swiping between SVGs and other images

## 1.14.3.7 - 2026-12-04
- Viewer's top bar shows one tool, with the Motion button beside it on motion photos (Note: this will be remedied in a future release)
- Dark SVGs show on a white background so they're visible
- Added support for black & white document and fax TIFF scans (CCITT Group 4)
- Multi-page TIFFs have page control (‹ 1 / 2 ›) in the viewer

## 1.14.3.6 - 2026-12-03
- Added support for TIFF scans saved with JPEG compression (common from scanners & copiers)

## 1.14.3.5 - 2026-12-02
- Motion photos no longer loop by default. Toggle by tapping Motion button in top bar
- New "Show motion photo previews" setting
- Motion photos no longer pause music
- Album cover picker keeps its buttons on one row on screens with enlarged display settings
- Shortened note in sort dialog
- Settings export/import now includes custom album order and per-folder sorting & grouping

## 1.14.3.4 - 2026-12-02
- New app icon
- Added support for TIFF images (.tif, .tiff)

## 1.14.3.3 - 2026-11-30
- Added support for motion photos
- Motion on/off button in the top bar. With Motion off, touch and hold a photo to play

## 1.14.3.2 - 2026-11-30
- Tap Date taken or Last modified in Properties to change the date and time

## 1.14.3.1 - 2026-11-30
Reverts the part of PR [#909](https://github.com/FossifyOrg/Gallery/pull/909) that barred the Rename action button from appearing in the top right of the photo viewer which removed a layout option that had been possible since 2016, long before Fossify forked from the original Simple Gallery.

You can show your support for this feature being returned to the main Fossify Gallery app by giving a thumbs up on [this issue](https://github.com/FossifyOrg/Gallery/issues/1023).

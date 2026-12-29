# Customisable player controls

1-play Premium 3.0.9 includes player customization on Android phones, tablets, Android TV, Windows and Linux.

## Choose your player controls

1. Open a video and select the player’s settings. Choose **Customize controls** on Android or **Customize player controls** on desktop.
2. Toggle a shortcut to show or hide it. Use the up and down buttons to move a supported shortcut earlier or later in the toolbar. The app saves changes on this device.
3. To undo changes, restore the default controls in the same menu.

Select the speed indicator on a recorded video to change playback speed. Narrow screens prioritize essentials. Additional options remain in the settings menu. Live videos use their own playback controls.

## Design goals

- Keep video and timeline prominent; use compact, consistent graphite/frosted controls with clear active states.
- Make playback speed directly accessible for recorded videos and display the current speed. Live streams keep their existing supported controls.
- Let viewers choose optional shortcuts and their order where the layout supports it. Keep play/pause, timeline, settings, exits and other navigation-critical actions available.
- Persist choices locally. Keep existing hidden-control settings compatible, ignore stale identifiers, and offer a clear reset to defaults.
- Support keyboard, mouse, touch and TV remote without requiring drag gestures. Respect the existing responsive and reduced-motion behavior; do not clip essential controls on narrow screens.

## Verification checklist

1. Start with existing saved player preferences, change one control at a time, and restart. Confirm customizations persist and old defaults still load.
2. Hide and restore a shortcut, move it within its supported toolbar zone, and reset. Confirm the live player reflects each change without restarting the video.
3. Open the speed selector directly from a recorded video and change to 1.5×; check that the label matches playback. Repeat with embedded/fullscreen layouts and confirm unavailable live-stream speed controls are omitted.
4. Test the narrowest supported phone/window, landscape, tablet, keyboard, mouse, and TV D-pad. Verify focus and closed menus return safely, settings remain reachable, and the controls can be operated without a drag gesture.
5. Run the existing Android phone/TV and native desktop CI; test hardware/device-specific layout and upgrades before production publication.

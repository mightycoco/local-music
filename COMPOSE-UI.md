# Android UI guide for Kotlin and Jetpack Compose

Apply this guide when creating, changing or reviewing Android screens. Design for phones and foldables running Android 17 (API 37) or newer. Preserve the project's SDK settings and dependency versions unless the task requires a change.

## Start with the app

1. Find the app theme, shared components and the closest existing screen or approved screenshot. Match its app bar, alignment, action placement and interaction patterns.
2. Identify the main task and the most important content. Make those obvious at first glance. Keep frequent actions visible and move occasional actions into overflow.
3. Use the project's established design choices. Where they are missing, use the defaults below. Define any new shared decision once in the theme or component library.

## Visual defaults

Aim for a calm, native Material 3 interface. Use Expressive shapes, color and motion selectively to emphasize the current action or a change of state.

| Decision | Default for this project |
| --- | --- |
| Components | Use `androidx.compose.material3` and existing app components. Prefer stable APIs available in the project. |
| Color | Use one app theme with light and dark schemes. Follow the app's dynamic color policy. For a new unbranded app, use system dynamic color. |
| Surfaces | Use `surface` with `onSurface` for the page. Use `onSurfaceVariant` for supporting text. Pair colored containers with their matching content roles, e.g. `primaryContainer` and `onPrimaryContainer`. |
| Type | Use the app bar's title style, `titleMedium` for section headings, `bodyLarge` for main text, `bodyMedium` for supporting text and `labelLarge` for actions. Keep Material component defaults where available. |
| Spacing | Define shared spacing values in dp. Use 4 for tightly related text, 8 between related elements, 16 for compact page margins and 24 between sections. Count built-in component padding toward the total. |
| Shape and icons | Keep component shapes. Use `MaterialTheme.shapes` for custom surfaces. Choose one icon family and weight. Use filled variants consistently for selection. |
| Actions | Give at most one action strong visual emphasis per task. Use a filled button for a form or a FAB for a recurring creation action. Avoid duplicating the same action in both. |

Keep color literals, custom font sizes, corner radii and motion timings out of screen code. Use the theme and shared tokens. Avoid decorative gradients, stacked shadows and nested cards. Prefer whitespace and aligned text to separate groups.

## Screen patterns

- **Lists and settings** — Use aligned `ListItem` rows. Reserve cards for distinct objects or self-contained groups. For a switch setting, make the whole row one accessible toggle with one focus target.
- **Forms** — Use persistent field labels, supporting text for errors and a clearly placed submit action. Keep the focused input and submit action reachable with the keyboard open.
- **Navigation** — Use window size classes and available height. For several top-level destinations, prefer a bottom bar on compact windows and a rail on wider ones. Consider `NavigationSuiteScaffold`. Keep destinations and selection consistent when resizing.
- **Wide windows** — Show list and detail together when useful. Center and constrain single-column forms. Preserve selection, scroll position and input across rotation, resize and folding.
- **Insets** — Draw edge to edge. Apply scaffold padding and system, cutout and keyboard insets once per edge. Check the first and last items.
- **Feedback** — Design applicable loading, empty, populated and error states. Give users a next action when they can recover. Use motion to explain changes and respect reduced motion settings.

## Verify before finishing

- Add or update themed Compose previews with realistic data. Include a narrow phone, an expanded window, dark mode, long labels and 200% font scaling.
- Inspect rendered previews or screenshots alongside the reference screen. Compare title baselines, leading edges, gaps, color roles and primary actions. Fix clipping and accidental double padding.
- Check 48 × 48 dp minimum touch targets, readable contrast, meaningful accessibility labels, focus order and a visible cue beyond color for important states.
- Run the relevant build and UI checks available in the project. Report which screens and configurations you actually inspected and any checks you could not run.

## Official references

[Material 3 in Compose](https://developer.android.com/develop/ui/compose/designsystems/material3) · [Android mobile design](https://developer.android.com/design/ui/mobile) · [Adaptive navigation](https://developer.android.com/develop/ui/compose/layouts/adaptive/build-adaptive-navigation) · [Insets](https://developer.android.com/develop/ui/compose/system/insets) · [Accessibility](https://developer.android.com/develop/ui/compose/accessibility/api-defaults) · [Compose previews](https://developer.android.com/develop/ui/compose/tooling/previews)

# Vendored: SPenCursorOverlay

`DarkCursor.apk` and `LightCursor.apk` are taken unmodified from
[Kruger0/SPenCursorOverlay](https://github.com/Kruger0/SPenCursorOverlay)
(`module/common/`), Copyright (c) Kruger0, MIT licence — see `LICENSE` beside them.

## Why they are vendored as built APKs and not built here

A resource overlay replaces framework resources **by resource id**, and those ids are
assigned when the overlay is linked against the target's own resources. Link the same
sources against a plain `android.jar` and the ids match nothing: the APK installs, the
module flashes, and the hover dot never changes. SPenCursorOverlay's build links
against `framework-res.apk` from the device, which this repository cannot do in CI.

## What they replace

| Resource | Effect |
| --- | --- |
| `drawable/pointer_spot_hover_vector` | the OneUI-style S Pen hover spot |
| `drawable/pointer_spot_touch_vector` | transparent, so touching the screen paints nothing |
| `drawable/pointer_arrow_vector` | a real arrow again for an OTG mouse |

Both are `android:isStatic="true"`, `android:priority="99"`, targeting `android`, with
no code and no permissions. Only one of them is ever installed, as
`/system/product/overlay/OpensungCursor.apk`; the colour is chosen at install with the
volume keys (Vol+ light, Vol- dark, 30 s timeout, defaulting to the device theme).

## Checksums

```
3de8ff1bc5d3a29cef14cf7a1a78b496cf804719908eab5217ccacc325169d04  DarkCursor.apk
98d9ef6c093f7054868e87b8d3ebbec07a01360b19a7f91ef34a866ce5a3c0de  LightCursor.apk
```

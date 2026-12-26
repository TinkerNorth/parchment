# Parchment Native Compose (`parchment-compose-native`)

Native Jetpack Compose lazy layouts backed by Parchment's spatial geometry, 64-bit pixel
scroll engine, and O(1) stable-ID snapshot lookup.

Package: `mobi.parchment.compose.lazy`.

This artifact is separate from `:parchment-compose` so View-backed Compose consumers keep a
zero-Foundation runtime graph while native Compose consumers opt into Compose Foundation
`LazyLayout` directly.

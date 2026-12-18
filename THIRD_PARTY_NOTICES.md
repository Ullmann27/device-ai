# Development-bot contribution provenance

The PR #19 development-bot integration and accompanying hardening are project-specific Kotlin code. No code from OpenHands, aider or their third-party forks has been copied into this contribution. Those projects were considered only as architectural references. This document does not replace license obligations for the application's existing dependencies or assert a completed dependency-license audit. Any future copied code requires exact upstream revision/file provenance, license compatibility review and preservation of required notices.


# Bounded learning contribution

Structured reasoning, online classification and the neural experiment are original project-specific Kotlin implementations. AIMA Java (MIT), River (BSD-3-Clause), Micrograd (MIT), JSoar (BSD-3-Clause), and EJML (Apache-2.0) were reviewed as references; no upstream code or weights are bundled. MicroGPT (MIT, author declaration in gist comment 5999841) was studied without copying code. Exact inspected license/source hashes and adoption decisions are in `docs/CONTINUUM_LEARNING.md`. No application dependencies were added.


# Optional Claude brain: Anthropic Java SDK

The owner-selectable cloud brain (`localmodel/ClaudeModelRuntime.kt`) uses the official Anthropic Java SDK as a regular Gradle dependency, `com.anthropic:anthropic-java:3.3.0` (Apache License 2.0 since SDK 3.0.0; its license files are packaged unchanged under `META-INF/licenses/anthropic-java*/`). No SDK source code is copied into this repository. The SDK brings these artifacts transitively, each under the license published with it: `anthropic-java-core` and `anthropic-java-client-okhttp` 3.3.0, Jackson 2.19.4 (`jackson-core`, `jackson-databind`, `jackson-annotations`, `jackson-datatype-jdk8`, `jackson-datatype-jsr310`, `jackson-module-kotlin`), `com.github.victools:jsonschema-generator` 4.38.0 with its Jackson and Swagger modules, `com.fasterxml:classmate` 1.7.0, `io.swagger.core.v3:swagger-annotations` 2.2.50, `io.opentelemetry:opentelemetry-api` 1.62.0 (tracing is switched off in the client), `com.standardwebhooks:standardwebhooks` 1.2.0, `org.slf4j:slf4j-api` 2.0.16 and `com.google.errorprone:error_prone_annotations` 2.50.0. OkHttp 4.12.0 and `kotlin-reflect` were already dependencies of the app. The API key is the owner's own and is never part of the repository, the build or the APK.


# Navigation live map: MapLibre GL JS and OpenFreeMap tiles

The stage's navigation display (`app/src/main/assets/continuum-command03/holo-map.js`, own code) draws the live map with MapLibre GL JS 5.24.2, bundled unchanged as `app/src/main/assets/continuum-command03/vendor/maplibre-gl.js` and `maplibre-gl.css` from the npm package `maplibre-gl@5.24.2` (BSD-3-Clause; license text in `vendor/LICENSE.maplibre-gl.txt`; checksums in that folder's `CREDITS.md`). Map data: vector tiles of the public OpenFreeMap instance (tiles.openfreemap.org, no key, no account, terms read 2026-12-18) in the OpenMapTiles schema, data © OpenStreetMap contributors (ODbL); the attribution is shown on the map. The tiles are fetched by the native channel `navigation/bild/MapTileChannel.kt` only during a drive with a map and only as the owner's internet switch allows; the stage WebView itself keeps `blockNetworkLoads`.


# Coding workshop: two content patterns after GitHub Linguist

The coding workshop's language recognition (`app/src/main/java/at/heinz/deviceai/coding/CodingLanguageExperts.kt`, own code) tells two pairs of languages that share a file ending apart by content, following the idea of two rules in `lib/linguist/heuristics.yml` of GitHub Linguist (https://github.com/github-linguist/linguist, MIT License; license read 2026-12-18 at revision `ebda35ed17a8c60935e25f0a9845507b1417e479`): GAP against GDScript for `.gd` (GAP's `Declare`, `BindGlobal`, `KeyDependentOperation`) and Qt translation XML against TypeScript for `.ts`. The patterns were rewritten (anchored to the start of a line, and a Qt translation is only recognised by how such a file really begins); no Linguist file is bundled. Linguist's notice:

```
Copyright (c) 2017 GitHub, Inc.

Permission is hereby granted, free of charge, to any person
obtaining a copy of this software and associated documentation
files (the "Software"), to deal in the Software without
restriction, including without limitation the rights to use,
copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the
Software is furnished to do so, subject to the following
conditions:

The above copyright notice and this permission notice shall be
included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES
OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT
HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR
OTHER DEALINGS IN THE SOFTWARE.
```

# Third-party notices

SC MFD's own code and documentation are licensed under the MIT License (see [LICENSE](LICENSE)).
Some files come from Cloud Imperium Games and are **not** covered by the MIT License.

## Star Citizen telemetry protocol and action list (Cloud Imperium Games)

The following files are unmodified copies from Cloud Imperium Games' open-source StarDeck repository:

| File in this project | Source |
| --- | --- |
| `proto/sc/game/telemetry/v1/api.proto` | [`crates/sc-telemetry-proto/proto/sc/game/telemetry/v1/api.proto`](https://github.com/cig-oss/sc-stardeck-plugin/blob/main/crates/sc-telemetry-proto/proto/sc/game/telemetry/v1/api.proto) |
| `proto/sc/game/telemetry/v1/types.proto` | [`crates/sc-telemetry-proto/proto/sc/game/telemetry/v1/types.proto`](https://github.com/cig-oss/sc-stardeck-plugin/blob/main/crates/sc-telemetry-proto/proto/sc/game/telemetry/v1/types.proto) |
| `proto/actions.toml` | [`actions.toml`](https://github.com/cig-oss/sc-stardeck-plugin/blob/main/actions.toml) |

Source repository: <https://github.com/cig-oss/sc-stardeck-plugin>

Copyright Cloud Imperium Games.

These files are licensed under the **Star Citizen Developer Terms and Licence**, a source-available
licence, not an open-source licence. The full text is included as [proto/LICENSE](proto/LICENSE),
together with the upstream [proto/NOTICE](proto/NOTICE). In short, the licence allows these files to
be copied, adapted and distributed, in source or compiled form, only for free, non-commercial Star
Citizen projects, and requires that the licence and notices are included with every copy and that
changes are identified. The files above are redistributed unchanged. Do not remove `proto/LICENSE`
or `proto/NOTICE` when redistributing this project.

`companion/ScMfd.Companion.Core/ActionCatalog.cs` is a derived work: it contains the action names
and categories from `proto/actions.toml`, rewritten as a C# list. It is therefore also subject to
the Star Citizen Developer Terms and Licence.

The MIT License in the root `LICENSE` file applies only to SC MFD's own code and does not
sublicense or change the terms of the Cloud Imperium Games files.

## Trademarks

Star Citizen, Roberts Space Industries and Cloud Imperium are trademarks of Cloud Imperium Rights LLC.
SC MFD is an unofficial fan-made project. It is not endorsed by or affiliated with the Cloud Imperium
or Roberts Space Industries group of companies.

## Other dependencies

The Android app and the Windows companion use third-party libraries through Gradle and NuGet
(for example AndroidX, Jetpack Compose, OkHttp, kotlinx, Google Protobuf, gRPC, QRCoder). They are
downloaded at build time and keep their own licences.

## Piper TTS & Pre-Rendered Voice Callouts

The Windows PC companion bundles pre-rendered English ship-computer voice alert WAV files (`companion/ScMfd.Companion.Core/VoiceAlerts/*.wav`) generated at build time using Piper TTS so no TTS runtime is required on Windows.

- **Piper TTS** — https://github.com/rhasspy/piper  
  License: **MIT License** (Copyright (c) 2022 Michael Hansen)
- **Voice model: `en_US-ljspeech-medium`** — https://huggingface.co/rhasspy/piper-voices/tree/main/en/en_US/ljspeech/medium  
  License: **MIT License** (Piper Voices repository)
- **Training dataset: The LJ Speech Dataset** — https://keithito.com/LJ-Speech-Dataset/  
  License: **Public Domain** (single-speaker US English recordings from LibriVox, curated by Keith Ito). Output audio is legally redistributable under MIT.
